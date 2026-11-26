package com.morningbrief.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        EpisodeEntity::class,
        ChannelEntity::class,
        PlayProgressEntity::class,
        FavoriteEntity::class,
        DownloadEntity::class,
        QueueItemEntity::class,
        SearchHistoryEntity::class,
        BookmarkEntity::class,
        SyncOpEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class MorningBriefDatabase : RoomDatabase() {
    abstract fun episodeDao(): EpisodeDao
    abstract fun channelDao(): ChannelDao
    abstract fun playbackDao(): PlaybackDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun downloadDao(): DownloadDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun syncOpDao(): SyncOpDao

    companion object {
        const val NAME = "morningbrief.db"

        fun build(context: Context): MorningBriefDatabase =
            Room.databaseBuilder(context, MorningBriefDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}

/**
 * V1 没有缓存新鲜度字段，V2 增加 `episodes.updated_at` 用于「7 天过期」判定。
 * 迁移只加列，不重建表，避免老用户升级时丢失缓存与进度。
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE episodes ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
    }
}
