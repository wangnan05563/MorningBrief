package com.morningbrief.app

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.database.DownloadEntity
import com.morningbrief.core.database.EpisodeEntity
import com.morningbrief.core.designsystem.MBBottomTabBar
import com.morningbrief.core.designsystem.MBBottomTabItem
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBMiniPlayer
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import com.morningbrief.feature.home.ChannelSection
import com.morningbrief.feature.home.HomeFilter
import com.morningbrief.feature.home.HomeScreen
import com.morningbrief.feature.home.HomeUiState
import com.morningbrief.feature.detail.DetailScreen
import com.morningbrief.feature.detail.DetailUiState
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * T06568：NFR-02 的可执行验收。
 *
 * 1. 首页主路径所有可点击节点的触控高度不小于 48dp；
 * 2. 迷你播放器的播放/下一集按钮具备 TalkBack 可读语义；
 * 3. 底部 Tab 用 selectable 暴露选中态，而不是只有 clickable。
 */
class AccessibilityT06568Test {
    @get:Rule
    val rule = createComposeRule()

    private val today = LocalDate.now().toString()
    private val channels = listOf(
        Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "", true),
        Channel("ch-books", "每日听书", ChannelType.AUDIOBOOK, null, "", true),
        Channel("ch-english", "英语晨读", ChannelType.COURSE, null, "", false),
    )

    private fun episode(id: String, channelId: String, title: String) = Episode(
        id = id,
        channelId = channelId,
        title = title,
        date = today,
        durationMs = 1_800_000L,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = null,
        description = "",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
    )

    @Test
    fun homePrimaryClickTargetsMeet48Dp() {
        val hero = episode("hero", "ch-news", "AI 周报：端侧模型与轻量智能体")
        val continuing = episode("continue", "ch-books", "《思考，快与慢》第 12 章")
        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(
                        loading = false,
                        channels = channels,
                        filter = HomeFilter.All,
                        hero = hero,
                        continueEpisode = continuing,
                        continueProgress = PlayProgress("continue", 6_000L, 1_800_000L, false, 0L),
                        briefs = listOf(episode("brief", "ch-news", "今日要闻")),
                        sections = listOf(ChannelSection(channels[1], listOf(continuing), 1)),
                        todayHasContent = true,
                        todayCount = 2,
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

        val density = rule.density.density
        val minPx = 48 * density
        val clickNodes = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue("首页应存在可点击节点", clickNodes.isNotEmpty())
        clickNodes.forEach { node ->
            val label = node.config.getOrNull(SemanticsProperties.Text)
                ?.joinToString("/") { it.text }
                ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
                ?: "无文本"
            assertTrue(
                "可点击节点「$label」高度 ${node.size.height / density}dp 小于 48dp，边界 ${node.boundsInRoot}",
                node.size.height >= minPx,
            )
        }
    }

    @Test
    fun profileClickTargetsMeet48Dp() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                ProfileScreen(
                    container = container,
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSettings = {},
                    onLibrary = {},
                    onCourse = {},
                    onChannels = {},
                    onPreferences = {},
                )
            }
        }
        assertScrollablePageClickTargetsMeet48Dp("我的页", "profile-screen")
    }

    @Test
    fun settingsClickTargetsMeet48Dp() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                SettingsScreen(
                    container = container,
                    guestMode = false,
                    offline = false,
                    onBack = {},
                    onPairing = {},
                    onFeedback = {},
                    onLegal = {},
                    onUpdate = {},
                    onCrashLogs = {},
                    onDownloadManager = {},
                )
            }
        }
        assertScrollablePageClickTargetsMeet48Dp("设置页", "settings-list", requireScroll = true)
    }

    @Test
    fun libraryClickTargetsMeet48Dp() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val root = File(base.cacheDir, "a11y-library-${UUID.randomUUID()}").apply { mkdirs() }
        val isolated = IsolatedContext(base, root)
        val container = AppDataContainer(isolated)
        try {
            runBlocking {
                repeat(10) { index ->
                    val episodeId = "ep-library-$index"
                    container.database.episodeDao().upsert(
                        EpisodeEntity(
                            id = episodeId,
                            channelId = "ch-library",
                            title = "下载项 $index",
                            date = today,
                            durationMs = 60_000L,
                            audioUrl = "asset:///demo_tone.wav",
                            channelType = "news",
                        ),
                    )
                    container.contentRepository.saveDownloadRecord(
                        DownloadEntity(
                            episodeId = episodeId,
                            state = "COMPLETED",
                            bytes = 1024L,
                            totalBytes = 1024L,
                            localUri = "file://${File(isolated.filesDir, "downloads/$episodeId").absolutePath}",
                            updatedAt = index.toLong(),
                        ),
                    )
                }
            }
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
            rule.waitUntil(5_000) {
                runCatching {
                    rule.onNodeWithTag("library-item-ep-library-0").fetchSemanticsNode()
                }.isSuccess
            }
            assertScrollablePageClickTargetsMeet48Dp("资料库", "library-downloads", requireScroll = true)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun detailClickTargetsMeet48Dp() {
        val episode = Episode(
            id = "ep-detail-a11y",
            channelId = "ch-news",
            title = "今日要闻：无障碍触控目标检查",
            date = today,
            durationMs = 1_800_000L,
            audioUrl = "asset:///demo_tone.wav",
            hlsUrl = null,
            coverUrl = null,
            channelType = ChannelType.NEWS,
            description = "检查详情页所有可点击控件是否达到 48dp。",
            script = listOf("第一段文稿用于验证详情页布局。", "第二段文稿同样保持可读。"),
            updatedAt = 0L,
        )
        rule.setContent {
            MorningBriefTheme {
                DetailScreen(
                    state = DetailUiState(
                        loading = false,
                        episode = episode,
                        channel = channels.first(),
                        scriptExpanded = true,
                    ),
                    onBack = {},
                    onPlay = { _ -> },
                    onOpenComments = {},
                    onToggleScript = {},
                    onToggleFavorite = {},
                    onDownload = {},
                )
            }
        }
        assertScrollablePageClickTargetsMeet48Dp("详情页", "detail-root", requireScroll = true)
    }

    @Test
    fun miniPlayerControlsExposeTalkBackLabels() {
        var nextCount = 0
        var toggleCount = 0
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(density = 1f, fontScale = 2f),
            ) {
                MorningBriefTheme {
                    MBMiniPlayer(
                        title = "产品观察：端侧模型如何进入日常",
                        status = "已暂停 · 12:34 / 30:00",
                        progress = 0.4f,
                        cover = {},
                        onClick = {},
                        onToggle = { toggleCount++ },
                        isPlaying = false,
                        onNext = { nextCount++ },
                    )
                }
            }
        }

        rule.onNodeWithContentDescription("继续播放").assertIsDisplayed()
        rule.onNodeWithContentDescription("下一集").assertIsDisplayed()
        rule.onNodeWithText("已暂停 · 12:34 / 30:00").assertExists()
        rule.onNodeWithContentDescription("继续播放").performClick()
        rule.onNodeWithContentDescription("下一集").performClick()
        assertTrue(toggleCount == 1)
        assertTrue(nextCount == 1)
    }

    @Test
    fun bottomTabsExposeSelectedState() {
        rule.setContent {
            MorningBriefTheme {
                MBBottomTabBar(
                    items = listOf(
                        // 图标刻意保持无语义：生产实现是 Canvas，不会向读屏暴露文本。
                        MBBottomTabItem("今日", true, {}, {}),
                        MBBottomTabItem("更新", false, {}, {}),
                    ),
                )
            }
        }

        rule.onNodeWithTag("bottom-tab-今日")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assertIsSelected()
        rule.onNodeWithTag("bottom-tab-更新")
            .assertIsDisplayed()
            .assertIsNotSelected()
    }

    @Test
    fun heroTitleAndBrandMarkSurvive200PercentFontScale() {
        val longTitle = "AI 周报：端侧模型与轻量智能体如何改变普通人的晨间收听体验与工作方式"
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(density = 2f, fontScale = 2f),
            ) {
                MorningBriefTheme {
                    HomeScreen(
                        state = HomeUiState(
                            loading = false,
                            channels = channels,
                            filter = HomeFilter.All,
                            hero = episode("hero", "ch-news", longTitle),
                            todayHasContent = true,
                            todayCount = 1,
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
        }

        rule.onNodeWithTag("home-feed").performScrollToIndex(4)
        val titleLayout = textLayoutFor("hero-title")
        assertFalse("Hero 标题在 200% 字体下不应截断", titleLayout.hasVisualOverflow)
        assertTrue("Hero 标题应至少换到两行", titleLayout.lineCount >= 2)

        val brandNode = rule.onNodeWithTag("brand-mark", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(
            "品牌方块应随字体放大，当前宽度 ${brandNode.size.width}px",
            brandNode.size.width >= 68,
        )
    }

    @Test
    fun capsuleNavKeeps32DpVisualIn48DpHitArea() {
        rule.setContent {
            MorningBriefTheme {
                MBCapsuleNav(
                    title = "详情",
                    leading = {
                        MBIconButton(
                            icon = MBIcon.Back,
                            contentDescription = "返回",
                            onClick = {},
                        )
                    },
                    trailing = {
                        MBIconButton(
                            icon = MBIcon.More,
                            contentDescription = "更多",
                            onClick = {},
                        )
                    },
                )
            }
        }

        val density = rule.density.density
        rule.onNodeWithText("详情").assertIsDisplayed()
        val nav = rule.onNodeWithTag("capsule-nav").fetchSemanticsNode()
        val pill = rule.onNodeWithTag("capsule-nav-pill", useUnmergedTree = true)
            .fetchSemanticsNode()
        val navHeightDp = nav.size.height / density
        val pillHeightDp = pill.size.height / density
        assertTrue("胶囊导航热区应至少 48dp，当前 ${navHeightDp}dp", navHeightDp >= 48f - 0.5f)
        assertTrue("胶囊视觉高度应为 32dp，当前 ${pillHeightDp}dp", pillHeightDp <= 32f + 0.5f)
    }

    private fun assertScrollablePageClickTargetsMeet48Dp(
        page: String,
        rootTag: String,
        requireScroll: Boolean = false,
    ) {
        var scrollCount = 0
        while (scrollCount <= 12) {
            assertAllClickTargetsMeet48Dp("$page[scroll=$scrollCount]")
            val node = rule.onNodeWithTag(rootTag).fetchSemanticsNode()
            val range = node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: break
            val before = range.value()
            if (before >= range.maxValue()) break
            val scrollBy = node.config.getOrNull(SemanticsActions.ScrollBy)?.action ?: break
            if (!scrollBy.invoke(0f, node.size.height.toFloat() * 0.8f)) break
            rule.waitForIdle()
            val after = rule.onNodeWithTag(rootTag).fetchSemanticsNode()
                .config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                ?.value()
                ?: break
            if (after <= before + 1f) break
            scrollCount++
        }
        if (requireScroll) {
            assertTrue("$page 应可滚动并覆盖屏幕外节点", scrollCount > 0)
        }
    }

    private fun assertAllClickTargetsMeet48Dp(page: String) {
        val density = rule.density.density
        val minPx = 48 * density
        val clickNodes = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue("$page 应存在可点击节点", clickNodes.isNotEmpty())
        clickNodes.forEach { node ->
            val label = node.config.getOrNull(SemanticsProperties.Text)
                ?.joinToString("/") { it.text }
                ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")
                ?: "无文本"
            assertTrue(
                "$page 可点击节点「$label」高度 ${node.size.height / density}dp 小于 48dp，边界 ${node.boundsInRoot}",
                node.size.height >= minPx,
            )
        }
    }

    private class IsolatedContext(
        base: Context,
        private val root: File,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = root
        override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
        override fun getDatabasePath(name: String): File =
            File(root, "databases/$name").apply { parentFile?.mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences =
            super.getSharedPreferences("a11y-library-$name", mode)
    }

    private fun textLayoutFor(tag: String): TextLayoutResult {
        val node = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        check(results.isNotEmpty()) { "节点 $tag 未提供文本布局结果" }
        return results.last()
    }
}
