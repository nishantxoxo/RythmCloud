package com.example.rythmcloud.data.local

import androidx.room.withTransaction
import com.example.rythmcloud.data.entities.Song
import com.example.rythmcloud.data.history.RecentPlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class OfflineLibraryRepository @Inject constructor(
    private val database: OfflineLibraryDatabase
) {
    private val songs = database.cachedSongDao()
    private val favorites = database.favoriteDao()
    private val history = database.playbackHistoryDao()
    private val pendingActions = database.pendingSyncActionDao()

    fun observeCatalogSongs(): Flow<List<Song>> =
        songs.observeAll().map { entries -> entries.map { it.toSong() } }

    fun observeOfflineTracks(): Flow<List<OfflineTrack>> =
        songs.observeAll().map { entries -> entries.map { it.toOfflineTrack() } }

    suspend fun getCachedSongs(): List<Song> =
        songs.getAll().map { it.toSong() }

    suspend fun getOfflineTrack(mediaId: String): OfflineTrack? =
        songs.getByMediaId(mediaId)?.toOfflineTrack()

    suspend fun getOfflineTracks(): List<OfflineTrack> =
        songs.getAll().map { it.toOfflineTrack() }

    suspend fun getOfflineTracks(mediaIds: List<String>): Map<String, OfflineTrack> {
        if (mediaIds.isEmpty()) return emptyMap()
        return songs.getByMediaIds(mediaIds)
            .map { it.toOfflineTrack() }
            .associateBy { it.song.mediaId }
    }

    suspend fun cacheSongs(catalogSongs: List<Song>) {
        database.withTransaction {
            cacheSongsPreservingLocalState(catalogSongs)
        }
    }

    fun observeFavoriteSongs(userId: String): Flow<List<Song>> =
        favorites.observeSongs(userId).map { entries -> entries.map { it.toSong() } }

    fun observeFavoriteMediaIds(userId: String): Flow<Set<String>> =
        favorites.observeMediaIds(userId).map { it.toSet() }

    suspend fun getFavoriteSongs(userId: String): List<Song> =
        favorites.getSongs(userId).map { it.toSong() }

    suspend fun setFavorite(
        userId: String,
        song: Song,
        isFavorite: Boolean
    ): PendingSyncActionEntity = database.withTransaction {
        require(userId.isNotBlank()) { "User id is required to save favorites" }
        val now = nextActionTimestamp(
            userId,
            PendingSyncActionType.FAVORITE,
            song.mediaId
        )
        cacheSongsPreservingLocalState(listOf(song))
        if (isFavorite) {
            favorites.upsert(
                FavoriteEntity(
                    userId = userId,
                    mediaId = song.mediaId,
                    updatedAtEpochMs = now
                )
            )
        } else {
            favorites.delete(userId, song.mediaId)
        }
        val action = PendingSyncActionEntity(
            userId = userId,
            actionType = PendingSyncActionType.FAVORITE,
            mediaId = song.mediaId,
            isFavorite = isFavorite,
            updatedAtEpochMs = now
        )
        pendingActions.upsert(action)
        action
    }

    suspend fun mergeFavoritesFromServer(userId: String, remoteFavorites: List<Song>) {
        database.withTransaction {
            cacheSongsPreservingLocalState(remoteFavorites)
            val pendingMediaIds = pendingActions.getForUser(userId)
                .asSequence()
                .filter { it.actionType == PendingSyncActionType.FAVORITE }
                .map { it.mediaId }
                .toSet()
            val remoteMediaIds = remoteFavorites.mapTo(mutableSetOf()) { it.mediaId }

            for (favorite in favorites.getForUser(userId)) {
                if (
                    favorite.mediaId !in remoteMediaIds &&
                    favorite.mediaId !in pendingMediaIds
                ) {
                    favorites.delete(userId, favorite.mediaId)
                }
            }

            for (song in remoteFavorites) {
                if (song.mediaId !in pendingMediaIds) {
                    favorites.upsert(
                        FavoriteEntity(userId, song.mediaId, System.currentTimeMillis())
                    )
                }
            }
        }
    }

    fun observeRecentPlays(userId: String): Flow<List<RecentPlay>> =
        history.observeRecent(userId).map { entries -> entries.map { it.toRecentPlay() } }

    suspend fun getRecentPlays(userId: String): List<RecentPlay> =
        history.getRecent(userId).map { it.toRecentPlay() }

    suspend fun savePlaybackProgress(
        userId: String,
        song: Song,
        positionMs: Long,
        markPlayed: Boolean
    ): PendingSyncActionEntity = savePlaybackProgress(
        userId = userId,
        mediaId = song.mediaId,
        song = song,
        positionMs = positionMs,
        markPlayed = markPlayed
    )

    suspend fun savePlaybackProgress(
        userId: String,
        mediaId: String,
        song: Song?,
        positionMs: Long,
        markPlayed: Boolean
    ): PendingSyncActionEntity {
        require(userId.isNotBlank()) { "User id is required to save playback history" }
        require(mediaId.isNotBlank()) { "Song id is required to save playback history" }
        require(song == null || song.mediaId == mediaId) {
            "Song metadata does not match the playback history id"
        }
        val now = System.currentTimeMillis()
        return database.withTransaction {
            song?.let { cacheSongsPreservingLocalState(listOf(it)) }
            val previous = history.get(userId, mediaId)
            val lastPlayedAt = if (markPlayed || previous == null) {
                now.toUtcTimestamp()
            } else {
                previous.lastPlayedAt
            }
            history.upsert(
                PlaybackHistoryEntity(
                    userId = userId,
                    mediaId = mediaId,
                    positionMs = positionMs.coerceAtLeast(0L),
                    lastPlayedAt = lastPlayedAt
                )
            )
            val existingAction = pendingActions.get(
                userId,
                PendingSyncActionType.HISTORY,
                mediaId
            )
            val shouldMarkPlayed = when {
                markPlayed -> true
                existingAction == null -> false
                existingAction.markPlayed == false -> false
                else -> true
            }
            val action = PendingSyncActionEntity(
                userId = userId,
                actionType = PendingSyncActionType.HISTORY,
                mediaId = mediaId,
                positionMs = positionMs.coerceAtLeast(0L),
                lastPlayedAt = lastPlayedAt,
                markPlayed = shouldMarkPlayed,
                updatedAtEpochMs = nextActionTimestamp(
                    userId,
                    PendingSyncActionType.HISTORY,
                    mediaId
                )
            )
            pendingActions.upsert(action)
            action
        }
    }

    suspend fun mergeHistoryFromServer(userId: String, remoteHistory: List<RecentPlay>) {
        database.withTransaction {
            cacheSongsPreservingLocalState(remoteHistory.map { it.song })
            val pendingMediaIds = pendingActions.getForUser(userId)
                .asSequence()
                .filter { it.actionType == PendingSyncActionType.HISTORY }
                .map { it.mediaId }
                .toSet()
            remoteHistory
                .filter { it.song.mediaId !in pendingMediaIds }
                .forEach { recentPlay ->
                    history.upsert(
                        PlaybackHistoryEntity(
                            userId = userId,
                            mediaId = recentPlay.song.mediaId,
                            positionMs = recentPlay.positionMs.coerceAtLeast(0L),
                            lastPlayedAt = recentPlay.lastPlayedAt
                        )
                    )
                }
        }
    }

    suspend fun updateDownloadStatus(
        mediaId: String,
        status: String,
        localAudioPath: String? = null,
        downloadProgress: Int = 0,
        downloadError: String? = null
    ) {
        require(status in setOf(
            DownloadStatus.NOT_DOWNLOADED,
            DownloadStatus.QUEUED,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.AVAILABLE,
            DownloadStatus.FAILED
        )) { "Unknown download status" }
        require((status == DownloadStatus.AVAILABLE) == !localAudioPath.isNullOrBlank()) {
            "Local file paths are only valid for available downloads"
        }
        require(downloadError.isNullOrBlank() || status == DownloadStatus.FAILED) {
            "Download errors are only valid for failed downloads"
        }
        require(downloadProgress in -1..100) { "Download progress must be between -1 and 100" }
        check(
            songs.updateDownloadStatus(
                mediaId,
                status,
                localAudioPath,
                downloadProgress,
                downloadError?.trim()?.take(MAX_DOWNLOAD_ERROR_LENGTH)
            ) == 1
        ) {
            "Cannot update download state for an uncached song"
        }
    }

    suspend fun updateDownloadProgress(mediaId: String, progress: Int) {
        require(progress in -1..100) { "Download progress must be between -1 and 100" }
        check(songs.updateDownloadProgress(mediaId, progress) == 1) {
            "Cannot update download progress for an uncached song"
        }
    }

    fun observePendingSyncActions(userId: String): Flow<List<PendingSyncActionEntity>> =
        pendingActions.observeForUser(userId)

    suspend fun getPendingSyncActions(userId: String): List<PendingSyncActionEntity> =
        pendingActions.getForUser(userId)

    suspend fun acknowledgeSyncAction(action: PendingSyncActionEntity) {
        pendingActions.deleteIfUnchanged(
            userId = action.userId,
            actionType = action.actionType,
            mediaId = action.mediaId,
            updatedAtEpochMs = action.updatedAtEpochMs
        )
    }

    private suspend fun cacheSongsPreservingLocalState(catalogSongs: List<Song>) {
        if (catalogSongs.isEmpty()) return

        val existingById = songs.getAll().associateBy { it.mediaId }
        songs.upsertAll(
            catalogSongs.map { song ->
                val existing = existingById[song.mediaId]
                CachedSongEntity(
                    mediaId = song.mediaId,
                    title = song.title,
                    subtitle = song.subtitle,
                    songUri = song.songUri,
                    imageUri = song.imageUri,
                    downloadStatus = existing?.downloadStatus
                        ?: DownloadStatus.NOT_DOWNLOADED,
                    downloadProgress = existing?.downloadProgress ?: 0,
                    localAudioPath = existing?.localAudioPath,
                    downloadError = existing?.downloadError,
                    cachedAtEpochMs = System.currentTimeMillis()
                )
            }
        )
    }

    private suspend fun nextActionTimestamp(
        userId: String,
        actionType: String,
        mediaId: String
    ): Long {
        val now = System.currentTimeMillis()
        val existing = pendingActions.get(userId, actionType, mediaId)
        return maxOf(now, (existing?.updatedAtEpochMs ?: 0L) + 1L)
    }

    private fun CachedSongEntity.toSong() = Song(
        mediaId = mediaId,
        title = title,
        subtitle = subtitle,
        songUri = songUri,
        imageUri = imageUri
    )

    private fun CachedSongEntity.toOfflineTrack() = OfflineTrack(
        song = toSong(),
        downloadStatus = downloadStatus,
        downloadProgress = downloadProgress,
        localAudioPath = localAudioPath,
        downloadError = downloadError
    )

    private fun CachedHistoryRow.toRecentPlay() = RecentPlay(
        song = song.toSong(),
        positionMs = positionMs,
        lastPlayedAt = lastPlayedAt
    )

    private fun Long.toUtcTimestamp(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(this))

    private companion object {
        const val MAX_DOWNLOAD_ERROR_LENGTH = 240
    }
}

data class OfflineTrack(
    val song: Song,
    val downloadStatus: String,
    val downloadProgress: Int,
    val localAudioPath: String?,
    val downloadError: String?
)
