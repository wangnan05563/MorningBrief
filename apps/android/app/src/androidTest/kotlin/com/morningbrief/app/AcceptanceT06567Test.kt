package com.morningbrief.app

import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import com.morningbrief.feature.home.ChannelSection
import com.morningbrief.feature.home.HomeFilter
import com.morningbrief.feature.home.HomeScreen
import com.morningbrief.feature.home.HomeUiState
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * T06567：AC-01 / AC-02 / AC-07 的 UI 级验收。
 * AC-03/04/05 由 MainScaffold 实机路径与既有 DetailScreenTest 覆盖，见验收报告。
 */
class AcceptanceT06567Test {
    @get:Rule
    val rule = createComposeRule()

    private val app: MorningBriefApplication = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.now().toString()

    private val channels = listOf(
        Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
        Channel("ch-books", "每日听书", ChannelType.AUDIOBOOK, null, "", true),
        Channel("ch-english", "英语晨读", ChannelType.COURSE, null, "", false),
        Channel("ch-tech", "科技前沿", ChannelType.NEWS, null, "", false),
    )

    private fun episode(id: String, channelId: String, title: String, date: String = today) = Episode(
        id = id,
        channelId = channelId,
        title = title,
        date = date,
        durationMs = 1_200_000L,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = null,
        description = "",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
    )

    @Test
    fun homeFirstScreenShowsDateSearchTabsHeroContinueBriefsAndSections() {
        val hero = episode("hero", "ch-tech", "AI 周报：端侧模型与轻量智能体")
        val brief = episode("brief", "ch-news", "今日要闻：城市更新与 AI 治理新进展")
        val continuing = episode("continue", "ch-books", "《思考，快与慢》第 12 章")
        val story = episode("story", "ch-books", "《噪声》第 3 章")
        val section = ChannelSection(
            channel = channels[1],
            episodes = listOf(continuing, story),
            total = 1,
        )
        val dateText = LocalDate.now().format(DateTimeFormatter.ofPattern("M月d日 · EEEE", Locale.CHINA))

        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = channels,
                        filter = HomeFilter.All,
                        hero = hero,
                        continueEpisode = continuing,
                        continueProgress = PlayProgress("continue", 6_000L, 1_200_000L, false, 0L),
                        briefs = listOf(brief),
                        sections = listOf(section),
                        todayHasContent = true,
                        todayCount = 2,
                        todayLabel = dateText,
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

        rule.onNodeWithText(dateText, substring = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("搜索节目、频道、文稿").assertIsDisplayed()
        rule.onNodeWithText("全部").assertIsDisplayed()
        rule.onNodeWithTag("home-channels").performScrollToNode(hasText("科技前沿"))
        rule.onNodeWithText("科技前沿").assertExists()
        rule.onNodeWithText(hero.title).assertIsDisplayed()
        rule.onNodeWithContentDescription("开始听这期").assertIsDisplayed()
        rule.onNodeWithTag("home-feed").performScrollToNode(hasText("继续收听"))
        rule.onNodeWithText("继续收听").assertIsDisplayed()
        rule.onNodeWithTag("home-feed").performScrollToNode(hasText("今日速览"))
        rule.onNodeWithText("今日速览").assertIsDisplayed()
        rule.onNodeWithTag("home-feed").performScrollToNode(hasTestTag("home-brief-row-brief"))
        rule.onNodeWithTag("home-brief-row-brief").assertIsDisplayed()
        rule.onNodeWithTag("home-feed").performScrollToNode(hasText("为你精选"))
        rule.onNodeWithText("为你精选").assertIsDisplayed()
    }

    @Test
    fun channelWithNoTodayContentShowsPromptAndNoSyntheticCard() {
        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = channels,
                        filter = HomeFilter.Channel("ch-english"),
                        hero = null,
                        sections = emptyList(),
                        todayHasContent = false,
                        todayCount = 0,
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

        rule.onNodeWithText("「英语晨读」今天还没有更新").assertIsDisplayed()
        rule.onNodeWithText("这个频道今天还没有更新，试试其他频道或去频道更新看看。").assertIsDisplayed()
        rule.onNodeWithText("开始收听").assertDoesNotExist()
        rule.onNodeWithText("今日速览").assertDoesNotExist()
    }

    @Test
    fun updatesCategoryFiltersCardsAndKeepsSelectedTab() = runBlocking {
        DemoContent.seedIfEmpty(app.container.contentRepository)
        val screenState = UpdatesScreenState().apply {
            categoryKeyState.value = "channel:ch-tech"
            didAdjustDefaultCategoryState.value = true
        }

        rule.setContent {
            MorningBriefTheme {
                UpdatesScreen(
                    repository = app.container.contentRepository,
                    settingsRepository = app.container.settingsRepository,
                    screenState = screenState,
                    onOpenEpisode = {},
                    onPlayEpisode = {},
                    onOpenPlayer = {},
                    onSearch = {},
                    onProfile = {},
                )
            }
        }

        rule.waitUntil(30_000) {
            rule.onAllNodesWithTag("updates-feed-ep-tech-today").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitUntil(30_000) {
            rule.onAllNodesWithTag("updates-cat-channel:ch-tech").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("updates-feed-ep-tech-today").assertIsDisplayed()
        rule.onNodeWithTag("updates-feed-ep-news-today").assertDoesNotExist()
        rule.onNodeWithTag("updates-cat-channel:ch-tech").assertIsSelected()

        rule.onNodeWithTag("updates-categories").performScrollToNode(hasTestTag("updates-cat-all"))
        rule.onNodeWithTag("updates-cat-all").performClick()
        rule.waitUntil(30_000) {
            rule.onAllNodesWithTag("updates-feed-ep-news-today").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("updates-feed-ep-news-today").assertIsDisplayed()
        rule.onNodeWithTag("updates-cat-all").assertIsSelected()
        assertTrue(screenState.categoryKeyState.value == "all")
    }
}
