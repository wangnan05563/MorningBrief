package com.morningbrief.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.morningbrief.feature.home.HomeFilter
import com.morningbrief.feature.home.HomeViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeFlowTest {
    private val app: MorningBriefApplication = ApplicationProvider.getApplicationContext()

    @Test
    fun cachedHomeFlowIsReadyUnder500ms() = runBlocking {
        DemoContent.seedIfEmpty(app.container.contentRepository)
        // 首次查询会触发 Room 建库/打开连接，不计入“缓存读取”性能断言。
        app.container.contentRepository.episodes().first()
        val elapsed = kotlin.system.measureTimeMillis {
            val episodes = app.container.contentRepository.episodes().first()
            assertTrue(episodes.any { it.date == LocalDate.now().toString() })
        }
        assertTrue("cache read took ${elapsed}ms", elapsed < 500)
    }

    @Test
    fun briefsShowThreeUniqueChannelsWithoutHeroDuplicate() = runBlocking {
        DemoContent.seedIfEmpty(app.container.contentRepository)
        val viewModel = HomeViewModel(app.container.contentRepository, app.container.settingsRepository)
        val state = viewModel.uiState.first { !it.loading }

        assertEquals(3, state.briefs.size)
        assertEquals(3, state.briefs.map { it.channelId }.distinct().size)
        assertTrue(state.briefs.all { it.date == LocalDate.now().toString() })
        assertTrue(state.briefs.none { it.id == state.hero?.id })
        // 问候语只能计“今天”的条数，不能把昨天的频道历史一起算进来。
        assertEquals(4, state.todayCount)
    }

    @Test
    fun morningQueueExcludesHeardDownloadedAndQueuedEpisodes() = runBlocking {
        DemoContent.seedIfEmpty(app.container.contentRepository)
        val viewModel = HomeViewModel(app.container.contentRepository, app.container.settingsRepository)
        val state = viewModel.uiState.first { !it.loading }
        val queueIds = app.container.contentRepository.queueIds().first()
        val progress = app.container.contentRepository.progress().first()
        val downloads = app.container.contentRepository.downloads().first()
        val ids = state.morningCandidates.map { it.id }

        assertTrue(ids.size <= 5)
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(state.morningCandidates.all { it.date == LocalDate.now().toString() })
        assertTrue(ids.none { it in queueIds })
        assertTrue(progress.none { it.episodeId in ids && (it.completed || it.positionMs > 0L) })
        assertTrue(downloads.none { it.episodeId in ids && it.state == "COMPLETED" })
    }

    @Test
    fun switchingChannelKeepsOnlyItsEpisodes() = runBlocking {
        DemoContent.seedIfEmpty(app.container.contentRepository)
        val viewModel = HomeViewModel(app.container.contentRepository, app.container.settingsRepository)
        viewModel.uiState.first { !it.loading }

        viewModel.selectFilter(HomeFilter.Channel("ch-news"))
        val news = viewModel.uiState.first { it.filter == HomeFilter.Channel("ch-news") }
        assertEquals("ch-news", news.hero?.channelId)
        assertTrue(news.sections.all { it.channel.id == "ch-news" })
        // M1：晨听候选必须跟随当前首页筛选，不能混入其他频道。
        assertTrue(news.morningCandidates.isNotEmpty())
        assertTrue(news.morningCandidates.all { it.channelId == "ch-news" })

        viewModel.selectFilter(HomeFilter.Channel("ch-books"))
        val books = viewModel.uiState.first { it.filter == HomeFilter.Channel("ch-books") }
        assertEquals("ch-books", books.hero?.channelId)
        assertTrue(books.sections.all { it.channel.id == "ch-books" })
        assertTrue(books.hero?.title?.contains("思考") == true)

        viewModel.selectFilter(HomeFilter.Preferred)
        val preferred = viewModel.uiState.first { it.filter == HomeFilter.Preferred }
        assertTrue(preferred.preferredEmpty)
    }

    @Test
    fun channelWithoutTodayContentFallsIntoEmptyStateInsteadOfShowingYesterdayHero() = runBlocking {
        DemoContent.seedIfEmpty(app.container.contentRepository)
        val episodeDao = app.container.database.episodeDao()
        val todayBook = requireNotNull(episodeDao.findById("ep-books-today"))
        try {
            episodeDao.deleteById("ep-books-today")

            val viewModel = HomeViewModel(app.container.contentRepository, app.container.settingsRepository)
            viewModel.selectFilter(HomeFilter.Channel("ch-books"))
            val state = viewModel.uiState.first {
                it.filter == HomeFilter.Channel("ch-books") && !it.loading
            }

            // AC-02：该频道今天没有更新时，Hero 不能退化成昨天的历史节目。
            assertNull(state.hero)
            assertEquals(0, state.todayCount)
            assertFalse(state.todayHasContent)
            assertFalse(state.hasContent)
        } finally {
            episodeDao.upsert(todayBook)
        }
    }
}
