package com.example.rythmcloud.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CachedSongEntity::class,
        FavoriteEntity::class,
        PlaybackHistoryEntity::class,
        PendingSyncActionEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class OfflineLibraryDatabase : RoomDatabase() {
    abstract fun cachedSongDao(): CachedSongDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun playbackHistoryDao(): PlaybackHistoryDao
    abstract fun pendingSyncActionDao(): PendingSyncActionDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE cached_songs ADD COLUMN downloadProgress INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE pending_sync_actions ADD COLUMN markPlayed INTEGER"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_songs ADD COLUMN downloadError TEXT")
            }
        }
    }
}
