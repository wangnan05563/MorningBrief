package com.morningbrief.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.morningbrief.feature.home.HomeFilter
import com.morningbrief.feature.home.HomeViewModel
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

        viewModel.selectFilter(HomeFilter.Channel("ch-books"))
        val books = viewModel.uiState.first { it.filter == HomeFilter.Channel("ch-books") }
        assertEquals("ch-books", books.hero?.channelId)
        assertTrue(books.sections.all { it.channel.id == "ch-books" })
        assertTrue(books.hero?.title?.contains("思考") == true)

        viewModel.selectFilter(HomeFilter.Preferred)
        val preferred = viewModel.uiState.first { it.filter == HomeFilter.Preferred }
        assertTrue(preferred.preferredEmpty)
    }
}
