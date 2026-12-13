package com.example.rythmcloud.data.local

import androidx.room.Embedded
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "cached_songs")
data class CachedSongEntity(
    @PrimaryKey val mediaId: String,
    val title: String,
    val subtitle: String,
    val songUri: String,
    val imageUri: String,
    val downloadStatus: String = DownloadStatus.NOT_DOWNLOADED,
    @ColumnInfo(defaultValue = "0") val downloadProgress: Int = 0,
    val localAudioPath: String? = null,
    val downloadError: String? = null,
    val cachedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "offline_favorites",
    primaryKeys = ["userId", "mediaId"]
)
data class FavoriteEntity(
    val userId: String,
    val mediaId: String,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "offline_playback_history",
    primaryKeys = ["userId", "mediaId"]
)
data class PlaybackHistoryEntity(
    val userId: String,
    val mediaId: String,
    val positionMs: Long,
    val lastPlayedAt: String
)

@Entity(
    tableName = "pending_sync_actions",
    primaryKeys = ["userId", "actionType", "mediaId"]
)
data class PendingSyncActionEntity(
    val userId: String,
    val actionType: String,
    val mediaId: String,
    val isFavorite: Boolean? = null,
    val markPlayed: Boolean? = null,
    val positionMs: Long? = null,
    val lastPlayedAt: String? = null,
    val updatedAtEpochMs: Long
)

data class CachedHistoryRow(
    @Embedded val song: CachedSongEntity,
    val positionMs: Long,
    val lastPlayedAt: String
)

object DownloadStatus {
    const val NOT_DOWNLOADED = "NOT_DOWNLOADED"
    const val QUEUED = "QUEUED"
    const val DOWNLOADING = "DOWNLOADING"
    const val AVAILABLE = "AVAILABLE"
    const val FAILED = "FAILED"
}

object PendingSyncActionType {
    const val FAVORITE = "FAVORITE"
    const val HISTORY = "HISTORY"
}
