package com.morningbrief.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.data.ContentSyncResult
import com.morningbrief.core.database.ChannelEntity
import com.morningbrief.core.database.DownloadEntity
import com.morningbrief.core.database.EpisodeEntity
import com.morningbrief.core.database.FavoriteEntity
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.database.PlayProgressEntity
import com.morningbrief.core.database.QueueItemEntity
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import com.morningbrief.core.player.PlaybackErrorKind
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import com.morningbrief.feature.detail.DetailScreen
import com.morningbrief.feature.detail.DetailUiState
import com.morningbrief.feature.home.ChannelSection
import com.morningbrief.feature.home.HomeFilter
import com.morningbrief.feature.home.HomeUiState
import com.morningbrief.feature.home.HomeScreen
import com.morningbrief.feature.player.PlayerRoute
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T07202：固定数据 × 3 视口 × 明暗主题的全页面视觉矩阵。
 *
 * 输出到 target app 的 externalFilesDir/visual-matrix/<profile>/<theme>/。
 * 视口由外部 wm size / wm density 固定；本测试只负责渲染和截图。
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class VisualMatrixCaptureTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val args get() = InstrumentationRegistry.getArguments()
    private val profile get() = args.getString("matrixProfile") ?: "local"
    private val theme get() = args.getString("matrixTheme") ?: "light"
    private val dark get() = theme == "dark"

    private var matrixDatabase: MorningBriefDatabase? = null

    private val cover = "file:///android_asset/cover_demo.jpg"
    private val coverNews = "file:///android_asset/cover_news.jpg"

    private val channelAi = Channel(
        id = "ch-ai",
        name = "AI 学习课堂",
        type = ChannelType.COURSE,
        coverUrl = cover,
        iconUrl = cover,
        description = "把 AI 新进展讲成能听懂的故事。",
        subscribed = true,
    )
    private val channelNews = Channel(
        id = "ch-news",
        name = "国际视野",
        type = ChannelType.NEWS,
        coverUrl = coverNews,
        iconUrl = coverNews,
        description = "每天十分钟，听懂世界在发生什么。",
        subscribed = true,
    )
    private val channelSports = Channel(
        id = "ch-sports",
        name = "体育速递",
        type = ChannelType.NEWS,
        coverUrl = null,
        description = "赛场内外的重要瞬间。",
        subscribed = false,
    )
    private val channelHealth = Channel(
        id = "ch-health",
        name = "健康养生",
        type = ChannelType.COURSE,
        coverUrl = null,
        description = "把健康知识讲得可执行。",
        subscribed = false,
    )

    private val episodes = listOf(
        episode(
            id = "ep-hero",
            channel = channelAi,
            title = "AI 周报：端侧模型与轻量智能体",
            date = "2026-12-05",
            durationMs = 8 * 60_000L + 59_000L,
            coverUrl = cover,
            description = "端侧模型正在从演示走向日常：更小的参数、更低的延迟，以及真正能落地的智能体工作流。",
        ),
        episode(
            id = "ep-news",
            channel = channelNews,
            title = "全球市场早报：利率、能源与供应链",
            date = "2026-12-05",
            durationMs = 6 * 60_000L + 30_000L,
            coverUrl = coverNews,
            description = "把今天最重要的三条宏观新闻放在一张图里，帮你在通勤路上建立全局感。",
        ),
        episode(
            id = "ep-focus",
            channel = channelAi,
            title = "为什么你总觉得时间不够用",
            date = "2026-12-05",
            durationMs = 12 * 60_000L + 10_000L,
            coverUrl = cover,
            description = "从注意力预算到任务切换成本，拆开看看「忙」是怎么被制造出来的。",
        ),
        episode(
            id = "ep-sports",
            channel = channelSports,
            title = "一周赛场：年轻球员的第一次决赛",
            date = "2026-12-05",
            durationMs = 9 * 60_000L + 57_000L,
            coverUrl = null,
            description = "比分之外，看看第一次站上决赛舞台的人在想什么。",
        ),
        episode(
            id = "ep-health",
            channel = channelHealth,
            title = "睡眠债不是周末能补回来的",
            date = "2026-12-04",
            durationMs = 7 * 60_000L,
            coverUrl = null,
            description = "睡眠专家解释为什么规律比时长更重要。",
        ),
    )

    private val seedChannels = listOf(channelAi, channelNews, channelSports, channelHealth)
    private val heroEpisode = episodes[0]
    private val detailEpisode = episodes[0]

    private fun episode(
        id: String,
        channel: Channel,
        title: String,
        date: String,
        durationMs: Long,
        coverUrl: String?,
        description: String,
    ): Episode = Episode(
        id = id,
        channelId = channel.id,
        title = title,
        date = date,
        durationMs = durationMs,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = coverUrl,
        description = description,
        channelType = channel.type,
        updatedAt = 0L,
        script = listOf(
            "第一段：这是用于视觉矩阵的固定样本文稿，长度接近真实节目，便于检查正文行高与分页。",
            "第二段：我们关注的不只是信息密度，还有阅读节奏。合适的留白让长文更容易被读完。",
            "第三段：如果你在通勤路上，可以先听一遍，再回到这里看关键数字与来源。",
        ),
        sources = emptyList(),
        commentCount = 12,
    )

    /**
     * 视觉矩阵只操作自己的内存库，禁止 clearAllTables 清空开发者设备上的真实 debug 数据。
     * 设置项暂时复用 app 的 settings store，但数据库与主 App 完全隔离。
     */
    private fun newIsolatedContainer(app: MorningBriefApplication): AppDataContainer {
        val db = Room.inMemoryDatabaseBuilder(app, MorningBriefDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        matrixDatabase = db
        return AppDataContainer(app, isDebugBuild = false, databaseOverride = db)
    }

    private fun seed(container: AppDataContainer) {
        runBlocking {
            val db = container.database
            db.channelDao().insertAll(
                seedChannels.map {
                    ChannelEntity(
                        id = it.id,
                        name = it.name,
                        type = it.type.raw,
                        coverUrl = it.coverUrl,
                        description = it.description,
                        subscribed = it.subscribed,
                        updatedAt = 0L,
                    )
                },
            )
            db.episodeDao().insertAll(
                episodes.map {
                    EpisodeEntity(
                        id = it.id,
                        channelId = it.channelId,
                        title = it.title,
                        date = it.date,
                        durationMs = it.durationMs,
                        audioUrl = it.audioUrl,
                        hlsUrl = it.hlsUrl,
                        coverUrl = it.coverUrl,
                        channelType = it.channelType.raw,
                        description = it.description,
                        script = it.script.joinToString("\n\n"),
                        updatedAt = 0L,
                        commentCount = it.commentCount,
                    )
                },
            )
            db.playbackDao().upsertProgress(
                PlayProgressEntity(
                    episodeId = episodes[1].id,
                    positionMs = 120_000L,
                    durationMs = episodes[1].durationMs,
                    completed = false,
                    updatedAt = 1L,
                    dirty = false,
                ),
            )
            db.playbackDao().upsertProgress(
                PlayProgressEntity(
                    episodeId = episodes[4].id,
                    positionMs = 300_000L,
                    durationMs = episodes[4].durationMs,
                    completed = false,
                    updatedAt = 2L,
                    dirty = false,
                ),
            )
            db.favoriteDao().upsert(FavoriteEntity(episodes[2].id, 1L, 1L, dirty = false))
            db.favoriteDao().upsert(FavoriteEntity(episodes[3].id, 2L, 2L, dirty = false))
            db.downloadDao().upsert(
                DownloadEntity(
                    episodeId = episodes[4].id,
                    state = "COMPLETED",
                    bytes = 8_000_000L,
                    totalBytes = 8_000_000L,
                    localUri = "file:///android_asset/cover_demo.jpg",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            db.playbackDao().insertQueue(
                listOf(
                    QueueItemEntity(episodeId = episodes[0].id, position = 0, addedAt = 1L),
                    QueueItemEntity(episodeId = episodes[1].id, position = 1, addedAt = 2L),
                ),
            )
            container.settingsRepository.setPreferredChannels(setOf(channelAi.id, channelNews.id))
            container.settingsRepository.setPrivacyAccepted(false)
            container.settingsRepository.setIntroSeen(true)
            container.settingsRepository.setThemeMode(if (dark) "dark" else "light")
        }
    }

    private var statusBarInset = 0

    @After
    fun closeMatrixDatabase() {
        matrixDatabase?.close()
        matrixDatabase = null
    }

    private fun hideSystemBars() {
        val window = rule.activity.window
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
        statusBarInset = maxOf(
            insets?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0,
            insets?.getInsets(WindowInsetsCompat.Type.displayCutout())?.top ?: 0,
        )
        // Pixel 5 的 24dp status_bar_height 是 66px，但实际顶部挖孔区为 136px；
        // insets 尚未就绪时不能用 66px，否则会裁掉 App Bar 顶部。
        if (statusBarInset <= 0) statusBarInset = 136
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun capture(name: String) {
        rule.waitForIdle()
        Thread.sleep(900)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var bitmap: Bitmap? = null
        for (attempt in 1..4) {
            bitmap = instrumentation.uiAutomation.takeScreenshot()
            if (bitmap != null) break
            Thread.sleep(700)
        }
        val shot = requireNotNull(bitmap) { "takeScreenshot returned null for $name" }
        val top = statusBarInset.coerceIn(0, shot.height / 4)
        val content = if (top > 0) {
            Bitmap.createBitmap(shot, 0, top, shot.width, shot.height - top)
        } else {
            shot
        }
        val dir = File(
            instrumentation.targetContext.getExternalFilesDir(null),
            "visual-matrix/$profile/$theme",
        ).apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { out ->
            content.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        if (content !== shot) content.recycle()
        shot.recycle()
    }

    private fun waitForTag(tag: String, timeoutMs: Long = 240_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val found = runCatching {
                rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
            }.getOrDefault(false)
            if (found) return
            Thread.sleep(1_000)
        }
        rule.onAllNodesWithTag(tag).fetchSemanticsNodes()
    }

    private fun clickText(text: String) {
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    @Test
    fun capturePages() {
        val app = ApplicationProvider.getApplicationContext<MorningBriefApplication>()
        val container = newIsolatedContainer(app)
        seed(container)
        val player = FakePlayerController()
        rule.runOnUiThread { hideSystemBars() }
        rule.setContent {
            MorningBriefTheme(darkTheme = dark, dynamicColor = false) {
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    MainScaffold(
                        container = container,
                        player = player,
                        guestMode = false,
                        onAcceptPrivacy = {},
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        networkAvailableOverride = true,
                    )
                }
            }
        }
        rule.waitForIdle()
        waitForTag("home-feed")
        Thread.sleep(1_200)
        capture("01-home")

        clickText("更新")
        waitForTag("updates-screen")
        Thread.sleep(1_500)
        capture("02-updates")

        clickText("我的")
        waitForTag("profile-screen")
        Thread.sleep(1_200)
        capture("03-profile")

        rule.onNodeWithContentDescription("设置").performClick()
        rule.waitForIdle()
        Thread.sleep(1_000)
        capture("04-settings")

        rule.onNodeWithContentDescription("返回").performClick()
        rule.waitForIdle()
        clickText("今日")
        waitForTag("home-feed")

        rule.onNodeWithTag("hero-card").performClick()
        waitForTag("detail-focus-entry")
        Thread.sleep(1_500)
        capture("05-detail")
    }

    @Test
    fun captureStates() {
        val player = FakePlayerController()
        var screen by mutableStateOf(MatrixScreen.HomeEmpty)
        rule.runOnUiThread { hideSystemBars() }
        rule.setContent {
            MorningBriefTheme(darkTheme = dark, dynamicColor = false) {
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                when (screen) {
                    MatrixScreen.HomeEmpty -> HomeScreen(
                        state = homeEmpty(),
                        guestMode = false,
                        onAcceptPrivacy = {},
                        onSelectFilter = {},
                        onSearch = {},
                        onOpenEpisode = {},
                        onPlayEpisode = {},
                        onProfile = {},
                    )
                    MatrixScreen.HomeError -> HomeScreen(
                        state = homeWithContent(ContentSyncResult.ERROR),
                        guestMode = false,
                        onAcceptPrivacy = {},
                        onSelectFilter = {},
                        onSearch = {},
                        onOpenEpisode = {},
                        onPlayEpisode = {},
                        onProfile = {},
                        offline = false,
                    )
                    MatrixScreen.HomeOffline -> HomeScreen(
                        state = homeWithContent(ContentSyncResult.OK),
                        guestMode = false,
                        onAcceptPrivacy = {},
                        onSelectFilter = {},
                        onSearch = {},
                        onOpenEpisode = {},
                        onPlayEpisode = {},
                        onProfile = {},
                        offline = true,
                    )
                    MatrixScreen.DetailLoading -> DetailScreen(
                        state = DetailUiState(loading = true),
                        episodeId = detailEpisode.id,
                        onBack = {},
                        onPlay = {},
                        onOpenComments = {},
                        onToggleScript = {},
                        onToggleFavorite = {},
                        onDownload = {},
                    )
                    MatrixScreen.DetailError -> DetailScreen(
                        state = DetailUiState(loading = false, episode = null, loadError = true),
                        episodeId = detailEpisode.id,
                        onBack = {},
                        onPlay = {},
                        onOpenComments = {},
                        onToggleScript = {},
                        onToggleFavorite = {},
                        onDownload = {},
                    )
                    MatrixScreen.DetailOffline -> DetailScreen(
                        state = detailState(),
                        episodeId = detailEpisode.id,
                        onBack = {},
                        onPlay = {},
                        onOpenComments = {},
                        onToggleScript = {},
                        onToggleFavorite = {},
                        onDownload = {},
                        offline = true,
                    )
                    MatrixScreen.DetailFocus -> DetailScreen(
                        state = detailState(),
                        episodeId = detailEpisode.id,
                        initialFocusMode = true,
                        onBack = {},
                        onPlay = {},
                        onOpenComments = {},
                        onToggleScript = {},
                        onToggleFavorite = {},
                        onDownload = {},
                    )
                    MatrixScreen.Player -> PlayerRoute(
                        state = playbackState(),
                        controller = player,
                        onBack = {},
                        onDriveMode = {},
                        onOpenDownloads = {},
                        channelName = channelAi.name,
                        channelIconUrl = channelAi.iconUrl,
                    )
                    MatrixScreen.PlayerError -> PlayerRoute(
                        state = playbackState().copy(
                            isPlaying = false,
                            error = "当前无网络，该节目还没有下载",
                            errorKind = PlaybackErrorKind.OFFLINE,
                        ),
                        controller = player,
                        onBack = {},
                        onDriveMode = {},
                        onOpenDownloads = {},
                        channelName = channelAi.name,
                        channelIconUrl = channelAi.iconUrl,
                    )
                    MatrixScreen.PlayerQueueEmpty -> PlayerRoute(
                        state = playbackState().copy(queueSize = 0, queueIndex = -1, queue = emptyList()),
                        controller = player,
                        onBack = {},
                        onDriveMode = {},
                        onOpenDownloads = {},
                        channelName = channelAi.name,
                        channelIconUrl = channelAi.iconUrl,
                        openQueueInitially = true,
                    )
                }
                }
            }
        }

        rule.waitForIdle()
        val states = listOf(
            MatrixScreen.HomeEmpty to "06-home-empty",
            MatrixScreen.HomeError to "07-home-error",
            MatrixScreen.HomeOffline to "08-home-offline",
            MatrixScreen.DetailLoading to "09-detail-loading",
            MatrixScreen.DetailError to "10-detail-error",
            MatrixScreen.DetailOffline to "11-detail-offline",
            MatrixScreen.DetailFocus to "12-focus",
            MatrixScreen.Player to "13-player",
            MatrixScreen.PlayerError to "14-player-error",
            MatrixScreen.PlayerQueueEmpty to "15-player-queue-empty",
        )
        states.forEach { (target, name) ->
            rule.runOnUiThread { screen = target }
            rule.waitForIdle()
            Thread.sleep(1_200)
            capture(name)
        }
    }

    private fun detailState() = DetailUiState(
        loading = false,
        episode = detailEpisode,
        channel = channelAi,
        favorite = false,
        downloadState = null,
        scriptExpanded = true,
        previousEpisodeId = null,
        nextEpisodeId = episodes[1].id,
    )

    private fun homeEmpty() = HomeUiState(
        loading = false,
        channels = listOf(channelAi, channelNews, channelSports),
        filter = HomeFilter.Preferred,
        preferredEmpty = true,
        todayCount = 0,
        todayLabel = "12月5日 · 星期六",
    )

    private fun homeWithContent(sync: ContentSyncResult) = HomeUiState(
        loading = false,
        channels = listOf(channelAi, channelNews, channelSports),
        filter = HomeFilter.All,
        hero = heroEpisode,
        continueEpisode = episodes[1],
        continueProgress = PlayProgress(
            episodeId = episodes[1].id,
            positionMs = 120_000L,
            durationMs = episodes[1].durationMs,
            completed = false,
            updatedAt = 1L,
        ),
        briefs = listOf(episodes[2], episodes[3]),
        sections = listOf(
            ChannelSection(
                channel = channelNews,
                episodes = listOf(episodes[1], episodes[2]),
                total = 2,
            ),
        ),
        todayCount = 5,
        todayLabel = "12月5日 · 星期六",
        preferredChannelIds = setOf(channelAi.id, channelNews.id),
        syncResult = sync,
    )

    private fun playbackState() = PlaybackState(
        episode = detailEpisode,
        isPlaying = true,
        isBuffering = false,
        positionMs = 42_000L,
        durationMs = detailEpisode.durationMs,
        speed = 1.0f,
        queueSize = 2,
        queueIndex = 0,
        queue = listOf(episodes[0], episodes[1]),
    )

    private enum class MatrixScreen {
        HomeEmpty,
        HomeError,
        HomeOffline,
        DetailLoading,
        DetailError,
        DetailOffline,
        DetailFocus,
        Player,
        PlayerError,
        PlayerQueueEmpty,
    }

    private class FakePlayerController : PlayerController {
        private val mutable = MutableStateFlow(PlaybackState())
        override val state: StateFlow<PlaybackState> = mutable

        override fun play(episode: Episode) {
            mutable.value = mutable.value.copy(episode = episode, isPlaying = true)
        }

        override fun playQueue(episodes: List<Episode>, startIndex: Int) {
            val selected = episodes.getOrNull(startIndex) ?: return
            mutable.value = mutable.value.copy(episode = selected, isPlaying = true, queue = episodes, queueSize = episodes.size, queueIndex = startIndex)
        }

        override fun enqueue(episode: Episode) {
            mutable.value = mutable.value.copy(queue = mutable.value.queue + episode, queueSize = mutable.value.queueSize + 1)
        }

        override fun playAt(index: Int) {
            val selected = mutable.value.queue.getOrNull(index) ?: return
            mutable.value = mutable.value.copy(episode = selected, isPlaying = true, queueIndex = index)
        }

        override fun toggle() {
            mutable.value = mutable.value.copy(isPlaying = !mutable.value.isPlaying)
        }

        override fun pause() {
            mutable.value = mutable.value.copy(isPlaying = false)
        }

        override fun next() = Unit
        override fun previous() = Unit

        override fun seekTo(positionMs: Long) {
            mutable.value = mutable.value.copy(positionMs = positionMs)
        }

        override fun setSpeed(speed: Float) {
            mutable.value = mutable.value.copy(speed = speed)
        }

        override fun retry() = Unit
        override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
        override fun removeQueueItem(episodeId: String) = Unit

        override fun clearQueue() {
            mutable.value = mutable.value.copy(queue = emptyList(), queueSize = 0, queueIndex = -1)
        }

        override fun restoreQueue(episodes: List<Episode>, positionMs: Long) {
            val selected = episodes.firstOrNull() ?: return
            mutable.value = mutable.value.copy(episode = selected, queue = episodes, queueSize = episodes.size, queueIndex = 0, positionMs = positionMs)
        }

        override fun release() = Unit
    }
}
