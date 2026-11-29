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
    version = 5,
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
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}

/**
 * V1 的 EpisodeEntity 已经包含 `updatedAt`（T06363 建库时落库），V2 只是把它确认为
 * 缓存新鲜度字段，因此迁移不需要再加列。早期实现误加 `updated_at`，会让 Room
 * 在 V1→V2 升级时因多出未知列而校验失败；这里保持空迁移，由 T06399 的旧库测试锁定。
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // V1 已含 updatedAt；仅提升版本号，保留原表与原数据。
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

/**
 * T06564：听读同步需要逐句时间轴。新列默认空串，老缓存升级后仍走「无时间轴」
 * 降级：只展示静态文稿，不显示跟随开关。
 */
val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE episodes ADD COLUMN scriptCues TEXT NOT NULL DEFAULT ''")
    }
}

/**
 * M7：下载列表需要稳定的入队顺序，避免进度更新（updatedAt 变化）导致条目跳动。
 * 老记录没有真实入队时间，统一给 0，查询再按 episodeId 兜底排序。
 */
val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE downloads ADD COLUMN createdAt INTEGER NOT NULL DEFAULT 0")
    }
}
