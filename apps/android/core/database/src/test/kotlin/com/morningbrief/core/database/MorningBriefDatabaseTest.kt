package com.morningbrief.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MorningBriefDatabaseTest {
    private lateinit var database: MorningBriefDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, MorningBriefDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun episodeCrudAndReplacementArePersisted() = runBlocking {
        val id = UUID.randomUUID().toString()
        val episode = EpisodeEntity(
            id = id,
            channelId = "ch-1",
            title = "晨间测试",
            date = "2026-11-26",
            durationMs = 900_000L,
            audioUrl = "https://example.com/a.mp3",
        )
        database.episodeDao().upsert(episode)
        assertEquals("晨间测试", database.episodeDao().findById(id)?.title)
        assertNotNull(database.episodeDao().observeAll().first().firstOrNull { it.id == id })

        val replacement = episode.copy(title = "更新后的标题", updatedAt = 42L)
        database.episodeDao().replaceAll(listOf(replacement))
        assertEquals("更新后的标题", database.episodeDao().findById(id)?.title)
        assertEquals(1, database.episodeDao().observeAll().first().size)

        database.episodeDao().deleteById(id)
        assertNull(database.episodeDao().findById(id))
    }

    @Test
    fun progressAndQueueAreWrittenAtomically() = runBlocking {
        val episodeId = "ep-atomic"
        val progress = PlayProgressEntity(
            episodeId = episodeId,
            positionMs = 12_000L,
            durationMs = 60_000L,
            completed = false,
            updatedAt = 100L,
            dirty = true,
            listenedSeconds = 12L,
        )
        val queue = listOf(
            QueueItemEntity(episodeId = episodeId, position = 0, addedAt = 100L),
            QueueItemEntity(episodeId = "ep-next", position = 1, addedAt = 100L),
        )
        database.playbackDao().saveProgressAndQueue(progress, queue)

        assertEquals(12_000L, database.playbackDao().findProgress(episodeId)?.positionMs)
        assertEquals(listOf(episodeId, "ep-next"), database.playbackDao().readQueue().map { it.episodeId })
    }

    @Test
    fun favoriteToggleKeepsTombstoneForSync() = runBlocking {
        val episodeId = "ep-favorite"
        assertTrue(database.favoriteDao().toggle(episodeId, 10L))
        assertNotNull(database.favoriteDao().findActive(episodeId))

        assertFalse(database.favoriteDao().toggle(episodeId, 20L))
        assertNull(database.favoriteDao().findActive(episodeId))
        val tombstone = database.favoriteDao().find(episodeId)
        assertNotNull(tombstone)
        assertTrue(tombstone?.dirty == true)
        assertEquals(10L, tombstone?.createdAt)
    }

    @Test
    fun searchHistoryKeepsOnlyTenRows() = runBlocking {
        repeat(12) { index ->
            database.searchHistoryDao().recordAndTrim("keyword-$index", index.toLong())
        }
        val rows = database.searchHistoryDao().recent()
        assertEquals(10, rows.size)
        assertEquals("keyword-11", rows.first().keyword)
        assertFalse(rows.any { it.keyword == "keyword-0" })
    }

    @Test
    fun downloadProgressUpdateKeepsListOrderAndUpdatedAt() = runBlocking {
        val dao = database.downloadDao()
        dao.upsert(
            DownloadEntity(
                episodeId = "ep-old",
                state = "DOWNLOADING",
                bytes = 1L,
                totalBytes = 10L,
                createdAt = 200L,
                updatedAt = 100L,
            ),
        )
        dao.upsert(
            DownloadEntity(
                episodeId = "ep-new",
                state = "DOWNLOADING",
                bytes = 2L,
                totalBytes = 10L,
                createdAt = 100L,
                updatedAt = 200L,
            ),
        )

        dao.updateProgress("ep-old", 5L)

        val rows = dao.observeAll().first()
        assertEquals(listOf("ep-old", "ep-new"), rows.map { it.episodeId })
        val updated = rows.first { it.episodeId == "ep-old" }
        assertEquals(5L, updated.bytes)
        assertEquals(100L, updated.updatedAt)
    }
}
