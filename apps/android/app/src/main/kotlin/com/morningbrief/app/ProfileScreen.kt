package com.morningbrief.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBBrandMark
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBContentState
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MBStateView
import com.morningbrief.core.designsystem.MBVector
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing

@Composable
fun ProfileScreen(
    container: AppDataContainer,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onSettings: () -> Unit,
    onLibrary: (String) -> Unit,
    onCourse: () -> Unit,
    onChannels: () -> Unit,
    onPreferences: () -> Unit,
    offline: Boolean = false,
) {
    var selectedTab by rememberSaveable { mutableStateOf(ProfileTab.Listen) }
    var remoteStats by remember { mutableStateOf<com.morningbrief.core.network.UserStatsDto?>(null) }
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val channels by container.contentRepository.channels().collectAsStateWithLifecycle(initialValue = emptyList())
    val episodes by container.contentRepository.episodes().collectAsStateWithLifecycle(initialValue = emptyList())
    val progress by container.contentRepository.progress().collectAsStateWithLifecycle(initialValue = emptyList())
    val favorites by container.contentRepository.favoriteIds().collectAsStateWithLifecycle(initialValue = emptySet())
    val summary = buildProfileLocalSummary(
        settings = settings,
        channels = channels,
        episodes = episodes,
        progress = progress,
        favorites = favorites,
    )
    // T06372：在线时以后端统计为准；离线/未登录时保留本机统计兜底，不显示假 0。
    LaunchedEffect(guestMode, offline) {
        remoteStats = if (guestMode || offline) null else container.fetchUserStats()
    }
    val statsSynced = remoteStats != null
    val syncFailed = (settings?.serverLastSyncAt ?: 0L) > 0L && settings?.serverLastSyncSuccess == false
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalMorningBriefColors.current.page)
            .testTag("profile-screen"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        item {
            MBCapsuleNav(
                leading = { MBBrandMark() },
                // T08888：设置齿轮保持无边框，不再套白色胶囊底板。
                trailingCapsule = false,
                trailing = {
                    MBIconButton(
                        icon = MBIcon.Settings,
                        contentDescription = "设置",
                        onClick = onSettings,
                    )
                },
            )
        }
        item {
            ProfileHero(
                guestMode = guestMode,
                syncLabel = if (statsSynced) "匿名账号已同步" else summary.syncLabel,
                statsLabel = if (statsSynced) "服务端统计" else "本机统计",
                listenMinutes = remoteStats?.let { it.totalListenSeconds.toLong() / 60L } ?: summary.listenMinutes,
                listenEpisodeCount = remoteStats?.totalListenEpisodes,
                subscribedChannelCount = summary.subscribedChannelCount,
                favoriteCount = remoteStats?.favoriteCount ?: summary.favoriteCount,
                morningEnabled = summary.morningEnabled,
            )
        }
        item {
            ProfileTabs(selected = selectedTab, onSelect = { selectedTab = it })
        }
        if (guestMode) {
            item {
                Row(modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg)) {
                    OutlinedButton(onClick = onAcceptPrivacy) { Text("同意隐私政策并启用网络") }
                }
            }
        }
        if (offline) {
            item { MBOfflineBanner() }
        }
        if (syncFailed) {
            item {
                MBOfflineBanner(
                    title = "同步失败",
                    message = settings?.serverLastSyncMessage
                        ?.takeIf { it.isNotBlank() }
                        ?: "最近一次同步未完成；收藏和收听进度仍保存在本机。",
                )
            }
        }
        if (!guestMode) {
            item {
                MBStateView(
                    state = MBContentState.LocalOnly,
                    title = if (statsSynced) "匿名账号已同步" else "仅本机",
                    body = if (statsSynced) {
                        "收藏与收听进度已同步到本机匿名账号；本期没有账号体系，也未开放跨设备登录。"
                    } else {
                        "当前未连上服务端，收藏、收听进度和下载暂以本机数据为准；恢复网络后会自动补传。"
                    },
                    compact = true,
                    modifier = Modifier.testTag("profile-local-only"),
                )
            }
        }
        item {
            ProfileQuickEntries(
                onRecent = { onLibrary("recent") },
                onFavorites = { onLibrary("favorites") },
                onChannels = onChannels,
                onDownloads = { onLibrary("downloads") },
                onPreferences = onPreferences,
            )
        }
        item {
            ProfileTabPanel(
                tab = selectedTab,
                hasAudiobook = summary.hasAudiobook,
                todayNewCount = summary.todayNewCount,
                onLibrary = onLibrary,
                onCourse = onCourse,
            )
        }
    }
}

private data class ProfileQuickEntry(
    val key: String,
    val label: String,
    val icon: MBVector,
    val onClick: () -> Unit,
)

@Composable
private fun ProfileQuickEntries(
    onRecent: () -> Unit,
    onFavorites: () -> Unit,
    onChannels: () -> Unit,
    onDownloads: () -> Unit,
    onPreferences: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val entries = listOf(
        ProfileQuickEntry("recent", "收听", MBIcon.Clock, onRecent),
        ProfileQuickEntry("favorites", "收藏", MBIcon.Heart, onFavorites),
        ProfileQuickEntry("channels", "频道", MBIcon.Refresh, onChannels),
        ProfileQuickEntry("downloads", "下载", MBIcon.Download, onDownloads),
        ProfileQuickEntry("preferences", "偏爱", MBIcon.Star, onPreferences),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.card)
            .testTag("profile-quick"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entries.forEachIndexed { index, entry ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(58.dp)
                    .testTag("profile-quick-${entry.key}")
                    .clickable(onClick = entry.onClick),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                MBIconVector(
                    icon = entry.icon,
                    color = colors.textSecondary,
                    size = 19.dp,
                )
                Text(
                    text = entry.label,
                    color = colors.textPrimary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
            if (index < entries.lastIndex) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(58.dp)
                        .background(colors.divider),
                )
            }
        }
    }
}

internal enum class ProfileTab(val key: String, val label: String, val icon: MBVector) {
    News("news", "资讯", MBIcon.Grid),
    Listen("listen", "听书", MBIcon.Book),
    Course("course", "课程", MBIcon.Book),
    Stats("stats", "统计", MBIcon.Chart),
}

@Composable
private fun ProfileTabs(
    selected: ProfileTab,
    onSelect: (ProfileTab) -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.card)
            .padding(horizontal = 8.dp, vertical = 7.dp)
            .testTag("profile-tabs"),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ProfileTab.entries.forEach { tab ->
            val isSelected = tab == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MorningBriefDimensions.capsuleTouch)
                    .testTag("profile-tab-${tab.key}")
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(tab) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) colors.brandSoft else Color.Transparent),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MBIconVector(
                        icon = tab.icon,
                        color = if (isSelected) colors.brand else colors.textSecondary,
                        size = 16.dp,
                    )
                    Text(
                        text = tab.label,
                        color = if (isSelected) colors.brand else colors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(start = 5.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileTabPanel(
    tab: ProfileTab,
    hasAudiobook: Boolean,
    todayNewCount: Int,
    onLibrary: (String) -> Unit,
    onCourse: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(top = 4.dp, bottom = 4.dp)
            .testTag("profile-panel-${tab.key}"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (tab) {
            ProfileTab.Listen -> {
                ProfilePanelNote(
                    text = "前往收听记录，找找听过的节目",
                    onClick = { onLibrary("recent") },
                    showChevron = true,
                    modifier = Modifier.testTag("profile-action-recent"),
                )
                ProfilePanelNote(
                    text = if (hasAudiobook) {
                        "已订阅听书频道，去首页发现新书吧"
                    } else {
                        "尚未订阅听书类频道，去首页发现喜欢的书吧"
                    },
                    muted = true,
                    modifier = Modifier.testTag("profile-note-unsubscribed"),
                )
            }
            ProfileTab.News -> {
                ProfilePanelNote(
                    text = if (todayNewCount > 0) {
                        "今日 $todayNewCount 条新声音已就绪"
                    } else {
                        "今日暂无新声音，去「更新」页看看"
                    },
                    onClick = { onLibrary("recent") },
                )
                ProfilePanelNote(text = "按频道浏览更新，去「更新」页查看全部内容", muted = true)
            }
            ProfileTab.Course -> {
                ProfilePanelNote(text = "3 个晨间课程系列 · 继续学习", onClick = onCourse)
                ProfilePanelNote(text = "课程内容按周更新，完成进度会同步到本机", muted = true)
            }
            ProfileTab.Stats -> WeeklyChartPanel()
        }
    }
}

@Composable
private fun ProfilePanelNote(
    text: String,
    muted: Boolean = false,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMorningBriefColors.current
    val body: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MorningBriefDimensions.capsuleTouch)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                color = if (muted) colors.textSecondary else colors.brand,
                fontSize = if (muted) 12.sp else 13.sp,
                textAlign = TextAlign.Center,
            )
            if (showChevron) {
                MBIconVector(
                    icon = MBIcon.Chevron,
                    color = if (muted) colors.textSecondary else colors.brand,
                    size = 14.dp,
                    modifier = Modifier.padding(start = 5.dp),
                )
            }
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            color = if (muted) colors.card.copy(alpha = 0.72f) else colors.card,
            border = BorderStroke(1.dp, colors.divider),
            modifier = modifier.fillMaxWidth(),
        ) { body() }
    } else {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (muted) colors.card.copy(alpha = 0.72f) else colors.card,
            border = BorderStroke(1.dp, colors.divider),
            modifier = modifier.fillMaxWidth(),
        ) { body() }
    }
}

@Composable
private fun WeeklyChartPanel() {
    val colors = LocalMorningBriefColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.card,
        border = BorderStroke(1.dp, colors.divider),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile-chart-card"),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text("示例周报 · 3 小时 42 分", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("较上周 +18 分钟", color = colors.textSecondary, fontSize = 10.sp)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                val bars = listOf(0.22f, 0.38f, 0.31f, 0.54f, 0.43f, 0.62f, 0.76f)
                val labels = listOf("一", "二", "三", "四", "五", "六", "日")
                bars.forEachIndexed { index, fraction ->
                    val isToday = index == bars.lastIndex
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("profile-chart-bar-${index + 1}"),
                        verticalArrangement = Arrangement.Bottom,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .height((72f * fraction).dp)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                .then(
                                    if (isToday) {
                                        Modifier.background(Brush.verticalGradient(listOf(colors.brand, colors.brandDeep)))
                                    } else {
                                        Modifier.background(colors.brandSoft)
                                    },
                                ),
                        )
                        Text(
                            text = labels[index],
                            color = colors.textSecondary,
                            fontSize = 8.sp,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                    }
                }
            }
        }
    }
    ProfilePanelNote(text = "示例周报，仅用于展示本地趋势占位", muted = true)
}

/**
 * 夜空 Hero：星点、同心圆、居中头像、四项本机统计与城市天际线。
 * 统计来自本机进度/订阅/收藏/设置，不再显示 demo 硬编码值。
 */
@Composable
private fun ProfileHero(
    guestMode: Boolean,
    syncLabel: String,
    statsLabel: String,
    listenMinutes: Long,
    listenEpisodeCount: Int?,
    subscribedChannelCount: Int,
    favoriteCount: Int,
    morningEnabled: Boolean,
) {
    val colors = LocalMorningBriefColors.current
    val skylineHeights = intArrayOf(
        14, 27, 18, 34, 14, 22, 39, 14, 27, 18, 34,
        22, 14, 39, 18, 27, 14, 34, 22, 14, 27,
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 252.dp)
            .testTag("profile-hero")
            .clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
            .background(Brush.verticalGradient(listOf(colors.heroStart, colors.heroEnd))),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val stars = listOf(
                0.12f to 0.22f,
                0.27f to 0.40f,
                0.38f to 0.14f,
                0.52f to 0.31f,
                0.64f to 0.18f,
                0.76f to 0.43f,
                0.86f to 0.26f,
                0.93f to 0.08f,
                0.08f to 0.58f,
                0.70f to 0.57f,
            )
            stars.forEachIndexed { index, (x, y) ->
                drawCircle(
                    color = colors.heroInk.copy(alpha = if (index % 3 == 0) 0.72f else 0.46f),
                    radius = if (index % 3 == 0) 1.6.dp.toPx() else 1.1.dp.toPx(),
                    center = Offset(size.width * x, size.height * y),
                )
            }
            drawCircle(
                color = colors.heroInk.copy(alpha = 0.10f),
                radius = 150.dp.toPx(),
                center = Offset(54.dp.toPx(), 58.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = colors.heroInk.copy(alpha = 0.06f),
                radius = 215.dp.toPx(),
                center = Offset(size.width - 200.dp.toPx() + 215.dp.toPx(), 51.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(
                color = colors.heroInk.copy(alpha = 0.08f),
                radius = 105.dp.toPx(),
                center = Offset(size.width - 76.dp.toPx() + 105.dp.toPx(), 159.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(top = 12.dp, bottom = 42.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(82.dp)
                    .height(82.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(Color.White.copy(alpha = 0.98f), Color.White.copy(alpha = 0.48f)),
                        ),
                    )
                    .testTag("profile-avatar"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(76.dp)
                        .height(76.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(colors.brand, colors.brandDeep, colors.heroStart),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "M",
                        color = colors.heroInk,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Text(
                text = if (guestMode) "游客听众" else "早安听众",
                color = colors.heroInk,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .padding(top = 9.dp)
                    .testTag("profile-name"),
            )
            Text(
                text = "本地优先 · $syncLabel · $statsLabel",
                color = colors.heroInk.copy(alpha = 0.58f),
                fontSize = 9.sp,
                letterSpacing = 0.3.sp,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .testTag("profile-sample-badge"),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth(0.86f)
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.heroStart.copy(alpha = 0.34f))
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileStat("$listenMinutes", "收听分钟", "profile-stat-minutes", Modifier.weight(1f))
                HeroStatDivider()
                if (listenEpisodeCount != null) {
                    ProfileStat("$listenEpisodeCount", "收听期数", "profile-stat-episodes", Modifier.weight(1f))
                } else {
                    ProfileStat("$subscribedChannelCount", "订阅频道", "profile-stat-channels", Modifier.weight(1f))
                }
                HeroStatDivider()
                ProfileStat("$favoriteCount", "收藏", "profile-stat-favorites", Modifier.weight(1f))
                HeroStatDivider()
                ProfileStat(if (morningEnabled) "开" else "关", "晨间模式", "profile-stat-streak", Modifier.weight(1f))
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(42.dp)
                .padding(horizontal = 10.dp)
                .testTag("profile-skyline"),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            skylineHeights.forEach { heightDp ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(heightDp.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    colors.heroInk.copy(alpha = 0.28f),
                                    colors.heroInk.copy(alpha = 0.03f),
                                ),
                            ),
                        ),
                )
            }
        }
    }
}

@Composable
private fun ProfileStat(
    value: String,
    label: String,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = modifier
            .testTag(tag)
            // T06384：三个统计值为「0」时读屏会重复同一文本；合并为一个带标签的语义节点。
            .clearAndSetSemantics {
                contentDescription = "$label：$value"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            color = colors.heroInk,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = label,
            color = colors.heroInk.copy(alpha = 0.58f),
            fontSize = 11.sp,
            letterSpacing = 0.2.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun HeroStatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(28.dp)
            .background(LocalMorningBriefColors.current.heroInk.copy(alpha = 0.13f)),
    )
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> "%.1fGB".format(bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> "%.0fMB".format(bytes / (1024.0 * 1024.0))
    else -> "${bytes / 1024L}KB"
}
