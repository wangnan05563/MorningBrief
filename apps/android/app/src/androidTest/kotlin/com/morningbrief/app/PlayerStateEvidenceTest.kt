package com.morningbrief.app

import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.player.PlaybackErrorKind
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import com.morningbrief.feature.player.PlayerRoute
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.Test

/** T07168 证据：全屏播放器的队列空 / 缓冲 / 错误三态。 */
class PlayerStateEvidenceTest {
    @get:Rule
    val rule = createComposeRule()

    private val episode = Episode(
        id = "ep-player",
        channelId = "ch-news",
        title = "今日要闻：城市更新与 AI 治理新进展",
        date = "2026-12-05",
        durationMs = 1_800_000L,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = null,
        description = "",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
    )

    private fun render(state: PlaybackState) {
        val controller = EvidencePlayerController(state)
        rule.setContent {
            val live by controller.state.collectAsState()
            MorningBriefTheme {
                PlayerRoute(
                    state = live,
                    controller = controller,
                    onBack = {},
                    onDriveMode = {},
                    onOpenDownloads = {},
                )
            }
        }
        Thread.sleep(6_000)
    }

    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dir = instrumentation.targetContext.getExternalFilesDir("evidence")!!
        dir.mkdirs()
        rule.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(dir, name).outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun captureQueueEmpty() {
        render(PlaybackState(episode = null, queueSize = 0))
        capture("player-queue-empty.png")
    }

    @Test
    fun captureBuffering() {
        render(
            PlaybackState(
                episode = episode,
                isBuffering = true,
                durationMs = episode.durationMs,
                queueSize = 1,
                queueIndex = 0,
                queue = listOf(episode),
            ),
        )
        capture("player-buffering.png")
    }

    @Test
    fun captureError() {
        render(
            PlaybackState(
                episode = episode,
                durationMs = episode.durationMs,
                queueSize = 1,
                queueIndex = 0,
                queue = listOf(episode),
                error = "当前无网络，该节目还没有下载",
                errorKind = PlaybackErrorKind.OFFLINE,
            ),
        )
        capture("player-error.png")
    }
}

private class EvidencePlayerController(initial: PlaybackState) : PlayerController {
    private val flow = MutableStateFlow(initial)
    override val state: StateFlow<PlaybackState> = flow

    override fun play(episode: Episode) = Unit
    override fun playQueue(episodes: List<Episode>, startIndex: Int) = Unit
    override fun enqueue(episode: Episode) = Unit
    override fun playAt(index: Int) = Unit
    override fun toggle() = Unit
    override fun pause() = Unit
    override fun next() = Unit
    override fun previous() = Unit
    override fun seekTo(positionMs: Long) = Unit
    override fun setSpeed(speed: Float) = Unit
    override fun retry() = Unit
    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
    override fun removeQueueItem(episodeId: String) = Unit
    override fun clearQueue() = Unit
    override fun restoreQueue(episodes: List<Episode>, positionMs: Long) = Unit
    override fun release() = Unit
}
