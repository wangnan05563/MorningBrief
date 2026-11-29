package com.morningbrief.app

import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.database.EpisodeEntity
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DownloadConcurrencyTest {
    private lateinit var container: com.morningbrief.core.data.AppDataContainer
    private lateinit var server: SlowHttpServer
    private lateinit var episodeId: String
    private var originalWifiOnly = false
    private var originalQuota = 0L
    private var initialized = false

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext() as MorningBriefApplication
        container = app.container
        server = SlowHttpServer()
        episodeId = "test-download-${UUID.randomUUID()}"
        runBlocking {
            originalWifiOnly = container.settingsRepository.current().wifiOnlyDownload
            originalQuota = container.settingsRepository.current().downloadLimitBytes
            container.settingsRepository.setWifiOnlyDownload(false)
            container.settingsRepository.setDownloadLimitBytes(100L * 1024 * 1024)
            container.database.episodeDao().upsert(
                EpisodeEntity(
                    id = episodeId,
                    channelId = "ch-test",
                    title = "并发下载测试",
                    date = LocalDate.now().toString(),
                    durationMs = 60_000L,
                    audioUrl = server.url(),
                    channelType = "news",
                ),
            )
            initialized = true
        }
    }

    @After
    fun tearDown() {
        if (initialized) {
            runBlocking {
                container.downloadManager.delete(episodeId)
                container.database.episodeDao().deleteById(episodeId)
                container.settingsRepository.setWifiOnlyDownload(originalWifiOnly)
                container.settingsRepository.setDownloadLimitBytes(originalQuota)
            }
        }
        server.close()
    }

    @Test
    fun deletingWhileBatchDownloadingCancelsAndDoesNotResurrectRecord() = runBlocking {
        val batch = async(Dispatchers.IO) {
            container.downloadManager.downloadBatch(listOf(episodeId))
        }
        awaitDownloading()

        container.downloadManager.delete(episodeId)
        val results = batch.await()

        assertTrue("删除后批次不应再返回该集结果", results.isEmpty())
        assertNull(container.contentRepository.downloadRecord(episodeId))
        assertFalse(container.downloadManager.isActive(episodeId))
        delay(300)
        assertNull("删除后不允许下载协程把记录写回", container.contentRepository.downloadRecord(episodeId))
    }

    @Test
    fun enqueueAfterDeleteStartsFreshDownloadAndCanBeDeletedAgain() = runBlocking {
        val first = async(Dispatchers.IO) {
            container.downloadManager.downloadBatch(listOf(episodeId))
        }
        awaitDownloading()
        container.downloadManager.delete(episodeId)
        first.await()
        assertNull(container.contentRepository.downloadRecord(episodeId))

        container.downloadManager.enqueue(episodeId)
        awaitDownloading()
        assertTrue(container.downloadManager.isActive(episodeId))

        container.downloadManager.delete(episodeId)
        assertNull(container.contentRepository.downloadRecord(episodeId))
        assertFalse(container.downloadManager.isActive(episodeId))
    }

    private suspend fun awaitDownloading() {
        withTimeout(15_000L) {
            while (true) {
                val record = container.contentRepository.downloadRecord(episodeId)
                if (record?.state == "DOWNLOADING") return@withTimeout
                delay(25L)
            }
        }
    }
}
