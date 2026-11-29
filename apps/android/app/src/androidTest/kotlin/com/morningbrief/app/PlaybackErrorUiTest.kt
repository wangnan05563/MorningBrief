package com.morningbrief.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.player.PlaybackErrorKind
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import com.morningbrief.feature.player.PlayerRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlaybackErrorUiTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun offlineErrorShowsRetryAndDownloadsActions() {
        val controller = FakePlayerController(
            PlaybackState(
                episode = Episode(
                    id = "ep-offline",
                    channelId = "ch-tech",
                    title = "AI 周报：端侧模型与轻量智能体",
                    date = "2026-11-26",
                    durationMs = 20_000L,
                    audioUrl = "https://example.invalid/audio.mp3",
                    hlsUrl = null,
                    coverUrl = null,
                    description = "",
                    channelType = ChannelType.NEWS,
                    updatedAt = 0L,
                ),
                durationMs = 20_000L,
                queueSize = 1,
                queueIndex = 0,
                error = "当前无网络，该节目还没有下载",
                errorKind = PlaybackErrorKind.OFFLINE,
            ),
        )
        var downloadsOpened = 0
        rule.setContent {
            val state by controller.state.collectAsState()
            MorningBriefTheme {
                PlayerRoute(
                    state = state,
                    controller = controller,
                    onBack = {},
                    onDriveMode = {},
                    onOpenDownloads = { downloadsOpened++ },
                )
            }
        }

        rule.onNodeWithTag("playerErrorCard").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("当前无网络").assertExists()
        rule.onNodeWithTag("playerErrorCode").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("错误码 ERR_OFFLINE").assertExists()
        rule.onNodeWithTag("playerRetry").performScrollTo().performClick()
        assertTrue(controller.retried)
        rule.onNodeWithTag("playerOpenDownloads").performClick()
        assertTrue(downloadsOpened == 1)
    }
}

private class FakePlayerController(initial: PlaybackState) : PlayerController {
    private val flow = MutableStateFlow(initial)
    override val state: StateFlow<PlaybackState> = flow
    var retried = false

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
    override fun retry() {
        retried = true
    }

    override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
    override fun removeQueueItem(episodeId: String) = Unit
    override fun clearQueue() = Unit
    override fun restoreQueue(episodes: List<Episode>, positionMs: Long) = Unit
    override fun release() = Unit
}
