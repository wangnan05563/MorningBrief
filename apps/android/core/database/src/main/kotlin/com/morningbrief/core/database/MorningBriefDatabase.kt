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
    version = 3,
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
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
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

/**
 * V3 为详情页补充文稿/来源/AI 声明与评论数。全部带默认值，老缓存升级后仍可播放，
 * 只是详情页会落到「暂无文稿」的空态而不是崩溃。
 */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE episodes ADD COLUMN script TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE episodes ADD COLUMN sources TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE episodes ADD COLUMN aiGenerated INTEGER NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE episodes ADD COLUMN aiDisclaimer TEXT")
        db.execSQL("ALTER TABLE episodes ADD COLUMN commentCount INTEGER NOT NULL DEFAULT 0")
    }
}
