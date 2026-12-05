package com.morningbrief.app

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.feature.detail.DetailScreen
import com.morningbrief.feature.detail.DetailUiState
import java.io.File
import org.junit.Rule
import org.junit.Test

/** T07168 证据：直接渲染 DetailScreen 的加载 / 错误 / 离线三态并落盘。 */
class DetailStateEvidenceTest {
    @get:Rule
    val rule = createComposeRule()

    private val episode = Episode(
        id = "ep-state",
        channelId = "ch-news",
        title = "今日要闻：城市更新与 AI 治理新进展",
        date = "2026-12-05",
        durationMs = 1_800_000L,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = null,
        description = "本期梳理今天最重要的三条新闻，并给出背景解读。",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
        script = listOf("第一段文稿：用于验证详情加载失败与离线状态下的排版。"),
        sources = emptyList(),
        aiDisclaimer = null,
        commentCount = 12,
    )

    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dir = instrumentation.targetContext.getExternalFilesDir("evidence")!!
        dir.mkdirs()
        rule.waitForIdle()
        Thread.sleep(1_500)
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(dir, name).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun captureErrorOnly() {
        var state by mutableStateOf(DetailUiState(loading = false, episode = null, loadError = true))
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = state,
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                    offline = false,
                )
            }
        }
        Thread.sleep(6_000)
        capture("detail-error-only.png")
    }

    @Test
    fun captureAllStates() {
        var state by mutableStateOf(DetailUiState(loading = true, episode = null))
        var offline by mutableStateOf(false)
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = state,
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                    offline = offline,
                )
            }
        }
        capture("detail-loading.png")

        rule.runOnUiThread {
            state = DetailUiState(loading = false, episode = null, loadError = true)
        }
        capture("detail-error.png")

        rule.runOnUiThread {
            offline = true
            state = DetailUiState(
                loading = false,
                episode = episode,
                channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
            )
        }
        capture("detail-offline.png")
    }
}
