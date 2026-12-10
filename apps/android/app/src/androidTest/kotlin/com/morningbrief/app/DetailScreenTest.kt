package com.morningbrief.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Density
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.EpisodeSource
import com.morningbrief.core.model.ScriptCue
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.feature.detail.DetailScreen
import com.morningbrief.feature.detail.DetailUiState
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals

class DetailScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val episode = Episode(
        id = "ep-detail",
        channelId = "ch-news",
        title = "今日要闻：城市更新与 AI 治理新进展",
        date = "2026-11-26",
        durationMs = 1_800_000L,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = null,
        description = "本期梳理今天最重要的三条新闻，并给出背景解读。",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
        script = listOf(
            "第一段文稿：城市更新专项资金进入实施阶段，重点转向后续运营。",
            "第二段文稿：生成式内容标识要求发布，平台需要补齐审核与投诉通道。",
        ),
        sources = listOf(
            EpisodeSource("城市更新专项资金进入实施阶段", "https://example.com/city", "城市观察"),
            EpisodeSource("生成式内容标识要求发布", "https://example.com/ai", "政策简报"),
        ),
        aiDisclaimer = "本节目由 AI 汇总公开报道生成，事实请以原始来源为准；本提示必须完整展示，不能被布局裁掉。",
        commentCount = 12,
    )

    @Test
    fun carouselShowsForEpisodeImages() {
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                        carouselImages = listOf(
                            "https://example.com/cover-a.jpg",
                            "https://example.com/cover-b.jpg",
                        ),
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }

        rule.onNodeWithTag("detail-carousel").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("1/2").assertExists()
    }

    @Test
    fun carouselAutoAdvancesAfterFourSeconds() {
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                        carouselImages = listOf(
                            "https://example.com/cover-a.jpg",
                            "https://example.com/cover-b.jpg",
                        ),
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(5_000)
        rule.waitForIdle()
        rule.onNodeWithText("2/2").assertExists()
    }

    @Test
    fun scriptInlineImageUsesFallbackWhenLoadFails() {
        val imageEpisode = episode.copy(
            script = listOf("第一段文稿 ![配图](https://127.0.0.1:1/t07011.jpg)"),
        )
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = imageEpisode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                        scriptExpanded = true,
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }

        rule.onNodeWithTag("detail-tab-script").performScrollTo().performClick()
        rule.onNodeWithTag("detail-script-toggle").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithTag("detail-inline-image-failed").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("detail-inline-image-failed").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("配图加载失败").assertExists()
    }

    @Test
    fun scriptInlineImageOpensFullScreenPreview() {
        val imageEpisode = episode.copy(
            script = listOf("第一段文稿 ![配图](android.resource://com.morningbrief.app.debug/mipmap/ic_launcher)"),
        )
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = imageEpisode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                        scriptExpanded = true,
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }

        rule.onNodeWithTag("detail-tab-script").performScrollTo().performClick()
        rule.onNodeWithTag("detail-script-toggle").performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithTag("detail-inline-image").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("detail-inline-image").performScrollTo().performClick()
        rule.onNodeWithTag("detail-inline-image-preview").assertExists()
        rule.onNodeWithTag("detail-inline-image-preview").performClick()
        rule.onNodeWithTag("detail-inline-image").assertExists()
    }

    @Test
    fun focusReadingUsesSystemFontAt200Percent() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale = 2f),
            ) {
                MorningBriefTheme {
                    DetailScreen(
                        state = DetailUiState(
                            loading = false,
                            episode = episode,
                            channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                        ),
                        onBack = {},
                        onPlay = { _ -> },
                        onToggleScript = {},
                        onToggleFavorite = {},
                        onDownload = {},
                        onOpenComments = {},
                    )
                }
            }
        }

        rule.onNodeWithTag("detail-focus-entry").performScrollTo().performClick()
        rule.onAllNodesWithTag("focus-font-15").assertCountEquals(0)
        rule.onNodeWithTag("detail-focus-root").assertExists()
        rule.onNodeWithTag("focus-progress").assertExists()
    }

    @Test
    fun aiTipIsCompleteAndScriptExpands() {
        rule.setContent {
            MorningBriefTheme {
                var expanded by remember { mutableStateOf(false) }
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                        scriptExpanded = expanded,
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = { expanded = !expanded },
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }

        rule.onNodeWithTag("detail-ai-tip").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(episode.aiDisclaimer!!).assertExists()
        rule.onNodeWithTag("detail-tab-script").performScrollTo().performClick()
        rule.onNodeWithTag("detail-script-toggle").performScrollTo().performClick()
        rule.onNodeWithText("第二段文稿：生成式内容标识要求发布，平台需要补齐审核与投诉通道。").assertExists()
        rule.onNodeWithContentDescription("收起文稿").assertExists()
    }

    @Test
    fun emptyScriptShowsNonBlankFallback() {
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode.copy(script = emptyList(), sources = emptyList()),
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }

        rule.onNodeWithTag("detail-tab-script").performScrollTo().performClick()
        rule.onNodeWithTag("detail-empty-script").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("detail-script-follow").assertDoesNotExist()
        rule.onNodeWithText("节目简介与音频仍可正常查看；文稿上线后会自动出现在这里。").assertExists()
    }

    @Test
    fun scriptWithoutCuesKeepsStaticReaderAndHidesFollow() {
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }

        rule.onNodeWithTag("detail-tab-script").performScrollTo().performClick()
        rule.onNodeWithTag("detail-script-follow").assertDoesNotExist()
        rule.onNodeWithTag("detail-script-toggle").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(episode.script.first()).assertExists()
    }

    @Test
    fun timelineFollowHighlightsCurrentCueAndTapSeeks() {
        val timedEpisode = episode.copy(
            scriptCues = listOf(
                ScriptCue("第一句文稿", 0L, 6_200L),
                ScriptCue("第二句文稿", 6_200L, 13_200L),
                ScriptCue("第三句文稿", 13_200L, 20_000L),
            ),
        )
        var seekedTo: Long? = null
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = timedEpisode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                    playback = PlaybackState(
                        episode = timedEpisode,
                        isPlaying = true,
                        positionMs = 7_000L,
                        durationMs = 20_000L,
                    ),
                    onSeekTo = { seekedTo = it },
                )
            }
        }

        rule.onNodeWithTag("detail-tab-script").performScrollTo().performClick()
        rule.onNodeWithTag("detail-script-follow").performScrollTo().performClick()
        rule.onNodeWithTag("detail-cue-active-1").assertExists()
        rule.onNodeWithText("第三句文稿").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(13_200L, seekedTo) }
    }

    @Test
    fun horizontalSwipeSwitchesSibling() {
        var opened: String? = null
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                        previousEpisodeId = "ep-prev",
                        nextEpisodeId = "ep-next",
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                    onOpenEpisode = { opened = it },
                )
            }
        }

        rule.onNodeWithTag("detail-root").performTouchInput { swipeLeft() }
        rule.runOnIdle { assertEquals("ep-next", opened) }
        opened = null
        rule.onNodeWithTag("detail-root").performTouchInput { swipeRight() }
        rule.runOnIdle { assertEquals("ep-prev", opened) }
    }

    @Test
    fun verticalSwipeDownAtTopGoesBack() {
        var backCount = 0
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode,
                        channel = Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                    ),
                    onBack = { backCount++ },
                    onPlay = { _ -> },
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                    onOpenComments = {},
                )
            }
        }

        rule.onNodeWithTag("detail-root").performTouchInput { swipeDown() }
        rule.runOnIdle { assertEquals(1, backCount) }
    }
}
