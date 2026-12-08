package com.morningbrief.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T08611：搜索分页的 JVM 侧回归。
 * 这里用内存库；JVM 侧没有 FTS5 时会自然走 LIKE 回退，正好锁定「索引缺失仍可搜索」。
 * FTS5 前缀/触发器同步由 [EpisodeSearchInstrumentedTest] 在真机上验证。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EpisodeSearchTest {
    private lateinit var database: MorningBriefDatabase
    private lateinit var repository: LocalContentRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, MorningBriefDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LocalContentRepository(database)
        runBlocking {
            database.episodeDao().insertAll(
                (1..25).map { index ->
                    episode(
                        id = "ep-$index",
                        title = "新闻早报 第${index.toString().padStart(2, '0')}期",
                        description = "每日资讯汇总",
                        channelType = if (index % 2 == 0) "news" else "audiobook",
                        date = "2026-12-${index.toString().padStart(2, '0')}",
                    )
                },
            )
        }
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun likeFallbackPagesTwentyThenFiveWithoutOverlap() = runBlocking {
        val first = repository.searchEpisodes("新闻", limit = 20, offset = 0)
        assertEquals(20, first.episodes.size)
        assertTrue("第一页必须提示还有下一页", first.hasMore)

        val second = repository.searchEpisodes("新闻", limit = 20, offset = 20)
        assertEquals(5, second.episodes.size)
        assertFalse(second.hasMore)
        assertTrue(
            "两页不能有重复节目",
            first.episodes.map { it.id }.intersect(second.episodes.map { it.id }.toSet()).isEmpty(),
        )
    }

    @Test
    fun likeFallbackHonoursChannelTypeFilter() = runBlocking {
        val news = repository.searchEpisodes("新闻", channelType = "news", limit = 20, offset = 0)
        assertEquals(12, news.episodes.size)
        assertTrue(news.episodes.all { it.channelType == "news" })

        val audiobook = repository.searchEpisodes("新闻", channelType = "audiobook", limit = 20, offset = 0)
        assertEquals(13, audiobook.episodes.size)
        assertTrue(audiobook.episodes.all { it.channelType == "audiobook" })
    }

    @Test
    fun likeFallbackTreatsPercentAndUnderscoreAsLiterals() = runBlocking {
        database.episodeDao().insertAll(
            listOf(
                episode(id = "ep-percent", title = "100% 纯棉"),
                episode(id = "ep-underscore", title = "a_b"),
                episode(id = "ep-plain", title = "axb"),
            ),
        )

        val percent = repository.searchEpisodes("%", limit = 20, offset = 0)
        assertEquals(listOf("ep-percent"), percent.episodes.map { it.id })

        val underscore = repository.searchEpisodes("_", limit = 20, offset = 0)
        assertEquals(listOf("ep-underscore"), underscore.episodes.map { it.id })
    }

    @Test
    fun blankKeywordReturnsEmptyWithoutQuerying() = runBlocking {
        val page = repository.searchEpisodes("   ", limit = 20, offset = 0)
        assertTrue(page.episodes.isEmpty())
        assertFalse(page.hasMore)
    }

    private fun episode(
        id: String,
        title: String,
        description: String = "",
        channelType: String = "news",
        date: String = "2026-12-01",
    ): EpisodeEntity = EpisodeEntity(
        id = id,
        channelId = "ch-$channelType",
        title = title,
        date = date,
        durationMs = 60_000L,
        audioUrl = "https://example.com/$id.mp3",
        channelType = channelType,
        description = description,
        updatedAt = 1L,
    )
}
