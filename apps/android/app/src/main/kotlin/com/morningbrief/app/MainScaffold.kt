package com.morningbrief.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Episode
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import com.morningbrief.feature.detail.DetailRoute
import com.morningbrief.feature.home.HomeRoute
import com.morningbrief.feature.player.PlayerRoute
import kotlinx.coroutines.flow.StateFlow

private data class MainTab(val route: String, val label: String, val glyph: String)

private val tabs = listOf(
    MainTab("home", "今日", "☀"),
    MainTab("updates", "更新", "↻"),
    MainTab("profile", "我的", "◎"),
)

@Composable
fun MainScaffold(
    container: AppDataContainer,
    player: PlayerController,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route.orEmpty()
    val playback by player.state.collectAsStateWithLifecycle()
    val isTab = tabs.any { it.route == route }
    val context = LocalContext.current
    val networkAvailable = rememberNetworkAvailable()
    val updatesScreenState = rememberUpdatesScreenState()

    LaunchedEffect(playback.episode?.id) {
        if (playback.episode != null) {
            runCatching {
                // 前台 Activity 只负责启动服务；是否进入前台由 MediaSessionService 在真正播放时决定，
                // 避免「恢复队列但暂停」时触发 startForegroundService 5 秒超时。
                context.startService(Intent(context, MorningBriefPlaybackService::class.java))
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                if (route != "player" && route != "drive" && playback.episode != null) {
                    MiniPlayerBar(
                        state = playback,
                        onToggle = player::toggle,
                        onNext = player::next,
                        onClick = { navController.navigate("player") },
                    )
                }
                if (isTab) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            NavigationBarItem(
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
                                icon = { Text(tab.glyph) },
                                label = { Text(tab.label) },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(innerPadding),
        ) {
            composable("home") {
                HomeRoute(
                    repository = container.contentRepository,
                    settingsRepository = container.settingsRepository,
                    guestMode = guestMode,
                    onAcceptPrivacy = onAcceptPrivacy,
                    onSearch = { navController.navigate("search") },
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                    onPlayEpisode = { episode ->
                        player.play(episode)
                        navController.navigate("episode/${Uri.encode(episode.id)}")
                    },
                    onProfile = { navController.navigate("profile") },
                )
            }
            composable("updates") {
                UpdatesScreen(
                    repository = container.contentRepository,
                    settingsRepository = container.settingsRepository,
                    screenState = updatesScreenState,
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                    onPlayEpisode = { episode -> player.play(episode) },
                    onOpenPlayer = { navController.navigate("player") },
                    onSearch = { navController.navigate("search") },
                    onProfile = { navController.navigate("profile") },
                )
            }
            composable("profile") {
                ProfileScreen(
                    container = container,
                    guestMode = guestMode,
                    onAcceptPrivacy = onAcceptPrivacy,
                    onPairing = { navController.navigate("pairing") },
                    onLibrary = { kind -> navController.navigate("library/$kind") },
                    onCourse = { navController.navigate("course") },
                    onFeedback = { navController.navigate("feedback") },
                    onLegal = { kind -> navController.navigate("legal/$kind") },
                    onUpdate = { navController.navigate("update") },
                    onCrashLogs = { navController.navigate("crashes") },
                    onDriveMode = { navController.navigate("drive") },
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
                    onBack = navController::popBackStack,
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                )
            }
            composable("course") {
                CourseScreen(
                    repository = container.contentRepository,
                    downloadManager = container.downloadManager,
                    onBack = navController::popBackStack,
                    onOpenEpisode = { id -> navController.navigate("episode/${Uri.encode(id)}") },
                )
            }
            composable("feedback") {
                FeedbackScreen(onBack = navController::popBackStack)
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
                DetailRoute(
                    repository = container.contentRepository,
                    episodeId = id,
                    downloadManager = container.downloadManager,
                    onBack = navController::popBackStack,
                    onPlay = player::play,
                    onOpenComments = { navController.navigate("comments/${Uri.encode(id)}") },
                    offline = !networkAvailable,
                )
            }
            composable("comments/{id}") { entry ->
                CommentsScreen(
                    episodeId = entry.arguments?.getString("id").orEmpty(),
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
            composable("player") {
                PlayerRoute(
                    state = playback,
                    controller = player,
                    onBack = navController::popBackStack,
                    onDriveMode = { navController.navigate("drive") },
                    onOpenDownloads = { navController.navigate("library/downloads") },
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerBar(
    state: PlaybackState,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onClick: () -> Unit,
) {
    val ratio = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    var dragTotal by remember(state.episode?.id) { mutableFloatStateOf(0f) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.progressHeight),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MorningBriefDimensions.miniPlayerHeight)
                    .pointerInput(state.episode?.id) {
                        detectVerticalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onDragCancel = { dragTotal = 0f },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                dragTotal += amount
                            },
                            onDragEnd = {
                                if (dragTotal < -40f) onClick()
                                dragTotal = 0f
                            },
                        )
                    }
                    .padding(horizontal = MorningBriefSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "打开播放器：" + state.episode?.title.orEmpty().ifBlank { "正在播放" }
                        }
                        .clickable(onClick = onClick),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(MorningBriefDimensions.avatar)
                            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("♪", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Spacer(Modifier.width(MorningBriefSpacing.md))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            state.episode?.title.orEmpty().ifBlank { "正在播放" },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (state.error != null) "播放失败，点按重试" else "正在播放 · ${formatTime(state.positionMs)} / ${formatTime(state.durationMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                MiniPlayerControl(
                    label = if (state.isPlaying) "暂停" else "播放",
                    glyph = if (state.isPlaying) "⏸" else "▶",
                    onPress = onToggle,
                )
                MiniPlayerControl(
                    label = "下一集",
                    glyph = "⏭",
                    onPress = onNext,
                )
            }
        }
    }
}

@Composable
private fun MiniPlayerControl(
    label: String,
    glyph: String,
    onPress: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(MorningBriefDimensions.miniControl)
            .focusable()
            .clearAndSetSemantics {
                contentDescription = label
                role = Role.Button
                onClick {
                    onPress()
                    true
                }
            }
            .clickable(onClick = onPress),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = MaterialTheme.typography.titleLarge)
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
        OutlinedButton(onClick = onPairing, modifier = Modifier.fillMaxWidth()) { Text("配对码登录") }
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
        TextButton(onClick = onBack) { Text("收起") }
        Text(state.episode?.title.orEmpty().ifBlank { "还没有播放内容" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("${formatTime(state.positionMs)} / ${formatTime(state.durationMs)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(
            progress = { if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = controller::toggle) { Text(if (state.isPlaying) "暂停" else "播放") }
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
        TextButton(onClick = onBack) { Text("返回") }
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
}
