package com.morningbrief.feature.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import coil.compose.AsyncImage
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.ContentSyncResult
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBChip
import com.morningbrief.core.designsystem.MBContentState
import com.morningbrief.core.designsystem.MBContinueCard
import com.morningbrief.core.designsystem.MBCoverArtwork
import com.morningbrief.core.designsystem.MBCoverPlaceholder
import com.morningbrief.core.designsystem.MBHeroCard
import com.morningbrief.core.designsystem.mbSharedBounds
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MBSectionHeader
import com.morningbrief.core.designsystem.MBStateView
import com.morningbrief.core.designsystem.MBStoryRow
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefFontWeights
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Episode

@Composable
fun HomeRoute(
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onSearch: () -> Unit,
    onOpenEpisode: (String) -> Unit,
    onPlayEpisode: (Episode) -> Unit,
    onProfile: () -> Unit,
    onMorningListen: (List<Episode>, Boolean) -> Unit = { _, _ -> },
    currentEpisode: Episode? = null,
    currentPositionMs: Long = 0L,
    currentDurationMs: Long = 0L,
    queueSize: Int = 0,
    offline: Boolean = false,
    wifiAvailable: Boolean = false,
    onFirstContent: (Boolean) -> Unit = {},
    onSavePreferredChannels: (Set<String>) -> Unit = {},
    onDismissPreferenceCard: () -> Unit = {},
    onOpenListeningPlan: () -> Unit = {},
) {
    val viewModel: HomeViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                HomeViewModel(repository, settingsRepository) as T
        },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val messenger = com.morningbrief.core.designsystem.LocalMBMessenger.current
    LaunchedEffect(viewModel) {
        viewModel.events.collect { message ->
            messenger?.show(message)
        }
    }
    HomeScreen(
        state = state,
        guestMode = guestMode,
        onAcceptPrivacy = onAcceptPrivacy,
        onSelectFilter = viewModel::selectFilter,
        onRefresh = viewModel::refresh,
        onSearch = onSearch,
        onOpenEpisode = onOpenEpisode,
        onPlayEpisode = onPlayEpisode,
        onProfile = onProfile,
        onMorningListen = onMorningListen,
        currentEpisode = currentEpisode,
        currentPositionMs = currentPositionMs,
        currentDurationMs = currentDurationMs,
        queueSize = queueSize,
        offline = offline,
        wifiAvailable = wifiAvailable,
        onFirstContent = onFirstContent,
        onSavePreferredChannels = viewModel::savePreferredChannels,
        onDismissPreferenceCard = viewModel::dismissPreferenceCard,
        onOpenListeningPlan = onOpenListeningPlan,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onSelectFilter: (HomeFilter) -> Unit,
    onRefresh: () -> Unit = {},
    onSearch: () -> Unit,
    onOpenEpisode: (String) -> Unit,
    onPlayEpisode: (Episode) -> Unit,
    onProfile: () -> Unit,
    onMorningListen: (List<Episode>, Boolean) -> Unit = { _, _ -> },
    currentEpisode: Episode? = null,
    currentPositionMs: Long = 0L,
    currentDurationMs: Long = 0L,
    queueSize: Int = 0,
    offline: Boolean = false,
    wifiAvailable: Boolean = false,
    onFirstContent: (Boolean) -> Unit = {},
    onSavePreferredChannels: (Set<String>) -> Unit = {},
    onDismissPreferenceCard: () -> Unit = {},
    onOpenListeningPlan: () -> Unit = {},
) {
    LaunchedEffect(state.loading) {
        if (!state.loading) onFirstContent(state.cacheHit)
    }
    if (state.loading) {
        HomeSkeleton()
        return
    }

    val colors = LocalMorningBriefColors.current
    val listState = rememberLazyListState()
    val morningAutoPlay = shouldAutoPlayMorningListen(wifiAvailable, state.wifiOnlyAutoplay)
    val channelById = state.channels.associateBy { it.id }
    val liveContinueEpisode = currentEpisode?.takeIf { it.id != state.hero?.id }
    val continueEpisode = liveContinueEpisode ?: state.continueEpisode
    val continuePosition = if (liveContinueEpisode != null) {
        currentPositionMs.coerceAtLeast(0L)
    } else {
        state.continueProgress?.positionMs ?: 0L
    }
    val continueDuration = if (liveContinueEpisode != null) {
        currentDurationMs.takeIf { it > 0L } ?: liveContinueEpisode.durationMs
    } else {
        continueEpisode?.durationMs ?: 0L
    }
    val excludedStoryIds = buildSet {
        state.hero?.id?.let(::add)
        state.briefs.forEach { add(it.id) }
        continueEpisode?.id?.let(::add)
    }
    val storyItems = state.sections
        .flatMap { it.episodes }
        .distinctBy { it.id }
        .filterNot { it.id in excludedStoryIds }
        .take(4)

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .testTag("home-feed"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        item(key = "home-nav") {
            MBCapsuleNav(
                title = "今日",
                leading = { MBBrandMark() },
                trailing = {
                    MBIconButton(
                        icon = MBIcon.Search,
                        contentDescription = "搜索节目、频道、文稿",
                        onClick = onSearch,
                    )
                    MBIconButton(
                        icon = MBIcon.Person,
                        contentDescription = "打开我的",
                        onClick = onProfile,
                    )
                },
            )
        }
        item(key = "home-date") {
            HomeDateLine(newCount = state.todayCount, todayLabel = state.todayLabel)
        }
        if (guestMode) {
            item(key = "home-guest") { GuestBanner(onAcceptPrivacy = onAcceptPrivacy) }
        }
        if (offline) {
            item(key = "home-offline") { MBOfflineBanner() }
        } else if (state.syncResult != ContentSyncResult.OK) {
            item(key = "home-sync-status") {
                when (state.syncResult) {
                    ContentSyncResult.OFFLINE -> MBOfflineBanner(
                        title = "无法连接服务器",
                        message = "当前展示本地缓存；播放与收藏仍可用，下拉刷新可重试。",
                    )
                    ContentSyncResult.ERROR -> MBOfflineBanner(
                        title = "服务器返回异常",
                        message = "当前展示本地缓存；下拉刷新可重试。",
                    )
                    ContentSyncResult.PARTIAL -> MBOfflineBanner(
                        title = "部分内容未更新",
                        message = "服务器可达，但部分频道或节目未刷新；现有内容仍可播放。",
                    )
                    ContentSyncResult.OK -> Unit
                }
            }
        }
        if (state.preferredEmpty) {
            item(key = "home-filters") { ChannelFilters(state = state, onSelectFilter = onSelectFilter) }
            item(key = "home-preferred-empty") {
                MBStateView(
                    state = MBContentState.Empty,
                    title = "还没有偏爱频道",
                    body = "在「我的」里选择常听的频道，首页就会只看这些内容。",
                    actionLabel = "先看全部",
                    onAction = { onSelectFilter(HomeFilter.All) },
                )
            }
        } else if (!state.hasContent) {
            item(key = "home-filters") { ChannelFilters(state = state, onSelectFilter = onSelectFilter) }
            val activeChannel = (state.filter as? HomeFilter.Channel)
                ?.id
                ?.let { id -> state.channels.firstOrNull { it.id == id } }
            item(key = "home-content-state") {
                // T07168：无内容时按同步结果展示统一错误/离线态，不再一律当空内容。
                val emptyState = when {
                    offline || state.syncResult == ContentSyncResult.OFFLINE -> MBContentState.Offline
                    state.syncResult == ContentSyncResult.ERROR -> MBContentState.Error
                    else -> MBContentState.Empty
                }
                MBStateView(
                    state = emptyState,
                    title = when (emptyState) {
                        MBContentState.Offline -> "当前处于离线状态"
                        MBContentState.Error -> "今日内容加载失败"
                        else -> activeChannel?.let { "「${it.name}」今天还没有更新" }
                            ?: "今天还没有更新的节目"
                    },
                    body = when (emptyState) {
                        MBContentState.Offline -> "网络恢复后可下拉刷新；已下载节目仍可离线收听。"
                        MBContentState.Error -> "服务器暂时不可用，请重试；已缓存内容仍可浏览。"
                        else -> if (activeChannel != null) {
                            "这个频道今天还没有更新，试试其他频道或去频道更新看看。"
                        } else {
                            "去频道更新看看历史节目，或稍后下拉刷新。"
                        }
                    },
                    actionLabel = when (emptyState) {
                        MBContentState.Empty -> "查看全部频道"
                        else -> "重试"
                    },
                    onAction = when (emptyState) {
                        MBContentState.Empty -> ({ onSelectFilter(HomeFilter.All) })
                        else -> onRefresh
                    },
                    compact = true,
                )
            }
        } else {
            state.hero?.let { hero ->
                item(key = "home-hero-${hero.id}") {
                    HeroCard(
                        episode = hero,
                        channelName = channelById[hero.channelId]?.name ?: "MorningBrief",
                        channelIconUrl = channelById[hero.channelId]?.let { it.iconUrl ?: it.coverUrl },
                        onPlay = { onPlayEpisode(hero) },
                        onOpen = { onOpenEpisode(hero.id) },
                    )
                }
            }
            item(key = "home-filters") { ChannelFilters(state = state, onSelectFilter = onSelectFilter) }
            if (state.preferenceCardVisible) {
                item(key = "home-preference") {
                    PreferenceCard(
                        channels = state.channels,
                        onSave = onSavePreferredChannels,
                        onSkip = onDismissPreferenceCard,
                    )
                }
            }
            state.homeModuleOrder.forEach { moduleId ->
                when (moduleId) {
                    HomeModuleIds.Continue -> if (HomeModuleIds.Continue !in state.homeHiddenModules && (continueEpisode != null || queueSize > 0)) {
                item(key = "home-continue-header") {
                    MBSectionHeader(
                        title = if (continueEpisode != null) "继续收听" else "收听计划",
                        subtitle = if (continueEpisode != null) "上次听到这里" else "接下来要听的节目",
                        modifier = Modifier.padding(top = MorningBriefSpacing.xs),
                    )
                }
                continueEpisode?.let { episode ->
                    item(key = "home-continue-card-${episode.id}") {
                        MBContinueCard(
                            title = episode.title,
                            subtitle = channelLabel(episode, channelById),
                            progress = progressRatio(episode, continuePosition, continueDuration),
                            remaining = remainingText(continuePosition, continueDuration),
                            modifier = Modifier
                                .padding(horizontal = MorningBriefDimensions.pagePadding)
                                .testTag("home-continue"),
                            onClick = { onOpenEpisode(episode.id) },
                            onContinue = { onPlayEpisode(episode) },
                            leading = {
                                EpisodeArtwork(
                                    episode = episode,
                                    channelName = channelById[episode.channelId]?.name.orEmpty(),
                                    channelIconUrl = channelById[episode.channelId]?.let { it.iconUrl ?: it.coverUrl },
                                    modifier = Modifier.size(MorningBriefDimensions.continueArtwork),
                                    corner = MorningBriefDimensions.cornerSmall,
                                    textSize = 16,
                                )
                            },
                        )
                    }
                }
                item(key = "home-listening-plan") {
                    TextButton(
                        onClick = onOpenListeningPlan,
                        modifier = Modifier
                            .heightIn(min = MorningBriefDimensions.capsuleTouch)
                            .padding(horizontal = MorningBriefDimensions.pagePadding)
                            .testTag("home-listening-plan"),
                    ) {
                        Text(
                            if (queueSize > 0) "查看收听计划 · $queueSize 条" else "查看收听计划",
                            color = colors.brand,
                        )
                    }
                }
            }
                    HomeModuleIds.Briefs -> if (state.briefs.isNotEmpty() && HomeModuleIds.Briefs !in state.homeHiddenModules) {
                item(key = "home-briefs-header") {
                    MBSectionHeader(
                        title = "今日速览",
                        subtitle = "今日内容 · 频道不重复",
                        modifier = Modifier.padding(top = MorningBriefSpacing.xs),
                    )
                }
                item(key = "home-briefs") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MorningBriefDimensions.pagePadding)
                            .testTag("home-briefs"),
                        shape = RoundedCornerShape(MorningBriefDimensions.corner),
                        colors = CardDefaults.cardColors(containerColor = colors.card),
                        elevation = CardDefaults.cardElevation(defaultElevation = MorningBriefDimensions.zero),
                    ) {
                        Column {
                            state.briefs.forEachIndexed { index, episode ->
                                BriefRow(
                                    number = index + 1,
                                    title = episode.title,
                                    meta = listOf(
                                        channelById[episode.channelId]?.name ?: "MorningBrief",
                                        formatDuration(episode.durationMs),
                                    ).joinToString(" · "),
                                    onClick = { onOpenEpisode(episode.id) },
                                    modifier = Modifier.testTag("home-brief-row-${episode.id}"),
                                )
                                if (index < state.briefs.lastIndex) {
                                    HorizontalDivider(
                                        color = colors.divider,
                                        thickness = MorningBriefDimensions.divider,
                                        modifier = Modifier.padding(start = MorningBriefDimensions.listTextIndent),
                                    )
                                }
                            }
                        }
                    }
                }
            }
                    HomeModuleIds.MorningListen -> if (state.todayHasContent && HomeModuleIds.MorningListen !in state.homeHiddenModules) {
                item(key = "home-morning-listen") {
                    MorningListenCard(
                        count = state.morningCandidates.size,
                        autoPlay = morningAutoPlay,
                        offline = offline,
                        onClick = { onMorningListen(state.morningCandidates, morningAutoPlay) },
                    )
                }
            }
                    HomeModuleIds.Featured -> if (storyItems.isNotEmpty() && HomeModuleIds.Featured !in state.homeHiddenModules) {
                item(key = "home-featured-header") {
                    MBSectionHeader(
                        title = "为你精选",
                        subtitle = "按更新时间和频道多样性排序",
                        action = "全部精选",
                        onAction = { onSelectFilter(HomeFilter.All) },
                    )
                }
                items(items = storyItems, key = { "home-story-${it.id}" }) { episode ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MorningBriefDimensions.pagePadding),
                        shape = RoundedCornerShape(MorningBriefDimensions.corner),
                        colors = CardDefaults.cardColors(containerColor = colors.card),
                        elevation = CardDefaults.cardElevation(defaultElevation = MorningBriefDimensions.zero),
                    ) {
                        MBStoryRow(
                            title = episode.title,
                            meta = storyMeta(episode, channelById[episode.channelId]?.name.orEmpty()),
                            modifier = Modifier.testTag("home-story-${episode.id}"),
                            onClick = { onOpenEpisode(episode.id) },
                            leading = {
                                EpisodeArtwork(
                                    episode = episode,
                                    channelName = channelById[episode.channelId]?.name.orEmpty(),
                                    channelIconUrl = channelById[episode.channelId]?.let { it.iconUrl ?: it.coverUrl },
                                    modifier = Modifier.size(MorningBriefDimensions.continueArtwork),
                                    corner = MorningBriefDimensions.cornerSmall,
                                    textSize = 16,
                                )
                            },
                            trailing = {
                                MBIconVector(
                                    icon = MBIcon.Chevron,
                                    color = colors.dividerStrong,
                                    size = MorningBriefDimensions.iconMd,
                                )
                            },
                        )
                    }
                }
            }
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreferenceCard(
    channels: List<com.morningbrief.core.model.Channel>,
    onSave: (Set<String>) -> Unit,
    onSkip: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    var selected by remember { mutableStateOf(emptySet<String>()) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .testTag("preference-card"),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        elevation = CardDefaults.cardElevation(defaultElevation = MorningBriefDimensions.zero),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Text(
                text = "你常听哪些频道？",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = MorningBriefFontWeights.semiBold,
                color = colors.textPrimary,
            )
            Text(
                text = "选 1-3 个，首页会优先展示；也可以先随便看看，随时能在「我的」里改。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
                channels.take(8).forEach { channel ->
                    MBChip(
                        label = channel.name,
                        selected = channel.id in selected,
                        onClick = {
                            selected = when {
                                channel.id in selected -> selected - channel.id
                                selected.size >= 3 -> selected
                                else -> selected + channel.id
                            }
                        },
                        modifier = Modifier.testTag("preference-chip-${channel.id}"),
                    )
                }
            }
            Button(
                onClick = { onSave(selected) },
                enabled = selected.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.capsuleTouch)
                    .testTag("preference-save"),
                colors = ButtonDefaults.buttonColors(containerColor = colors.brand),
            ) {
                Text(if (selected.isEmpty()) "先选一个频道" else "保存，让首页更懂我")
            }
            TextButton(
                onClick = onSkip,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .heightIn(min = MorningBriefDimensions.capsuleTouch)
                    .testTag("preference-skip"),
                contentPadding = PaddingValues(horizontal = MorningBriefSpacing.md),
            ) {
                Text(
                    text = "先随便看看",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun MorningListenCard(
    count: Int,
    autoPlay: Boolean,
    offline: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val enabled = count > 0 && !offline
    val subtitle = when {
        offline -> "离线状态不可生成队列"
        count == 0 -> "今日暂无可加入的在线节目"
        !autoPlay -> "非 Wi-Fi 网络 · 仅加入队列，不自动播放"
        else -> "今日未听 $count 条 · 最多加入 5 条"
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .alpha(if (enabled) 1f else 0.55f),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        elevation = CardDefaults.cardElevation(defaultElevation = MorningBriefDimensions.zero),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("home-morning-listen")
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.compact),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.compact),
        ) {
            Box(
                modifier = Modifier
                    .size(MorningBriefDimensions.avatar)
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerLarge))
                    .background(colors.brandSoft),
                contentAlignment = Alignment.Center,
            ) {
                MBIconVector(icon = MBIcon.Sun, color = colors.brand, size = MorningBriefDimensions.iconLg20)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
            ) {
                Text(
                    text = "一键晨听",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = MorningBriefFontWeights.semiBold,
                    color = colors.textPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                    .background(if (enabled) colors.brandSoft else colors.divider)
                    .padding(horizontal = MorningBriefSpacing.compact, vertical = MorningBriefDimensions.space6),
            ) {
                Text(
                    text = if (enabled) "生成队列" else "暂无节目",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = MorningBriefFontWeights.semiBold,
                    color = if (enabled) colors.brand else colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun BriefRow(
    number: Int,
    title: String,
    meta: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.compact),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.compact),
    ) {
        Box(
            modifier = Modifier
                .size(MorningBriefDimensions.storyAvatar)
                .clip(RoundedCornerShape(MorningBriefDimensions.cornerXs))
                .background(colors.brandSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString().padStart(2, '0'),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = MorningBriefFontWeights.semiBold,
                color = colors.brand,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = MorningBriefFontWeights.medium,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        MBIconVector(icon = MBIcon.Chevron, color = colors.dividerStrong, size = MorningBriefDimensions.iconSm)
    }
}

@Composable
private fun MBBrandMark() {
    val colors = LocalMorningBriefColors.current
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = MorningBriefDimensions.iconButtonMin, minHeight = MorningBriefDimensions.iconButtonMin)
            .clip(RoundedCornerShape(MorningBriefDimensions.cornerSmall))
            .background(colors.brand)
            .padding(horizontal = MorningBriefSpacing.xs, vertical = MorningBriefSpacing.xxs)
            .testTag("brand-mark")
            .clearAndSetSemantics { contentDescription = "MorningBrief" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "MB",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = MorningBriefFontWeights.bold,
            color = colors.onBrand,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun HomeDateLine(newCount: Int, todayLabel: String) {
    val colors = LocalMorningBriefColors.current
    val suffix = if (newCount > 0) "今天 $newCount 条" else "静候更新"
    Text(
        text = "$todayLabel · $suffix",
        style = MaterialTheme.typography.labelLarge,
        color = colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = MorningBriefDimensions.pagePadding,
                end = MorningBriefDimensions.pagePadding,
                top = MorningBriefSpacing.compact,
                bottom = MorningBriefSpacing.xs,
            )
            .testTag("home-date"),
    )
}

@Composable
private fun ChannelFilters(state: HomeUiState, onSelectFilter: (HomeFilter) -> Unit) {
    LazyRow(
        modifier = Modifier.testTag("home-channels"),
        contentPadding = PaddingValues(horizontal = MorningBriefDimensions.pagePadding),
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
    ) {
        item {
            MBChip(
                label = "全部",
                selected = state.filter == HomeFilter.All,
                onClick = { onSelectFilter(HomeFilter.All) },
            )
        }
        item {
            MBChip(
                label = "我的偏爱",
                selected = state.filter == HomeFilter.Preferred,
                onClick = { onSelectFilter(HomeFilter.Preferred) },
            )
        }
        items(items = state.channels, key = { it.id }) { channel ->
            MBChip(
                label = channel.name,
                selected = state.filter == HomeFilter.Channel(channel.id),
                onClick = { onSelectFilter(HomeFilter.Channel(channel.id)) },
                leading = { ChannelAvatar(channel) },
            )
        }
    }
}

/** 频道头像：优先后端 icon_url，再回退 cover_url，缺省/失败回退频道首字圆形占位（同小程序 channels 页）。 */
@Composable
private fun ChannelAvatar(channel: com.morningbrief.core.model.Channel) {
    val colors = LocalMorningBriefColors.current
    val size = MorningBriefDimensions.iconLg22
    val imageUrl = channel.iconUrl?.takeIf { it.isNotBlank() } ?: channel.coverUrl
    var failed by remember(imageUrl) { mutableStateOf(false) }
    val shape = RoundedCornerShape(percent = 50)
    if (!imageUrl.isNullOrBlank() && !failed) {
        AsyncImage(
            model = imageUrl,
            contentDescription = "${channel.name}图标",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(shape),
            onError = { failed = true },
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(colors.brandSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = channel.name.take(1).ifBlank { "频" },
                style = MaterialTheme.typography.labelSmall,
                color = colors.brand,
            )
        }
    }
}

@Composable
private fun HeroCard(
    episode: Episode,
    channelName: String,
    channelIconUrl: String?,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    MBHeroCard(
        modifier = Modifier
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .testTag("hero-card")
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MorningBriefDimensions.heroMinHeight),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.compact),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                        .background(colors.heroInk.copy(alpha = 0.16f))
                        .padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefSpacing.xs),
                ) {
                    Text(
                        text = "今日焦点 · $channelName",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.heroInk,
                    )
                }
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = MorningBriefFontWeights.semiBold,
                    color = colors.heroInk,
                    modifier = Modifier
                        .mbSharedBounds("hero-${episode.id}-title")
                        .testTag("hero-title"),
                )
                Text(
                    text = "${formatDate(episode.date)} · ${formatDuration(episode.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.heroInk.copy(alpha = 0.78f),
                )
                Text(
                    text = "为你挑选 · 来自「$channelName」",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.heroInk.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("hero-reason"),
                )
                Spacer(Modifier.height(MorningBriefSpacing.xxs))
                Row(
                    modifier = Modifier
                        .heightIn(min = MorningBriefDimensions.capsuleTouch)
                        .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                        .background(colors.heroInk)
                        .clickable(onClick = onPlay)
                        .padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.xs)
                        .testTag("hero-cta"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
                ) {
                    MBIconVector(icon = MBIcon.Play, color = colors.heroStart, size = MorningBriefDimensions.iconMd)
                    Text(
                        text = "开始听这期",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.heroStart,
                    )
                }
            }
            EpisodeArtwork(
                episode = episode,
                channelName = channelName,
                channelIconUrl = channelIconUrl,
                modifier = Modifier
                    .size(MorningBriefDimensions.storyCover)
                    .mbSharedBounds(
                        key = "hero-${episode.id}-cover",
                        renderInOverlay = false,
                    ),
                corner = MorningBriefDimensions.corner,
                textSize = 24,
            )
        }
    }
}

@Composable
private fun EpisodeArtwork(
    episode: Episode,
    channelName: String,
    channelIconUrl: String? = null,
    modifier: Modifier = Modifier,
    corner: Dp = MorningBriefDimensions.corner,
    textSize: Int = 20,
) {
    MBCoverArtwork(
        coverUrl = episode.coverUrl,
        iconUrl = channelIconUrl,
        label = channelName.ifBlank { episode.title },
        seed = channelName.ifBlank { episode.channelId },
        modifier = modifier,
        corner = corner,
        textSize = textSize,
    )
}

@Composable
private fun GuestBanner(onAcceptPrivacy: () -> Unit) {
    val colors = LocalMorningBriefColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        colors = CardDefaults.cardColors(containerColor = colors.brandSoft),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text(
                text = "游客模式 · 仅本地内容",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            Text(
                text = "尚未同意隐私政策，不会发起网络请求；本地缓存与已下载内容仍可播放。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Text(
                text = "同意隐私政策并启用网络",
                modifier = Modifier
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                    .clickable(onClick = onAcceptPrivacy)
                    .padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefSpacing.xs),
                style = MaterialTheme.typography.labelLarge,
                color = colors.brand,
            )
        }
    }
}

@Composable
private fun HomeSkeleton() {
    val colors = LocalMorningBriefColors.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .padding(MorningBriefDimensions.pagePadding),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(MorningBriefDimensions.icon))
                Spacer(Modifier.width(MorningBriefSpacing.sm))
                Text("正在整理今天的节目", color = colors.textSecondary)
            }
        }
        items(3) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.detailCover)
                    .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                    .background(colors.card),
            )
        }
    }
}

private fun channelLabel(episode: Episode, channels: Map<String, com.morningbrief.core.model.Channel>): String =
    channels[episode.channelId]?.name ?: "MorningBrief"

private fun storyMeta(episode: Episode, channelName: String): String =
    listOf(
        channelName.ifBlank { "MorningBrief" },
        formatDuration(episode.durationMs),
        formatDate(episode.date),
    ).joinToString(" · ")

private fun progressRatio(episode: Episode, positionMs: Long, durationMs: Long): Float {
    val total = durationMs.takeIf { it > 0L } ?: episode.durationMs
    return if (total > 0L) (positionMs.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
}

private fun remainingText(positionMs: Long, durationMs: Long): String? {
    if (positionMs <= 0L || durationMs <= 0L) return null
    val remaining = (durationMs - positionMs).coerceAtLeast(0L)
    return formatDuration(remaining)
}

private fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return if (minutes >= 60) {
        "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:00"
    } else {
        "${minutes}:${(seconds % 60).toString().padStart(2, '0')}"
    }
}

private fun formatDate(date: String): String = date.takeLast(5).replace('-', '/')


