package com.example.rythmcloud.player

import android.content.Context
import android.support.v4.media.MediaMetadataCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.rythmcloud.data.download.OfflineTrackFileStore
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.data.local.DownloadStatus
import com.example.rythmcloud.data.local.OfflineLibraryDatabase
import com.example.rythmcloud.data.local.OfflineLibraryRepository
import com.example.rythmcloud.data.remote.MusicDatabase
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory
import com.google.android.exoplayer2.util.Util
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackendMusicSourceTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun validDownloadedTrackResolvesToLocalFile() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val repository = OfflineLibraryRepository(database)
        val fileStore = OfflineTrackFileStore(context)
        val song = sampleSong()

        try {
            repository.cacheSongs(listOf(song))
            val localFile = fileStore.finalFile(song.mediaId)
            fileStore.ensureDirectory()
            localFile.writeBytes(byteArrayOf(1, 2, 3))
            repository.updateDownloadStatus(
                mediaId = song.mediaId,
                status = DownloadStatus.AVAILABLE,
                localAudioPath = localFile.absolutePath,
                downloadProgress = 100
            )

            val result = source(repository, fileStore).asMediaSource(
                dataSourceFactory(),
                listOf(song.toMetadata())
            )

            assertTrue(song.mediaId in result.localMediaIds)
            assertEquals(
                "file",
                result.mediaSource.getMediaSource(0)
                    .mediaItem.localConfiguration?.uri?.scheme
            )
        } finally {
            fileStore.deleteDownloadFiles(song.mediaId)
            database.close()
        }
    }

    @Test
    fun missingDownloadedFileFallsBackToStreamAndInvalidatesDownload() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(
            context,
            OfflineLibraryDatabase::class.java
        ).allowMainThreadQueries().build()
        val repository = OfflineLibraryRepository(database)
        val fileStore = OfflineTrackFileStore(context)
        val song = sampleSong()

        try {
            repository.cacheSongs(listOf(song))
            repository.updateDownloadStatus(
                mediaId = song.mediaId,
                status = DownloadStatus.AVAILABLE,
                localAudioPath = fileStore.finalFile(song.mediaId).absolutePath,
                downloadProgress = 100
            )

            val result = source(repository, fileStore).asMediaSource(
                dataSourceFactory(),
                listOf(song.toMetadata())
            )

            assertTrue(result.localMediaIds.isEmpty())
            assertEquals(
                DownloadStatus.FAILED,
                repository.getOfflineTrack(song.mediaId)?.downloadStatus
            )
            assertEquals(
                "https",
                result.mediaSource.getMediaSource(0)
                    .mediaItem.localConfiguration?.uri?.scheme
            )
        } finally {
            fileStore.deleteDownloadFiles(song.mediaId)
            database.close()
        }
    }

    private fun source(
        repository: OfflineLibraryRepository,
        fileStore: OfflineTrackFileStore
    ) = BackendMusicSource(
        MusicDatabase(repository),
        repository,
        fileStore
    )

    private fun dataSourceFactory() = DefaultDataSourceFactory(
        context,
        Util.getUserAgent(context, "RythmCloudTest")
    )

    private fun Song.toMetadata() = MediaMetadataCompat.Builder()
        .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, mediaId)
        .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_URI, songUri)
        .build()

    private fun sampleSong() = Song(
        mediaId = "playback-source-test-track",
        title = "Playback Source Test",
        subtitle = "Test Artist",
        songUri = "https://example.test/track.mp3",
        imageUri = "https://example.test/image.jpg"
    )
}
