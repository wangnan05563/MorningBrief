package com.morningbrief.app

import android.app.Activity
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.LocalMBAnimatedVisibilityScope
import com.morningbrief.core.designsystem.LocalMBMessenger
import com.morningbrief.core.designsystem.LocalMBSharedTransitionScope
import com.morningbrief.core.designsystem.MBBottomTabBar
import com.morningbrief.core.designsystem.MBBottomTabItem
import com.morningbrief.core.designsystem.MBCoverArtwork
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MBMessenger
import com.morningbrief.core.designsystem.MBMiniPlayer
import com.morningbrief.core.designsystem.MBProvideNavTransitionScope
import com.morningbrief.core.designsystem.MBVector
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Episode
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import com.morningbrief.feature.detail.DetailRoute
import com.morningbrief.feature.home.HomeRoute
import com.morningbrief.feature.player.PlayerRoute
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MorningBriefDimensions

private data class MainTab(
    val route: String,
    val label: String,
    val icon: MBVector,
)

/** 系统“移除动画”或动画缩放变化时实时生效；0.5x 等缩放按比例缩短 Compose tween。 */
private fun readMotionScale(context: Context): Float {
    if (!ValueAnimator.areAnimatorsEnabled()) return 0f
    return Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ).coerceIn(0f, 10f)
}

private val tabs = listOf(
    MainTab("home", "今日", MBVector.Sun),
    MainTab("updates", "更新", MBVector.Refresh),
    MainTab("profile", "我的", MBVector.Person),
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MainScaffold(
    container: AppDataContainer,
    player: PlayerController,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    contentWindowInsets: WindowInsets = WindowInsets.systemBars,
    networkAvailableOverride: Boolean? = null,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route.orEmpty()
    val playback by player.state.collectAsStateWithLifecycle()
    val channels by container.localContentRepository.channels()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val playingChannel = channels.firstOrNull { it.id == playback.episode?.channelId }
    val isTab = tabs.any { it.route == route }
    val context = LocalContext.current
    var motionScale by remember { mutableFloatStateOf(readMotionScale(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                motionScale = readMotionScale(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun motion(ms: Int): Int =
        if (motionScale <= 0f) 0 else (ms * motionScale).roundToInt().coerceAtLeast(1)
    val colors = LocalMorningBriefColors.current
    val networkStatus = rememberNetworkStatus()
    val networkAvailable = networkAvailableOverride ?: networkStatus.available
    val wifiAvailable = if (networkAvailableOverride != null) false else networkStatus.isWifi
    val updatesScreenState = rememberUpdatesScreenState()
    val startupReported = remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val messenger = remember(snackbarHostState, scope) { MBMessenger(snackbarHostState, scope) }

    LaunchedEffect(playback.episode?.id) {
        if (playback.episode != null) {
            runCatching {
                // 前台 Activity 只负责启动服务；是否进入前台由 MediaSessionService 在真正播放时决定，
                // 避免「恢复队列但暂停」时触发 startForegroundService 5 秒超时。
                context.startService(Intent(context, MorningBriefPlaybackService::class.java))
            }
        }
    }
    // T07165：每段播放会话只记一次起播；rememberSaveable 保证旋转/重建不重复，
    // 进程重启后 session 归零则允许重新记录服务恢复的播放。
    var trackedPlaybackSession by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(playback.playbackSessionId, playback.isPlaying) {
        val id = playback.episode?.id
        val session = playback.playbackSessionId
        if (id != null && playback.isPlaying && session > 0L && trackedPlaybackSession != session) {
            trackedPlaybackSession = session
            container.analytics.track(
                "episode_play",
                mapOf(
                    "episode_id" to id,
                    "channel_id" to playback.episode?.channelId.orEmpty(),
                    "channel_type" to playback.episode?.channelType?.name.orEmpty(),
                    "queue_size" to playback.queue.size.toString(),
                    "startup_ms" to if (playback.playRequestedAtMs > 0L) {
                        (SystemClock.elapsedRealtime() - playback.playRequestedAtMs).toString()
                    } else {
                        "-1"
                    },
                ),
            )
        }
    }

    CompositionLocalProvider(LocalMBMessenger provides messenger) {
    SharedTransitionLayout {
        CompositionLocalProvider(LocalMBSharedTransitionScope provides this) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // T06840：edge-to-edge 下内容必须按系统栏 inset 让位。显式传 systemBars 而不是
        // 依赖版本默认值——顶部状态栏、横屏/折叠屏展开后的左右刘海都由它统一避让；
        // 底部由 bottomBar 自己处理（见下方），Scaffold 不会重复叠加。
        contentWindowInsets = contentWindowInsets,
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // 底栏背景先铺到系统栏区域，再让出导航栏/手势条高度的 inset：
                    // 颜色无缝延伸，miniPlayer 与 tabBar 不会被手势条压住。
                    // 横屏/分屏时 navigationBars 也会带左右 inset，一并生效。
                    .background(colors.card)
                    .windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                if (route != "drive" && route != "profile" && !route.startsWith("settings") && !route.startsWith("episode/") && playback.episode != null) {
                    val title = playback.episode?.title.orEmpty()
                    AnimatedVisibility(
                        visible = !route.startsWith("player"),
                        enter = fadeIn(tween(motion(180))),
                        exit = fadeOut(tween(motion(160))),
                    ) {
                    MBMiniPlayer(
                        title = title,
                        status = when {
                            playback.error != null -> "播放失败，点按重试"
                            playback.isPlaying ->
                                "正在播放 · ${formatTime(playback.positionMs)} / ${formatTime(playback.durationMs)}"
                            else ->
                                "已暂停 · ${formatTime(playback.positionMs)} / ${formatTime(playback.durationMs)}"
                        },
                        progress = if (playback.durationMs > 0L) {
                            (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        },
                        cover = {
                            MBCoverArtwork(
                                coverUrl = playback.episode?.coverUrl,
                                iconUrl = playingChannel?.coverUrl,
                                label = title,
                                seed = playback.episode?.channelId.orEmpty(),
                                modifier = Modifier.size(44.dp),
                                corner = 12.dp,
                                textSize = 16,
                            )
                        },
                        onClick = { navController.navigate("player") },
                        onToggle = player::toggle,
                        isPlaying = playback.isPlaying,
                        onNext = player::next,
                        onPrevious = player::previous,
                        sharedElementKey = playback.episode?.id?.let { "player-$it" },
                        sharedAnimatedVisibilityScope = this,
                    )
                    }
                }
                if (isTab) {
                    MBBottomTabBar(
                        items = tabs.map { tab ->
                            MBBottomTabItem(
                                label = tab.label,
                                selected = route == tab.route,
                                onClick = {
                                    navController.navigate(tab.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { selected ->
                                    MBIconVector(
                                        icon = tab.icon,
                                        color = if (selected) colors.brand else colors.textSecondary,
                                        size = 22.dp,
                                    )
                                },
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(innerPadding),
            // T07184：列表 → 详情使用轻量横向推入 + 淡入，返回反向退出。
            enterTransition = {
                fadeIn(tween(motion(180))) + slideInHorizontally(tween(motion(260))) { it / 10 }
            },
            exitTransition = { fadeOut(tween(motion(140))) + slideOutHorizontally(tween(motion(220))) { -it / 14 } },
            popEnterTransition = { fadeIn(tween(motion(180))) + slideInHorizontally(tween(motion(240))) { -it / 10 } },
            popExitTransition = { fadeOut(tween(motion(140))) + slideOutHorizontally(tween(motion(220))) { it / 14 } },
        ) {
            composable("home") {
                MBProvideNavTransitionScope(this) {
                HomeRoute(
                    repository = container.contentRepository,
                    settingsRepository = container.settingsRepository,
                    guestMode = guestMode,
                    onAcceptPrivacy = onAcceptPrivacy,
                    onSearch = { navController.navigate("search") },
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                    onPlayEpisode = { episode ->
                        scope.launch {
                            // 列表项可能尚无音频地址：起播前先补详情，失败则原样交给播放器报错兜底。
                            val ready = runCatching { container.contentRepository.ensurePlayable(episode) }.getOrDefault(episode)
                            player.play(ready)
                            navController.navigate("episode/${Uri.encode(ready.id)}")
                        }
                    },
                    onProfile = { navController.navigate("profile") },
                    onMorningListen = { candidates, autoPlay ->
                        scope.launch {
                            val resolved = candidates.map { candidate ->
                                runCatching { container.contentRepository.ensurePlayable(candidate) }.getOrDefault(candidate)
                            }
                            val alreadyQueued = player.state.value.queue.map { it.id }.toSet()
                            val fresh = resolved.filter { it.id !in alreadyQueued }
                            if (fresh.isEmpty()) {
                                messenger.show("今日节目已在队列中")
                            } else {
                                fresh.forEach(player::enqueue)
                                if (autoPlay) {
                                    val targetIndex = player.state.value.queue
                                        .indexOfFirst { it.id == fresh.first().id }
                                    if (targetIndex >= 0) player.playAt(targetIndex)
                                    messenger.show("已开始晨听 · 加入 ${fresh.size} 条")
                                } else {
                                    messenger.show("已加入队列 ${fresh.size} 条 · 非 Wi-Fi 网络下未自动播放")
                                }
                            }
                        }
                    },
                    currentEpisode = playback.episode,
                    currentPositionMs = playback.positionMs,
                    currentDurationMs = playback.durationMs,
                    queueSize = playback.queue.size,
                    onOpenListeningPlan = {
                        navController.navigate("player?openQueue=true") {
                            launchSingleTop = true
                        }
                    },
                    offline = !networkAvailable,
                    wifiAvailable = wifiAvailable,
                    onFirstContent = { cacheHit ->
                        if (!startupReported.value) {
                            startupReported.value = true
                            (context as? Activity)?.reportFullyDrawn()
                            // 进程内只允许一次；Activity 重建会重置 startupReported，
                            // 但 StartupTiming 返回 null，不再重复发 home_ready。
                            StartupTiming.reportHomeContentReady()?.let { perf ->
                                container.analytics.track(
                                    "home_ready",
                                    mapOf("page" to "home", "cache_hit" to cacheHit.toString()) + perf,
                                )
                            }
                        }
                    },
                )
                }
            }
            composable("updates") {
                UpdatesScreen(
                    repository = container.contentRepository,
                    settingsRepository = container.settingsRepository,
                    screenState = updatesScreenState,
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                    onPlayEpisode = { episode ->
                        scope.launch {
                            val ready = runCatching { container.contentRepository.ensurePlayable(episode) }.getOrDefault(episode)
                            player.play(ready)
                        }
                    },
                    onOpenPlayer = { navController.navigate("player") },
                    onSearch = { navController.navigate("search") },
                    onProfile = { navController.navigate("profile") },
                    currentEpisode = playback.episode,
                    currentPositionMs = playback.positionMs,
                    currentDurationMs = playback.durationMs,
                    currentIsPlaying = playback.isPlaying,
                    offline = !networkAvailable,
                )
            }
            composable("profile") {
                ProfileScreen(
                    container = container,
                    guestMode = guestMode,
                    onAcceptPrivacy = onAcceptPrivacy,
                    onSettings = { navController.navigate("settings") },
                    onLibrary = { kind ->
                        when (kind) {
                            "recent" -> {
                                updatesScreenState.showHistory()
                                navController.navigate("updates")
                            }
                            "favorites" -> {
                                updatesScreenState.showPreferredFeed()
                                navController.navigate("updates")
                            }
                            else -> navController.navigate("library/$kind")
                        }
                    },
                    onCourse = { navController.navigate("course") },
                    onChannels = {
                        updatesScreenState.showAllFeed()
                        navController.navigate("updates")
                    },
                    onPreferences = { navController.navigate("settings/playback") },
                    offline = !networkAvailable,
                )
            }
            composable("settings") {
                SettingsScreen(
                    container = container,
                    guestMode = guestMode,
                    offline = !networkAvailable,
                    onBack = navController::popBackStack,
                    onPairing = { navController.navigate("pairing") },
                    onFeedback = { navController.navigate("feedback") },
                    onLegal = { kind -> navController.navigate("legal/$kind") },
                    onUpdate = { navController.navigate("update") },
                    onCrashLogs = { navController.navigate("crashes") },
                    onDownloadManager = { navController.navigate("library/downloads") },
                )
            }
            composable("settings/playback") {
                SettingsScreen(
                    container = container,
                    guestMode = guestMode,
                    offline = !networkAvailable,
                    onBack = navController::popBackStack,
                    onPairing = { navController.navigate("pairing") },
                    onFeedback = { navController.navigate("feedback") },
                    onLegal = { kind -> navController.navigate("legal/$kind") },
                    onUpdate = { navController.navigate("update") },
                    onCrashLogs = { navController.navigate("crashes") },
                    onDownloadManager = { navController.navigate("library/downloads") },
                    focus = "playback",
                )
            }
            composable("update") {
                UpdateScreen(blocked = false, onRetry = navController::popBackStack)
            }
            composable("crashes") {
                CrashLogScreen(onBack = navController::popBackStack)
            }
            composable("library/{kind}") { entry ->
                LibraryScreen(
                    kind = entry.arguments?.getString("kind").orEmpty(),
                    repository = container.contentRepository,
                    downloadManager = container.downloadManager,
                    settingsRepository = container.settingsRepository,
                    onBack = navController::popBackStack,
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                    offline = !networkAvailable,
                )
            }
            composable("course") {
                CourseScreen(
                    repository = container.contentRepository,
                    downloadManager = container.downloadManager,
                    onBack = navController::popBackStack,
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                    offline = !networkAvailable,
                )
            }
            composable("feedback") {
                FeedbackScreen(container = container, onBack = navController::popBackStack)
            }
            composable("legal/{kind}") { entry ->
                LegalScreen(
                    container = container,
                    kind = entry.arguments?.getString("kind").orEmpty(),
                    onBack = navController::popBackStack,
                )
            }
            composable("pairing") {
                PairingScreen(
                    container = container,
                    repository = container.contentRepository,
                    settingsRepository = container.settingsRepository,
                    onBack = navController::popBackStack,
                )
            }
            composable("search") {
                SearchScreen(
                    repository = container.contentRepository,
                    onBack = navController::popBackStack,
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                )
            }
            composable("episode/{id}") { entry ->
                val id = entry.arguments?.getString("id").orEmpty()
                MBProvideNavTransitionScope(this) {
                DetailRoute(
                    repository = container.contentRepository,
                    episodeId = id,
                    downloadManager = container.downloadManager,
                    onBack = navController::popBackStack,
                    onPlay = { episode ->
                        scope.launch {
                            val ready = runCatching { container.contentRepository.ensurePlayable(episode) }.getOrDefault(episode)
                            player.play(ready)
                        }
                    },
                    onOpenComments = { navController.navigate("comments/${Uri.encode(id)}") },
                    onOpenEpisode = { targetId ->
                        if (targetId != id) {
                            navController.navigate("episode/${Uri.encode(targetId)}") {
                                popUpTo("episode/${Uri.encode(id)}") { inclusive = true }
                            }
                        }
                    },
                    playback = playback,
                    onTogglePlay = player::toggle,
                    onSeekTo = player::seekTo,
                    onCycleSpeed = {
                        player.setSpeed(
                            when (playback.speed) {
                                1.0f -> 1.25f
                                1.25f -> 1.5f
                                1.5f -> 2.0f
                                else -> 1.0f
                            },
                        )
                    },
                    onAddToQueue = { episode ->
                        scope.launch {
                            val ready = runCatching { container.contentRepository.ensurePlayable(episode) }.getOrDefault(episode)
                            player.enqueue(ready)
                        }
                    },
                    offline = !networkAvailable,
                )
                }
            }
            composable("comments/{id}") { entry ->
                CommentsScreen(
                    episodeId = entry.arguments?.getString("id").orEmpty(),
                    container = container,
                    onBack = navController::popBackStack,
                )
            }
            composable("drive") {
                DriveScreen(
                    state = playback,
                    controller = player,
                    onBack = navController::popBackStack,
                )
            }
            composable(
                "player?openQueue={openQueue}",
                arguments = listOf(
                    navArgument("openQueue") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
                // T07185：迷你播放器 → 全屏播放器从底部推入，收起时向下退出。
                enterTransition = {
                    slideInVertically(tween(motion(300))) { it } + fadeIn(tween(motion(200)))
                },
                exitTransition = { slideOutVertically(tween(motion(240))) { it } + fadeOut(tween(motion(160))) },
                popEnterTransition = { fadeIn(tween(motion(180))) },
                popExitTransition = { slideOutVertically(tween(motion(260))) { it } + fadeOut(tween(motion(160))) },
            ) { entry ->
                MBProvideNavTransitionScope(this) {
                PlayerRoute(
                    state = playback,
                    controller = player,
                    onBack = navController::popBackStack,
                    onDriveMode = { navController.navigate("drive") },
                    onOpenDownloads = { navController.navigate("library/downloads") },
                    channelName = playingChannel?.name.orEmpty(),
                    channelIconUrl = playingChannel?.coverUrl,
                    openQueueInitially = entry.arguments?.getBoolean("openQueue") == true,
                    sharedElementKey = playback.episode?.id?.let { "player-$it" },
                )
                }
            }
        }
    }
        }
    }
    }
}

@Composable
private fun UpdatesPlaceholderScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        Text("更新", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(MorningBriefSpacing.lg)) {
                Text("更新流即将接入", fontWeight = FontWeight.SemiBold)
                Text(
                    "分页、频道筛选与已播放标记将在后续任务完成。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProfilePlaceholderScreen(
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onPairing: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        Text("我的", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(if (guestMode) "游客" else "已启用网络", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (guestMode) {
            Button(onClick = onAcceptPrivacy) { Text("同意隐私政策并启用网络") }
        }
        MBIconAction(
            icon = MBIcon.Key,
            contentDescription = "配对码登录",
            onClick = onPairing,
            style = MBIconActionStyle.Soft,
            modifier = Modifier.fillMaxWidth(),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text("统计、课程与设置将在后续任务接入。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PlayerPlaceholderScreen(
    state: PlaybackState,
    controller: PlayerController,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        MBIconAction(
            icon = MBIcon.ArrowDown,
            contentDescription = "收起",
            onClick = onBack,
        )
        Text(state.episode?.title.orEmpty().ifBlank { "还没有播放内容" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("${formatTime(state.positionMs)} / ${formatTime(state.durationMs)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(
            progress = { if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
        MBIconAction(
            icon = if (state.isPlaying) MBIcon.Pause else MBIcon.Play,
            contentDescription = if (state.isPlaying) "暂停" else "播放",
            onClick = controller::toggle,
            style = MBIconActionStyle.Pill,
            pillHeight = MorningBriefDimensions.playButton,
            pillMinWidth = MorningBriefDimensions.playButton,
            iconSize = MorningBriefDimensions.iconLg,
        )
        Text("全屏播放器、倍速、睡眠与队列将在后续任务实现。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SimpleBackScreen(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        MBIconAction(
            icon = MBIcon.Back,
            contentDescription = "返回",
            onClick = onBack,
        )
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
}
