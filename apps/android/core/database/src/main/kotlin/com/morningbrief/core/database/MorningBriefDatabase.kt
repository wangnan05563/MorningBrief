package com.morningbrief.core.database

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.requery.android.database.sqlite.RequerySQLiteOpenHelperFactory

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
    version = 6,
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

        /** FTS5 虚表名；触发器与查询都从这里取，避免三处字符串写歪。 */
        internal const val FTS_TABLE = "episode_search"

        fun build(context: Context): MorningBriefDatabase =
            Room.databaseBuilder(context, MorningBriefDatabase::class.java, NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .addCallback(searchIndexCallback)
                // 系统 SQLite 不保证编译 FTS5（如部分 Android 15 三星固件）；requery 自带完整编译。
                .openHelperFactory(RequerySQLiteOpenHelperFactory())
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

/**
 * T08611：搜索改用 FTS5 前缀索引，并为旧库回填历史节目。
 * FTS5 不可用时只记警告：搜索仍会走 LIKE 回退，不能因为索引建不起来就阻止升级。
 */
val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        createSearchIndex(db)
    }
}

/**
 * 建 FTS5 虚表、同步触发器并回填历史数据；幂等，可在每次 onOpen 安全调用。
 * 返回 false 表示当前 SQLite 没有 FTS5 模块，调用方应保留 LIKE 回退路径。
 */
internal fun createSearchIndex(db: SupportSQLiteDatabase): Boolean = try {
    db.execSQL(
        """
        CREATE VIRTUAL TABLE IF NOT EXISTS episode_search USING fts5(
            episodeId UNINDEXED,
            title,
            description,
            script,
            tokenize = 'unicode61 remove_diacritics 2'
        )
        """.trimIndent(),
    )
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS episodes_fts_insert AFTER INSERT ON episodes BEGIN
            INSERT INTO episode_search(episodeId, title, description, script)
            VALUES (new.id, new.title, new.description, new.script);
        END
        """.trimIndent(),
    )
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS episodes_fts_update AFTER UPDATE OF title, description, script ON episodes BEGIN
            DELETE FROM episode_search WHERE episodeId = old.id;
            INSERT INTO episode_search(episodeId, title, description, script)
            VALUES (new.id, new.title, new.description, new.script);
        END
        """.trimIndent(),
    )
    db.execSQL(
        """
        CREATE TRIGGER IF NOT EXISTS episodes_fts_delete AFTER DELETE ON episodes BEGIN
            DELETE FROM episode_search WHERE episodeId = old.id;
        END
        """.trimIndent(),
    )
    db.execSQL(
        """
        INSERT INTO episode_search(episodeId, title, description, script)
        SELECT id, title, description, script FROM episodes
        WHERE id NOT IN (SELECT episodeId FROM episode_search)
        """.trimIndent(),
    )
    true
} catch (error: Exception) {
    Log.w("MorningBriefFts", "FTS5 索引不可用，搜索回退 LIKE", error)
    false
}

/**
 * Room 不会在版本未变化时重跑迁移；首次安装与后续打开都由这里保证索引存在。
 * onCreate 时表还是空库，onOpen 的回填语句本身是幂等的，因此两条路径共用。
 */
private val searchIndexCallback = object : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        createSearchIndex(db)
    }

    override fun onOpen(db: SupportSQLiteDatabase) {
        if (!createSearchIndex(db)) {
            // 虚表不存在时触发器也建不出来；清掉残留定义，next open 重新尝试。
            db.execSQL("DROP TRIGGER IF EXISTS episodes_fts_insert")
            db.execSQL("DROP TRIGGER IF EXISTS episodes_fts_update")
            db.execSQL("DROP TRIGGER IF EXISTS episodes_fts_delete")
            db.execSQL("DROP TABLE IF EXISTS episode_search")
        }
    }
}
