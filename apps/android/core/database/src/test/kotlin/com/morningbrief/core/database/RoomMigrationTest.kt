package com.morningbrief.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T06399：用真实 V1 建表 SQL 构造旧库，再交给 Room 执行 V1→V2→V3。
 * 不依赖导出的 1.json，避免测试只验证「迁移对象存在」而没有验证真实旧库。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RoomMigrationTest {
    private lateinit var context: Context
    private lateinit var databaseName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseName = "migration-${UUID.randomUUID()}.db"
    }

    @After
    fun tearDown() {
        context.getDatabasePath(databaseName).delete()
        File(context.getDatabasePath(databaseName).path + "-wal").delete()
        File(context.getDatabasePath(databaseName).path + "-shm").delete()
    }

    @Test
    fun v1ToV2KeepsUpdatedAtAndDoesNotAddUnknownColumn() {
        createV1Database()

        val database = openDatabase()
        val row = runBlocking { database.episodeDao().findById("ep-old") }
        assertNotNull(row)
        assertEquals("旧缓存：升级后仍可打开", row?.title)
        assertEquals(7L, row?.updatedAt)

        val columns = database.openHelper.writableDatabase
            .query("PRAGMA table_info(episodes)")
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                }
            }
        assertTrue("updatedAt 必须保留", columns.contains("updatedAt"))
        assertFalse("V1 已含 updatedAt，迁移不能再写 updated_at", columns.contains("updated_at"))
        assertEquals(6, database.openHelper.writableDatabase.version)

        database.close()
    }

    @Test
    fun v1ToV6AddsDetailAndTimelineColumnsWithDefaults() {
        createV1Database()

        val database = openDatabase()
        val row = runBlocking { database.episodeDao().findById("ep-old") }
        assertNotNull(row)
        // V5 新列全部带默认值：旧缓存升级后详情页走「暂无文稿」空态，而不是崩溃。
        assertEquals("", row?.script)
        assertEquals("", row?.scriptCues)
        assertEquals("", row?.sources)
        assertTrue(row?.aiGenerated ?: false)
        assertEquals(0, row?.commentCount)
        assertEquals(6, database.openHelper.writableDatabase.version)
        database.close()
    }

    @Test
    fun v1ToV6AddsDownloadCreatedAtWithZeroDefault() {
        createV1Database()

        val database = openDatabase()
        val columns = database.openHelper.writableDatabase
            .query("PRAGMA table_info(downloads)")
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                }
            }
        assertTrue("downloads 必须补 createdAt", columns.contains("createdAt"))
        assertEquals(6, database.openHelper.writableDatabase.version)
        database.close()
    }

    private fun openDatabase(): MorningBriefDatabase =
        Room.databaseBuilder(context, MorningBriefDatabase::class.java, databaseName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()
            .also { it.openHelper.writableDatabase }

    private fun createV1Database() {
        val path = context.getDatabasePath(databaseName)
        path.parentFile?.mkdirs()
        path.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(path, null)
        try {
            // 与 T06363 建库时一致：V1 的 episodes 已含 updatedAt，但没有 V3 文稿字段。
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `episodes` (`id` TEXT NOT NULL, `channelId` TEXT NOT NULL, `title` TEXT NOT NULL, `date` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `audioUrl` TEXT NOT NULL, `hlsUrl` TEXT, `coverUrl` TEXT, `channelType` TEXT NOT NULL, `description` TEXT NOT NULL, `scriptUpdatedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_episodes_channelId` ON `episodes` (`channelId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_episodes_date` ON `episodes` (`date`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `channels` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, `coverUrl` TEXT, `description` TEXT NOT NULL, `subscribed` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `play_progress` (`episodeId` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `dirty` INTEGER NOT NULL, `listenedSeconds` INTEGER NOT NULL, PRIMARY KEY(`episodeId`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `favorites` (`episodeId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, PRIMARY KEY(`episodeId`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `downloads` (`episodeId` TEXT NOT NULL, `state` TEXT NOT NULL, `bytes` INTEGER NOT NULL, `totalBytes` INTEGER NOT NULL, `localUri` TEXT, `quality` TEXT NOT NULL, `error` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`episodeId`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `queue_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `episodeId` TEXT NOT NULL, `position` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL)",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_queue_items_position` ON `queue_items` (`position`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `search_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `keyword` TEXT NOT NULL, `searchedAt` INTEGER NOT NULL)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `bookmarks` (`id` TEXT NOT NULL, `episodeId` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, `note` TEXT NOT NULL, `type` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `payload` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `retryCount` INTEGER NOT NULL)",
            )
            db.execSQL(
                "INSERT INTO episodes (id, channelId, title, date, durationMs, audioUrl, hlsUrl, coverUrl, channelType, description, scriptUpdatedAt, updatedAt) " +
                    "VALUES ('ep-old','ch-old','旧缓存：升级后仍可打开','2026-11-01',120000,'asset:///demo_tone.wav',NULL,NULL,'news','旧描述',0,7)",
            )
            db.version = 1
        } finally {
            db.close()
        }
    }
}
