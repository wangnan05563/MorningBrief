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
import com.morningbrief.core.model.PlayProgress
import com.morningbrief.feature.home.ChannelSection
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
    fun storyListExcludesHeroBriefsAndContinueAndKeepsFour() {
        val channel = Channel("c1", "新闻早报", ChannelType.NEWS, null, "", true)
        val hero = episode("hero", "c1")
        val brief = episode("brief", "c1")
        val continueEpisode = episode("continue", "c1")
        val stories = (1..5).map { episode("story-$it", "c1") }
        val all = listOf(hero, brief, continueEpisode) + stories

        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = listOf(channel),
                        hero = hero,
                        continueEpisode = continueEpisode,
                        continueProgress = PlayProgress("continue", 12_000L, 60_000L, false, 1L),
                        briefs = listOf(brief),
                        todayHasContent = true,
                        todayCount = all.size,
                        sections = listOf(ChannelSection(channel, all, all.size)),
                    ),
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSelectFilter = {},
                    onSearch = {},
                    onOpenEpisode = {},
                    onPlayEpisode = {},
                    onProfile = {},
                )
            }
        }

        rule.onNodeWithTag("home-feed").performScrollToNode(hasTestTag("home-story-story-4"))
        // M10：Hero/Brief/续听也在 sections 中，若不去重会触发 LazyColumn 重复 key；能渲染即说明排除了重复项。
        rule.onNodeWithTag("home-story-story-4").assertExists()
        rule.onNodeWithTag("home-story-story-5").assertDoesNotExist()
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
        rule.onNodeWithText("今日暂无可加入的在线节目").assertIsDisplayed()
        rule.onNodeWithText("暂无节目").assertIsDisplayed()
        rule.onNodeWithTag("home-morning-listen").performClick()
        rule.runOnIdle {
            assertFalse(clicked)
        }
    }
}
