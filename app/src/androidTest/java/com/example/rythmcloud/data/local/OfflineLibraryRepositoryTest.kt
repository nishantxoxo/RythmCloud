package com.example.rythmcloud.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.rythmcloud.data.entities.Song
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineLibraryRepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun cachedLibraryAndPendingActionsSurviveDatabaseReopen() = runBlocking {
        val databaseName = "offline-library-persistence-test.db"
        context.deleteDatabase(databaseName)
        var database = openDatabase(databaseName)
        val song = sampleSong()

        try {
            val repository = OfflineLibraryRepository(database)
            repository.cacheSongs(listOf(song))
            repository.setFavorite("user-1", song, isFavorite = true)
            repository.savePlaybackProgress(
                userId = "user-1",
                song = song,
                positionMs = 1_500L,
                markPlayed = true
            )
            database.close()

            database = openDatabase(databaseName)
            val reopenedRepository = OfflineLibraryRepository(database)
            assertEquals(listOf(song), reopenedRepository.getCachedSongs())
            assertEquals(listOf(song), reopenedRepository.getFavoriteSongs("user-1"))
            assertEquals(emptyList<Song>(), reopenedRepository.getFavoriteSongs("user-2"))
            assertEquals(1_500L, reopenedRepository.getRecentPlays("user-1").single().positionMs)
            assertEquals(2, reopenedRepository.getPendingSyncActions("user-1").size)
            assertEquals(
                true,
                reopenedRepository.getPendingSyncActions("user-1")
                    .single { it.actionType == PendingSyncActionType.HISTORY }
                    .markPlayed
            )
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun downloadAndFailureStateSurviveDatabaseReopen() = runBlocking {
        val databaseName = "offline-download-restart-test.db"
        val audioFile = File(context.filesDir, "restart-download-${System.currentTimeMillis()}.audio")
        context.deleteDatabase(databaseName)
        audioFile.writeBytes(ByteArray(64))
        var database = openDatabase(databaseName)
        val availableSong = sampleSong()
        val failedSong = sampleSong().copy(mediaId = "failed-track", title = "Failed Track")

        try {
            val repository = OfflineLibraryRepository(database)
            repository.cacheSongs(listOf(availableSong, failedSong))
            repository.updateDownloadStatus(
                mediaId = availableSong.mediaId,
                status = DownloadStatus.AVAILABLE,
                localAudioPath = audioFile.absolutePath,
                downloadProgress = 100
            )
            repository.updateDownloadStatus(
                mediaId = failedSong.mediaId,
                status = DownloadStatus.FAILED,
                downloadError = "Not enough free storage"
            )
            database.close()

            database = openDatabase(databaseName)
            val tracks = OfflineLibraryRepository(database)
                .getOfflineTracks()
                .associateBy { it.song.mediaId }
            assertEquals(DownloadStatus.AVAILABLE, tracks.getValue(availableSong.mediaId).downloadStatus)
            assertEquals(audioFile.absolutePath, tracks.getValue(availableSong.mediaId).localAudioPath)
            assertEquals(64L, audioFile.length())
            assertEquals(DownloadStatus.FAILED, tracks.getValue(failedSong.mediaId).downloadStatus)
            assertEquals(
                "Not enough free storage",
                tracks.getValue(failedSong.mediaId).downloadError
            )
        } finally {
            database.close()
            context.deleteDatabase(databaseName)
            audioFile.delete()
        }
    }

    @Test
    fun catalogRefreshPreservesLocalDownloadState() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repository = OfflineLibraryRepository(database)
            val song = sampleSong()
            repository.cacheSongs(listOf(song))
            repository.updateDownloadStatus(
                mediaId = song.mediaId,
                status = DownloadStatus.AVAILABLE,
                localAudioPath = "/offline/song.mp3",
                downloadProgress = 100
            )
            repository.cacheSongs(listOf(song.copy(title = "Updated title")))

            val cached = database.cachedSongDao().getByMediaIds(listOf(song.mediaId)).single()
            assertEquals("Updated title", cached.title)
            assertEquals(DownloadStatus.AVAILABLE, cached.downloadStatus)
            assertEquals(100, cached.downloadProgress)
            assertEquals("/offline/song.mp3", cached.localAudioPath)
        } finally {
            database.close()
        }
    }

    @Test
    fun pendingFavoriteChangesAreNotOverwrittenByRemoteRefresh() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repository = OfflineLibraryRepository(database)
            val song = sampleSong()
            val addAction = repository.setFavorite("user-1", song, isFavorite = true)
            repository.mergeFavoritesFromServer("user-1", emptyList())
            assertEquals(listOf(song), repository.getFavoriteSongs("user-1"))

            repository.setFavorite("user-1", song, isFavorite = false)
            repository.acknowledgeSyncAction(addAction)
            repository.mergeFavoritesFromServer("user-1", listOf(song))
            assertEquals(emptyList<Song>(), repository.getFavoriteSongs("user-1"))
            assertEquals(
                false,
                repository.getPendingSyncActions("user-1").single().isFavorite
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun historyOutboxKeepsPlayEventWhenProgressIsUpdatedLater() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repository = OfflineLibraryRepository(database)
            val song = sampleSong()
            repository.cacheSongs(listOf(song))
            repository.savePlaybackProgress(
                userId = "user-1",
                song = song,
                positionMs = 0L,
                markPlayed = true
            )
            repository.savePlaybackProgress(
                userId = "user-1",
                song = song,
                positionMs = 4_000L,
                markPlayed = false
            )

            val pendingAction = repository.getPendingSyncActions("user-1").single()
            assertEquals(PendingSyncActionType.HISTORY, pendingAction.actionType)
            assertEquals(4_000L, pendingAction.positionMs)
            assertEquals(true, pendingAction.markPlayed)
            assertEquals(emptyList<PendingSyncActionEntity>(), repository.getPendingSyncActions("user-2"))
        } finally {
            database.close()
        }
    }

    @Test
    fun staleHistoryAcknowledgementDoesNotEraseNewerLocalProgress() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()

        try {
            val repository = OfflineLibraryRepository(database)
            val song = sampleSong()
            val sentAction = repository.savePlaybackProgress(
                userId = "user-1",
                song = song,
                positionMs = 2_000L,
                markPlayed = true
            )
            repository.savePlaybackProgress(
                userId = "user-1",
                song = song,
                positionMs = 8_000L,
                markPlayed = false
            )

            repository.acknowledgeSyncAction(sentAction)

            val pendingAction = repository.getPendingSyncActions("user-1").single()
            assertEquals(8_000L, pendingAction.positionMs)
            assertEquals(8_000L, repository.getRecentPlays("user-1").single().positionMs)
        } finally {
            database.close()
        }
    }

    @Test
    fun versionOneDatabaseMigratesDownloadProgressWithoutLosingCachedTracks() = runBlocking {
        val databaseName = "offline-library-migration-test.db"
        context.deleteDatabase(databaseName)
        val legacyDatabase = SQLiteDatabase.openOrCreateDatabase(
            context.getDatabasePath(databaseName),
            null
        )
        try {
            legacyDatabase.execSQL(
                """
                CREATE TABLE cached_songs (
                    mediaId TEXT NOT NULL PRIMARY KEY,
                    title TEXT NOT NULL,
                    subtitle TEXT NOT NULL,
                    songUri TEXT NOT NULL,
                    imageUri TEXT NOT NULL,
                    downloadStatus TEXT NOT NULL,
                    localAudioPath TEXT,
                    cachedAtEpochMs INTEGER NOT NULL
                )
                """.trimIndent()
            )
            legacyDatabase.execSQL(
                """
                CREATE TABLE offline_favorites (
                    userId TEXT NOT NULL,
                    mediaId TEXT NOT NULL,
                    updatedAtEpochMs INTEGER NOT NULL,
                    PRIMARY KEY(userId, mediaId)
                )
                """.trimIndent()
            )
            legacyDatabase.execSQL(
                """
                CREATE TABLE offline_playback_history (
                    userId TEXT NOT NULL,
                    mediaId TEXT NOT NULL,
                    positionMs INTEGER NOT NULL,
                    lastPlayedAt TEXT NOT NULL,
                    PRIMARY KEY(userId, mediaId)
                )
                """.trimIndent()
            )
            legacyDatabase.execSQL(
                """
                CREATE TABLE pending_sync_actions (
                    userId TEXT NOT NULL,
                    actionType TEXT NOT NULL,
                    mediaId TEXT NOT NULL,
                    isFavorite INTEGER,
                    positionMs INTEGER,
                    lastPlayedAt TEXT,
                    updatedAtEpochMs INTEGER NOT NULL,
                    PRIMARY KEY(userId, actionType, mediaId)
                )
                """.trimIndent()
            )
            legacyDatabase.execSQL(
                """
                INSERT INTO cached_songs
                    (mediaId, title, subtitle, songUri, imageUri, downloadStatus,
                     localAudioPath, cachedAtEpochMs)
                VALUES ('legacy-track', 'Legacy Track', 'Artist',
                    'https://example.test/track.mp3', 'https://example.test/image.jpg',
                    'NOT_DOWNLOADED', NULL, 1)
                """.trimIndent()
            )
            legacyDatabase.execSQL(
                """
                INSERT INTO pending_sync_actions
                    (userId, actionType, mediaId, isFavorite, positionMs, lastPlayedAt,
                     updatedAtEpochMs)
                VALUES ('legacy-user', 'HISTORY', 'legacy-track', NULL, 4000,
                    '2026-12-13T10:00:00.000Z', 2)
                """.trimIndent()
            )
            legacyDatabase.version = 1
        } finally {
            legacyDatabase.close()
        }

        val migratedDatabase = openDatabase(databaseName)
        try {
            val migratedSong = migratedDatabase.cachedSongDao()
                .getByMediaId("legacy-track")
            assertEquals("Legacy Track", migratedSong?.title)
            assertEquals(0, migratedSong?.downloadProgress)
            assertEquals(
                null,
                migratedDatabase.pendingSyncActionDao().getForUser("legacy-user")
                    .single().markPlayed
            )
            assertEquals(null, migratedSong?.downloadError)
        } finally {
            migratedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }

    private fun openDatabase(name: String) = Room.databaseBuilder(
        context,
        OfflineLibraryDatabase::class.java,
        name
    ).addMigrations(
        OfflineLibraryDatabase.MIGRATION_1_2,
        OfflineLibraryDatabase.MIGRATION_2_3,
        OfflineLibraryDatabase.MIGRATION_3_4
    )
        .allowMainThreadQueries()
        .build()

    private fun sampleSong() = Song(
        mediaId = "offline-track",
        title = "Offline Track",
        subtitle = "Test Artist",
        songUri = "https://example.test/audio.mp3",
        imageUri = "https://example.test/artwork.jpg"
    )
}
