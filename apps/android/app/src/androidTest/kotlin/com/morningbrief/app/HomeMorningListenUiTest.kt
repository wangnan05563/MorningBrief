package com.morningbrief.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.feature.home.HomeScreen
import com.morningbrief.feature.home.HomeUiState
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class HomeMorningListenUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val today = LocalDate.now().toString()

    private fun episode(id: String, channelId: String) = Episode(
        id = id,
        channelId = channelId,
        title = id,
        date = today,
        durationMs = 60_000L,
        audioUrl = "https://example.com/$id.mp3",
        hlsUrl = null,
        coverUrl = null,
        description = "",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
    )

    @Test
    fun cellularWifiOnlyClickPassesQueueWithoutAutoplay() {
        val channels = listOf(
            Channel("c1", "新闻早报", ChannelType.NEWS, null, "", true),
            Channel("c2", "每日听书", ChannelType.AUDIOBOOK, null, "", true),
        )
        val candidates = listOf(episode("e1", "c1"), episode("e2", "c2"))
        var received: List<Episode>? = null
        var autoPlay: Boolean? = null

        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = channels,
                        hero = episode("hero", "c1"),
                        morningCandidates = candidates,
                        todayHasContent = true,
                        todayCount = 1,
                        wifiOnlyAutoplay = true,
                    ),
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSelectFilter = {},
                    onSearch = {},
                    onOpenEpisode = {},
                    onPlayEpisode = {},
                    onProfile = {},
                    onMorningListen = { episodes, shouldPlay ->
                        received = episodes
                        autoPlay = shouldPlay
                    },
                    wifiAvailable = false,
                )
            }
        }

        rule.onNodeWithTag("home-feed")
            .performScrollToNode(hasTestTag("home-morning-listen"))
        rule.onNodeWithTag("home-morning-listen").assertIsDisplayed().performClick()
        rule.runOnIdle {
            assertEquals(listOf("e1", "e2"), received?.map { it.id })
            assertEquals(false, autoPlay)
        }
    }

    @Test
    fun wifiAllowsAutoPlayAndShowsCandidateCount() {
        val channels = listOf(
            Channel("c1", "新闻早报", ChannelType.NEWS, null, "", true),
            Channel("c2", "每日听书", ChannelType.AUDIOBOOK, null, "", true),
        )
        var autoPlay: Boolean? = null

        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = channels,
                        hero = episode("hero", "c1"),
                        morningCandidates = listOf(episode("e1", "c1"), episode("e2", "c2")),
                        todayHasContent = true,
                        todayCount = 1,
                        wifiOnlyAutoplay = true,
                    ),
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSelectFilter = {},
                    onSearch = {},
                    onOpenEpisode = {},
                    onPlayEpisode = {},
                    onProfile = {},
                    onMorningListen = { _, shouldPlay -> autoPlay = shouldPlay },
                    wifiAvailable = true,
                )
            }
        }

        rule.onNodeWithTag("home-feed")
            .performScrollToNode(hasTestTag("home-morning-listen"))
        rule.onNodeWithText("今日未听 2 条 · 最多加入 5 条").assertIsDisplayed()
        rule.onNodeWithTag("home-morning-listen").performClick()
        rule.runOnIdle { assertEquals(true, autoPlay) }
    }

    @Test
    fun allQueuedDisablesMorningListenCard() {
        val channels = listOf(Channel("c1", "新闻早报", ChannelType.NEWS, null, "", true))
        var clicked = false

        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = channels,
                        hero = episode("hero", "c1"),
                        morningCandidates = emptyList(),
                        todayHasContent = true,
                        todayCount = 1,
                        wifiOnlyAutoplay = true,
                    ),
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSelectFilter = {},
                    onSearch = {},
                    onOpenEpisode = {},
                    onPlayEpisode = {},
                    onProfile = {},
                    onMorningListen = { _, _ -> clicked = true },
                    wifiAvailable = true,
                )
            }
        }

        rule.onNodeWithTag("home-feed")
            .performScrollToNode(hasTestTag("home-morning-listen"))
        rule.onNodeWithTag("home-morning-listen").assertIsNotEnabled()
        rule.onNodeWithText("今日节目已全部在队列或听过了").assertIsDisplayed()
        rule.onNodeWithText("暂无节目").assertIsDisplayed()
        rule.onNodeWithTag("home-morning-listen").performClick()
        rule.runOnIdle {
            assertFalse(clicked)
        }
    }
}
