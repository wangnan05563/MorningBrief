package com.morningbrief.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.morningbrief.core.database.EpisodeEntity
import com.morningbrief.core.database.MorningBriefDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T08611 真机回归：三星 Android 15 系统 SQLite 没有 FTS5，
 * 因此这里必须验证 requery 打包后的 SQLite 真的建出虚表，并跑通 20+5 分页。
 */
@RunWith(AndroidJUnit4::class)
class EpisodeSearchInstrumentedTest {
    private lateinit var context: Context
    private lateinit var database: MorningBriefDatabase
    private lateinit var repository: LocalContentRepository

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(MorningBriefDatabase.NAME)
        database = MorningBriefDatabase.build(context)
        repository = LocalContentRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(MorningBriefDatabase.NAME)
    }

    @Test
    fun fts5VirtualTableExistsAndPaginatesTwentyPlusFive() = runBlocking {
        database.episodeDao().insertAll(
            (1..25).map { index ->
                episode(
                    id = "ep-$index",
                    title = "新闻早报 第${index.toString().padStart(2, '0')}期",
                    date = "2026-12-${index.toString().padStart(2, '0')}",
                )
            },
        )

        val ftsTables = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'episode_search'",
        ).use { cursor -> cursor.count }
        assertEquals("requery SQLite 必须提供 FTS5 虚表", 1, ftsTables)

        val first = repository.searchEpisodes("新闻", limit = 20, offset = 0)
        assertEquals(20, first.episodes.size)
        assertTrue(first.hasMore)

        val second = repository.searchEpisodes("新闻", limit = 20, offset = 20)
        assertEquals(5, second.episodes.size)
        assertFalse(second.hasMore)
        assertTrue(first.episodes.map { it.id }.intersect(second.episodes.map { it.id }.toSet()).isEmpty())
    }

    @Test
    fun chineseSubstringWithoutFtsHitFallsBackToLike() = runBlocking {
        database.episodeDao().insertAll(
            listOf(
                episode(id = "ep-a", title = "今天聊人工智能"),
                episode(id = "ep-b", title = "人工智能入门"),
            ),
        )

        // unicode61 不会把中文按词切分，「智能」位于两个标题中间，FTS 零命中后必须走 LIKE。
        val page = repository.searchEpisodes("智能", limit = 20, offset = 0)
        assertEquals(setOf("ep-a", "ep-b"), page.episodes.map { it.id }.toSet())
        assertFalse(page.hasMore)
    }

    @Test
    fun triggersKeepIndexInSyncOnUpdateAndDelete() = runBlocking {
        database.episodeDao().insertAll(
            listOf(episode(id = "ep-live", title = "旧标题：城市观察")),
        )
        assertEquals(1, repository.searchEpisodes("城市", limit = 20, offset = 0).episodes.size)

        database.episodeDao().upsert(
            episode(id = "ep-live", title = "新标题：乡村观察"),
        )
        assertEquals(1, repository.searchEpisodes("乡村", limit = 20, offset = 0).episodes.size)
        assertTrue(repository.searchEpisodes("城市", limit = 20, offset = 0).episodes.isEmpty())

        database.episodeDao().deleteById("ep-live")
        assertTrue(repository.searchEpisodes("乡村", limit = 20, offset = 0).episodes.isEmpty())
    }

    private fun episode(
        id: String,
        title: String,
        date: String = "2026-12-01",
        channelType: String = "news",
    ): EpisodeEntity = EpisodeEntity(
        id = id,
        channelId = "ch-$channelType",
        title = title,
        date = date,
        durationMs = 60_000L,
        audioUrl = "https://example.com/$id.mp3",
        channelType = channelType,
        description = "",
        updatedAt = 1L,
    )
}
