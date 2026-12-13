package com.example.rythmcloud.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedSongDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(song: CachedSongEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(songs: List<CachedSongEntity>)

    @Query("SELECT * FROM cached_songs ORDER BY title COLLATE NOCASE")
    fun observeAll(): Flow<List<CachedSongEntity>>

    @Query("SELECT * FROM cached_songs ORDER BY title COLLATE NOCASE")
    suspend fun getAll(): List<CachedSongEntity>

    @Query("SELECT * FROM cached_songs WHERE mediaId = :mediaId")
    suspend fun getByMediaId(mediaId: String): CachedSongEntity?

    @Query("SELECT * FROM cached_songs WHERE mediaId IN (:mediaIds)")
    suspend fun getByMediaIds(mediaIds: List<String>): List<CachedSongEntity>

    @Query(
        """
        UPDATE cached_songs
        SET downloadStatus = :status,
            downloadProgress = :downloadProgress,
            localAudioPath = :localAudioPath,
            downloadError = :downloadError
        WHERE mediaId = :mediaId
        """
    )
    suspend fun updateDownloadStatus(
        mediaId: String,
        status: String,
        localAudioPath: String?,
        downloadProgress: Int,
        downloadError: String?
    ): Int

    @Query(
        """
        UPDATE cached_songs
        SET downloadProgress = :progress
        WHERE mediaId = :mediaId
        """
    )
    suspend fun updateDownloadProgress(mediaId: String, progress: Int): Int
}

@Dao
interface FavoriteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(favorite: FavoriteEntity)

    @Query(
        """
        DELETE FROM offline_favorites
        WHERE userId = :userId AND mediaId = :mediaId
        """
    )
    suspend fun delete(userId: String, mediaId: String)

    @Query(
        """
        SELECT songs.*
        FROM cached_songs AS songs
        INNER JOIN offline_favorites AS favorites ON favorites.mediaId = songs.mediaId
        WHERE favorites.userId = :userId
        ORDER BY favorites.updatedAtEpochMs DESC
        """
    )
    fun observeSongs(userId: String): Flow<List<CachedSongEntity>>

    @Query(
        """
        SELECT songs.*
        FROM cached_songs AS songs
        INNER JOIN offline_favorites AS favorites ON favorites.mediaId = songs.mediaId
        WHERE favorites.userId = :userId
        ORDER BY favorites.updatedAtEpochMs DESC
        """
    )
    suspend fun getSongs(userId: String): List<CachedSongEntity>

    @Query("SELECT mediaId FROM offline_favorites WHERE userId = :userId")
    fun observeMediaIds(userId: String): Flow<List<String>>

    @Query("SELECT * FROM offline_favorites WHERE userId = :userId")
    suspend fun getForUser(userId: String): List<FavoriteEntity>
}

@Dao
interface PlaybackHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: PlaybackHistoryEntity)

    @Query(
        """
        SELECT songs.*, history.positionMs, history.lastPlayedAt
        FROM offline_playback_history AS history
        INNER JOIN cached_songs AS songs ON songs.mediaId = history.mediaId
        WHERE history.userId = :userId
        ORDER BY history.lastPlayedAt DESC
        """
    )
    fun observeRecent(userId: String): Flow<List<CachedHistoryRow>>

    @Query(
        """
        SELECT songs.*, history.positionMs, history.lastPlayedAt
        FROM offline_playback_history AS history
        INNER JOIN cached_songs AS songs ON songs.mediaId = history.mediaId
        WHERE history.userId = :userId
        ORDER BY history.lastPlayedAt DESC
        """
    )
    suspend fun getRecent(userId: String): List<CachedHistoryRow>

    @Query(
        """
        SELECT * FROM offline_playback_history
        WHERE userId = :userId AND mediaId = :mediaId
        """
    )
    suspend fun get(userId: String, mediaId: String): PlaybackHistoryEntity?
}

@Dao
interface PendingSyncActionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(action: PendingSyncActionEntity)

    @Query(
        """
        SELECT * FROM pending_sync_actions
        WHERE userId = :userId
        ORDER BY updatedAtEpochMs ASC
        """
    )
    fun observeForUser(userId: String): Flow<List<PendingSyncActionEntity>>

    @Query(
        """
        SELECT * FROM pending_sync_actions
        WHERE userId = :userId
        ORDER BY updatedAtEpochMs ASC
        """
    )
    suspend fun getForUser(userId: String): List<PendingSyncActionEntity>

    @Query(
        """
        SELECT * FROM pending_sync_actions
        WHERE userId = :userId
            AND actionType = :actionType
            AND mediaId = :mediaId
        """
    )
    suspend fun get(
        userId: String,
        actionType: String,
        mediaId: String
    ): PendingSyncActionEntity?

    @Query(
        """
        DELETE FROM pending_sync_actions
        WHERE userId = :userId
            AND actionType = :actionType
            AND mediaId = :mediaId
            AND updatedAtEpochMs = :updatedAtEpochMs
        """
    )
    suspend fun deleteIfUnchanged(
        userId: String,
        actionType: String,
        mediaId: String,
        updatedAtEpochMs: Long
    )
}
