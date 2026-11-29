package com.morningbrief.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.database.DownloadEntity
import com.morningbrief.core.designsystem.MorningBriefTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LibraryDownloadsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val touchedEpisodeIds = mutableListOf<String>()
    private var originalQuotaBytes: Long? = null

    @After
    fun cleanup() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        runBlocking {
            touchedEpisodeIds.forEach { container.contentRepository.removeDownloadRecord(it) }
            originalQuotaBytes?.let { container.settingsRepository.setDownloadLimitBytes(it) }
        }
    }

    private fun capture(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/MorningBrief")
        }
        val uri = requireNotNull(
            context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values),
        )
        requireNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun downloadStatesStorageAndQuotaRender() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        val episodes = runBlocking {
            DemoContent.seedIfEmpty(container.contentRepository)
            container.contentRepository.episodes().first()
        }
        assertTrue("测试数据至少需要 4 期节目", episodes.size >= 4)
        val paused = episodes[episodes.size - 4]
        val downloading = episodes[episodes.size - 3]
        val failed = episodes[episodes.size - 2]
        val completed = episodes[episodes.size - 1]
        touchedEpisodeIds += listOf(paused.id, downloading.id, failed.id, completed.id)

        originalQuotaBytes = runBlocking { container.settingsRepository.current().downloadLimitBytes }
        val now = System.currentTimeMillis()
        runBlocking {
            container.settingsRepository.setDownloadLimitBytes(1L * 1024 * 1024 * 1024)
            container.contentRepository.saveDownloadRecord(
                DownloadEntity(
                    episodeId = paused.id,
                    state = "PAUSED",
                    bytes = 3L * 1024 * 1024,
                    totalBytes = 8L * 1024 * 1024,
                    updatedAt = now - 3,
                ),
            )
            container.contentRepository.saveDownloadRecord(
                DownloadEntity(
                    episodeId = downloading.id,
                    state = "DOWNLOADING",
                    bytes = 2L * 1024 * 1024,
                    totalBytes = 8L * 1024 * 1024,
                    updatedAt = now,
                ),
            )
            container.contentRepository.saveDownloadRecord(
                DownloadEntity(
                    episodeId = failed.id,
                    state = "FAILED",
                    bytes = 0L,
                    totalBytes = 8L * 1024 * 1024,
                    error = "ERR_WIFI_REQUIRED|已开启仅 Wi-Fi 下载，请连接 Wi-Fi 后重试",
                    updatedAt = now - 1,
                ),
            )
            container.contentRepository.saveDownloadRecord(
                DownloadEntity(
                    episodeId = completed.id,
                    state = "COMPLETED",
                    bytes = 6L * 1024 * 1024,
                    totalBytes = 6L * 1024 * 1024,
                    updatedAt = now - 2,
                ),
            )
        }
        val records = runBlocking { container.contentRepository.downloads().first() }
        assertTrue(
            "records=${records.map { it.episodeId }} episodes=${episodes.map { it.id }}",
            records.size >= 4,
        )

        rule.setContent {
            MorningBriefTheme {
                LibraryScreen(
                    kind = "downloads",
                    repository = container.contentRepository,
                    downloadManager = container.downloadManager,
                    settingsRepository = container.settingsRepository,
                    onBack = {},
                    onOpenEpisode = {},
                )
            }
        }

        rule.onNodeWithTag("download-storage").assertIsDisplayed()
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("1.0GB", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("download-storage-used").assertTextContains("1.0GB", substring = true)
        rule.onNodeWithTag("download-quota-1gb").assertIsSelected()
        capture("t06571-downloads-storage.png")

        rule.onNodeWithTag("library-downloads")
            .performScrollToNode(hasTestTag("library-item-${downloading.id}"))
        rule.onNodeWithTag("download-state-${downloading.id}", useUnmergedTree = true)
            .assertTextContains("25%", substring = true)
        rule.onNodeWithTag("download-progress-${downloading.id}", useUnmergedTree = true)
            .assertIsDisplayed()

        rule.onNodeWithTag("library-downloads")
            .performScrollToNode(hasTestTag("library-item-${paused.id}"))
        rule.onNodeWithTag("download-state-${paused.id}", useUnmergedTree = true)
            .assertTextContains("已暂停", substring = true)
        rule.onNodeWithTag("download-state-${paused.id}", useUnmergedTree = true)
            .assertTextContains("37%", substring = true)
        rule.onNodeWithTag("resume-download-${paused.id}").assertIsDisplayed()
        capture("t06571-downloads-paused.png")

        rule.onNodeWithTag("library-downloads")
            .performScrollToNode(hasTestTag("library-item-${failed.id}"))
        rule.onNodeWithTag("download-state-${failed.id}", useUnmergedTree = true)
            .assertTextContains("下载失败", substring = true)
        rule.onNodeWithTag("download-error-${failed.id}", useUnmergedTree = true)
            .assertTextContains("仅 Wi-Fi", substring = true)
        capture("t06571-downloads-failed.png")

        rule.onNodeWithTag("library-downloads")
            .performScrollToNode(hasTestTag("library-item-${completed.id}"))
        rule.onNodeWithTag("download-state-${completed.id}", useUnmergedTree = true)
            .assertTextContains("离线可听", substring = true)
        capture("t06571-downloads-completed.png")

        rule.onNodeWithTag("library-downloads")
            .performScrollToNode(hasTestTag("download-storage"))
        rule.onNodeWithTag("download-quota-5gb").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                container.settingsRepository.current().downloadLimitBytes == 5L * 1024 * 1024 * 1024
            }
        }
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText("5.0GB", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("download-storage-used").assertTextContains("5.0GB", substring = true)
        rule.onNodeWithTag("download-quota-5gb").assertIsSelected()
        capture("t06571-downloads-quota5.png")
    }
}
