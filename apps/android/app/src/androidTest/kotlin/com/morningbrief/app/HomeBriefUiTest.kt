package com.morningbrief.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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
import org.junit.Rule
import org.junit.Test

class HomeBriefUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val today = LocalDate.now().toString()

    private fun episode(id: String, channelId: String, title: String, minutes: Long) = Episode(
        id = id,
        channelId = channelId,
        title = title,
        date = today,
        durationMs = minutes * 60_000L,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = null,
        description = "速览测试内容",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
    )

    @Test
    fun briefsRenderThreeRowsAndOpenDetail() {
        val hero = episode("hero", "ch-tech", "今日焦点", 20)
        val briefs = listOf(
            episode("brief-1", "ch-news", "速览一：城市更新", 30),
            episode("brief-2", "ch-books", "速览二：思考快与慢", 25),
            episode("brief-3", "ch-english", "速览三：晨读表达", 12),
        )
        var opened: String? = null

        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = listOf(
                            Channel("ch-tech", "科技前沿", ChannelType.NEWS, null, "", true),
                            Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
                            Channel("ch-books", "每日听书", ChannelType.AUDIOBOOK, null, "", true),
                            Channel("ch-english", "英语晨读", ChannelType.COURSE, null, "", true),
                        ),
                        hero = hero,
                        briefs = briefs,
                        todayCount = 4,
                    ),
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSelectFilter = {},
                    onSearch = {},
                    onOpenEpisode = { opened = it },
                    onPlayEpisode = {},
                    onProfile = {},
                )
            }
        }

        rule.onNodeWithTag("home-feed").performScrollToNode(hasText("今日速览"))
        rule.onNode(hasText("今日速览")).assertIsDisplayed()
        briefs.forEach { episode ->
            val tag = "home-brief-row-${episode.id}"
            rule.onNodeWithTag("home-feed").performScrollToNode(hasTestTag(tag))
            rule.onNodeWithTag(tag).assertIsDisplayed()
        }
        rule.onNodeWithTag("home-brief-row-brief-1").performClick()
        rule.runOnIdle { assertEquals("brief-1", opened) }
    }
}
