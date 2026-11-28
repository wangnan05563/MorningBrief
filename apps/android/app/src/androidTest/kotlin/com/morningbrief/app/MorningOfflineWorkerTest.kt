package com.morningbrief.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.morningbrief.core.data.selectMorningOfflineEpisodes
import com.morningbrief.core.model.PlayProgress
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MorningOfflineWorkerTest {
    @Test
    fun workerPreparesThreeBriefsAndThreeContinueItems() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<MorningBriefApplication>()
        val container = app.container
        DemoContent.seedIfEmpty(container.contentRepository)
        container.settingsRepository.setMorningOfflineEnabled(true)
        container.settingsRepository.setMorningOfflineKeepDays(7)
        // 测试断言关注离线包编排，不依赖模拟器当前网络类型；关闭仅 Wi-Fi 避免蜂窝模拟器误判为环境失败。
        container.settingsRepository.setWifiOnlyDownload(false)
        container.contentRepository.allDownloadRecords().forEach {
            container.downloadManager.delete(it.episodeId)
        }
        val now = System.currentTimeMillis()
        listOf("ep-tech-today", "ep-news-yesterday", "ep-books-yesterday").forEachIndexed { index, id ->
            container.contentRepository.saveProgress(
                PlayProgress(
                    episodeId = id,
                    positionMs = 6_000L,
                    durationMs = 20_000L,
                    completed = false,
                    updatedAt = now - index * 1_000L,
                ),
                emptyList(),
            )
        }

        val worker = TestListenableWorkerBuilder<MorningOfflineWorker>(app).build()
        val result = worker.doWork()
        assertTrue(result is ListenableWorker.Result.Success)

        val episodes = container.contentRepository.episodes().first()
        val progress = container.contentRepository.progress().first()
        val selection = selectMorningOfflineEpisodes(
            episodes = episodes,
            progress = progress,
            queueIds = container.contentRepository.queueIds().first(),
            today = LocalDate.now().toString(),
        )
        assertEquals(3, selection.todayBriefs.size)
        assertEquals(listOf("ep-tech-today", "ep-news-yesterday", "ep-books-yesterday"), selection.continueEpisodes.map { it.id })
        assertEquals(6, selection.allEpisodes.size)

        val records = container.contentRepository.allDownloadRecords().associateBy { it.episodeId }
        selection.allEpisodes.forEach { episode ->
            assertEquals("COMPLETED", records[episode.id]?.state)
            assertNotNull(container.downloadManager.localUriFor(episode.id))
        }
        val settings = container.settingsRepository.current()
        assertTrue(settings.morningOfflineLastSuccess)
        assertEquals("已准备 6 条离线内容", settings.morningOfflineLastResult)
        assertTrue(settings.morningOfflineLastRunAt > 0L)
        assertEquals(6, settings.morningOfflineEpisodeIds.size)
    }
}
