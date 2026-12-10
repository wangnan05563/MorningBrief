package com.morningbrief.feature.detail

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import coil.compose.AsyncImage
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.DownloadManager
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBChip
import com.morningbrief.core.designsystem.MBContentState
import com.morningbrief.core.designsystem.MBCoverPlaceholder
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MBStateView
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefFontWeights
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.designsystem.mbSharedBounds
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.EpisodeSource
import com.morningbrief.core.player.PlaybackState
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

@Composable
fun DetailRoute(
    repository: ContentRepository,
    episodeId: String,
    downloadManager: DownloadManager,
    onBack: () -> Unit,
    onPlay: (Episode) -> Unit,
    onOpenComments: () -> Unit,
    onOpenEpisode: (String) -> Unit = {},
    playback: PlaybackState? = null,
    onTogglePlay: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onCycleSpeed: () -> Unit = {},
    onAddToQueue: (Episode) -> Unit = {},
    offline: Boolean = false,
) {
    val viewModel: DetailViewModel = viewModel(
        key = "detail-$episodeId",
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DetailViewModel(repository, episodeId) as T
        },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    DetailScreen(
        state = state,
        episodeId = episodeId,
        onBack = onBack,
        onPlay = { episode -> onPlay(episode) },
        onOpenComments = onOpenComments,
        offline = offline,
        playback = playback,
        onTogglePlay = onTogglePlay,
        onSeekTo = onSeekTo,
        onCycleSpeed = onCycleSpeed,
        onOpenEpisode = onOpenEpisode,
        onToggleScript = viewModel::toggleScript,
        onToggleFavorite = viewModel::toggleFavorite,
        onRetry = viewModel::reload,
        onDownload = { downloadManager.enqueue(episodeId) },
        onAddToQueue = onAddToQueue,
    )
}

@Composable
fun DetailScreen(
    state: DetailUiState,
    episodeId: String = "",
    initialFocusMode: Boolean = false,
    onBack: () -> Unit,
    onPlay: (Episode) -> Unit,
    onOpenComments: () -> Unit,
    onToggleScript: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    onRetry: () -> Unit = {},
    offline: Boolean = false,
    playback: PlaybackState? = null,
    onTogglePlay: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onCycleSpeed: () -> Unit = {},
    onOpenEpisode: (String) -> Unit = {},
    onAddToQueue: (Episode) -> Unit = {},
) {
    if (state.loading) {
        val loadingColors = LocalMorningBriefColors.current
        Column(modifier = Modifier.fillMaxSize().background(loadingColors.page)) {
            DetailTopBar(
                channelName = "",
                onBack = onBack,
                shareTitle = null,
                shareText = null,
            )
            // T07201：详情数据还在路上时先放同 key 的封面占位，保证共享元素在目标页
            // 首帧就存在；数据到达后由轮播图无缝接管。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefDimensions.pagePadding, vertical = MorningBriefSpacing.sm)
                    .height(MorningBriefDimensions.detailMediaHeight)
                    .mbSharedBounds("hero-$episodeId-cover"),
            ) {
                MBCoverPlaceholder(
                    label = "正在加载节目",
                    seed = episodeId.ifBlank { "MorningBrief" },
                    modifier = Modifier.fillMaxSize(),
                    corner = MorningBriefDimensions.cornerLarge,
                    textSize = 40,
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                MBStateView(state = MBContentState.Loading, title = "正在加载节目")
            }
        }
        return
    }
    val episode = state.episode
    val colors = LocalMorningBriefColors.current
    var focusMode by rememberSaveable(episode?.id) { mutableStateOf(initialFocusMode) }
    Column(modifier = Modifier.fillMaxSize().background(colors.page)) {
        if (!focusMode) {
            DetailTopBar(
                channelName = state.channel?.name ?: episode?.channelType?.label.orEmpty(),
                onBack = onBack,
                shareTitle = episode?.title,
                shareText = episode?.let { "${it.title} · ${it.description.take(80)}" },
            )
            if (offline) {
                MBOfflineBanner(
                    message = "已下载节目仍可播放；新下载、评论和在线搜索暂不可用。",
                    modifier = Modifier.padding(bottom = MorningBriefSpacing.sm),
                )
            }
        }
        if (episode == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val emptyState = when {
                    offline -> MBContentState.Offline
                    state.loadError -> MBContentState.Error
                    else -> MBContentState.Empty
                }
                MBStateView(
                    state = emptyState,
                    title = when (emptyState) {
                        MBContentState.Offline -> "当前处于离线状态"
                        MBContentState.Error -> "节目加载失败"
                        else -> "节目不存在或已下线"
                    },
                    body = when (emptyState) {
                        MBContentState.Offline -> "网络恢复后可重试；已下载节目仍可从本机播放。"
                        MBContentState.Error -> "服务器暂时不可用，请重试；已缓存的内容仍可播放。"
                        else -> "可能已被频道下架，也可能还没同步到本机。"
                    },
                    actionLabel = "重试",
                    onAction = onRetry,
                    modifier = Modifier.testTag("detail-empty-state"),
                )
            }
        } else {
            DetailContent(
                episode = episode,
                focusMode = focusMode,
                onFocusChange = { focusMode = it },
                channelName = state.channel?.name.orEmpty(),
                channelIconUrl = state.channel?.let { it.iconUrl ?: it.coverUrl },
                favorite = state.favorite,
                downloadState = state.downloadState,
                downloadError = state.downloadError,
                scriptExpanded = state.scriptExpanded,
                carouselImages = state.carouselImages,
                segmentCovers = state.segmentCovers,
                offline = offline,
                playback = playback,
                onPlay = { onPlay(episode) },
                onTogglePlay = onTogglePlay,
                onSeekTo = onSeekTo,
                onCycleSpeed = onCycleSpeed,
                onOpenComments = onOpenComments,
                onAddToQueue = onAddToQueue,
                onToggleScript = onToggleScript,
                onToggleFavorite = onToggleFavorite,
                onDownload = onDownload,
                previousEpisodeId = state.previousEpisodeId,
                nextEpisodeId = state.nextEpisodeId,
                onOpenEpisode = onOpenEpisode,
                onBack = onBack,
            )
        }
    }
}

@Composable
private fun DetailTopBar(
    channelName: String,
    onBack: () -> Unit,
    shareTitle: String?,
    shareText: String?,
) {
    val context = LocalContext.current
    val messenger = com.morningbrief.core.designsystem.LocalMBMessenger.current
    MBCapsuleNav(
        title = "详情",
        leading = {
            MBIconButton(
                icon = MBIcon.Back,
                contentDescription = "返回",
                onClick = onBack,
            )
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "分享",
                    style = MaterialTheme.typography.labelLarge,
                    color = LocalMorningBriefColors.current.brand,
                    modifier = Modifier
                        .heightIn(min = MorningBriefDimensions.capsuleTouch)
                        .clickable(enabled = shareTitle != null) {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, shareTitle.orEmpty())
                                putExtra(Intent.EXTRA_TEXT, shareText.orEmpty())
                            }
                            context.startActivity(Intent.createChooser(send, "分享节目"))
                        }
                        .padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.xs),
                )
                Box {
                    var moreExpanded by remember { mutableStateOf(false) }
                    MBIconButton(
                        icon = MBIcon.More,
                        contentDescription = "更多",
                        onClick = { moreExpanded = true },
                    )
                    DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("复制节目标题") },
                            enabled = shareTitle != null,
                            onClick = {
                                moreExpanded = false
                                shareTitle?.let {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                        as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("节目标题", it))
                                    messenger?.show("标题已复制")
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("复制节目简介") },
                            enabled = !shareText.isNullOrBlank(),
                            onClick = {
                                moreExpanded = false
                                shareText?.let {
                                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                        as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("节目简介", it))
                                    messenger?.show("简介已复制")
                                }
                            },
                        )
                    }
                }
            }
        },
    )
    if (channelName.isNotBlank()) {
        Text(
            text = channelName,
            style = MaterialTheme.typography.labelLarge,
            color = LocalMorningBriefColors.current.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding, vertical = MorningBriefSpacing.xs),
        )
    }
}

@Composable
private fun DetailContent(
    episode: Episode,
    focusMode: Boolean,
    onFocusChange: (Boolean) -> Unit,
    channelName: String,
    channelIconUrl: String?,
    favorite: Boolean,
    downloadState: String?,
    downloadError: String?,
    scriptExpanded: Boolean,
    carouselImages: List<String>,
    segmentCovers: List<String?>,
    offline: Boolean,
    playback: PlaybackState?,
    onPlay: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
    onOpenComments: () -> Unit,
    onAddToQueue: (Episode) -> Unit,
    onToggleScript: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    previousEpisodeId: String?,
    nextEpisodeId: String?,
    onOpenEpisode: (String) -> Unit,
    onBack: () -> Unit,
) {
    val live = playback?.takeIf { it.episode?.id == episode.id }
    val colors = LocalMorningBriefColors.current
    var selectedTab by rememberSaveable(episode.id) { mutableStateOf(DetailTab.Overview) }
    // 专注阅读与正文共用同一滚动状态，退出后回到原阅读位置。
    val scrollState = rememberScrollState()
    var focusEntryFraction by rememberSaveable(episode.id) { mutableFloatStateOf(0f) }
    var restoreFraction by rememberSaveable(episode.id) { mutableStateOf<Float?>(null) }
    val exitFocus: (Float) -> Unit = { fraction ->
        restoreFraction = fraction
        onFocusChange(false)
    }
    // 专注阅读是详情页内的子状态：系统返回先退出专注，而不是直接弹出到首页。
    // 返回键处理放在 FocusReading 内部，才能带回用户实际读到的位置。
    LaunchedEffect(focusMode, scrollState.maxValue, restoreFraction) {
        val target = restoreFraction
        if (!focusMode && target != null && scrollState.maxValue > 0) {
            scrollState.scrollTo((target * scrollState.maxValue).toInt().coerceIn(0, scrollState.maxValue))
            restoreFraction = null
        }
    }
    if (focusMode) {
        FocusReading(
            episode = episode,
            tab = selectedTab,
            commentCount = episode.commentCount,
            offline = offline,
            initialFraction = focusEntryFraction,
            onOpenComments = onOpenComments,
            onExit = exitFocus,
        )
        return
    }
    val density = LocalDensity.current
    val switchThresholdPx = with(density) { MorningBriefDimensions.detailSwipeDismiss.toPx() }
    val backThresholdPx = with(density) { MorningBriefDimensions.detailSwipeBack.toPx() }
    var downPull by remember { mutableFloatStateOf(0f) }
    var backTriggered by remember { mutableStateOf(false) }
    val backNestedScroll = remember(scrollState, backThresholdPx, onBack) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source == NestedScrollSource.UserInput && scrollState.value == 0 && available.y > 0f) {
                    downPull += available.y
                    if (!backTriggered && downPull >= backThresholdPx) {
                        backTriggered = true
                        downPull = 0f
                        onBack()
                    }
                    return available
                }
                if (available.y < 0f) downPull = 0f
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                downPull = 0f
                backTriggered = false
                return Velocity.Zero
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("detail-root")
            .pointerInput(episode.id, previousEpisodeId, nextEpisodeId) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        total += dragAmount
                        if (abs(total) > switchThresholdPx / 4f) change.consume()
                    },
                    onDragEnd = {
                        if (abs(total) >= switchThresholdPx) {
                            if (total > 0f) {
                                previousEpisodeId?.let(onOpenEpisode)
                            } else {
                                nextEpisodeId?.let(onOpenEpisode)
                            }
                        }
                        total = 0f
                    },
                    onDragCancel = { total = 0f },
                )
            }
            .nestedScroll(backNestedScroll)
            .verticalScroll(scrollState)
            .padding(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        DetailHeader(episode = episode, channelName = channelName)
        DetailCarousel(
            images = carouselImages,
            coverUrl = episode.coverUrl,
            channelName = channelName,
            channelIconUrl = channelIconUrl,
            episodeId = episode.id,
        )
        DetailPlaybackCard(
            episode = episode,
            live = live,
            onPlay = onPlay,
            onTogglePlay = onTogglePlay,
            onSeekTo = onSeekTo,
            onCycleSpeed = onCycleSpeed,
        )
        DetailActions(
            favorite = favorite,
            downloadState = downloadState,
            downloadError = downloadError,
            offline = offline,
            onToggleFavorite = onToggleFavorite,
            onDownload = onDownload,
            onOpenComments = onOpenComments,
            onAddToQueue = { onAddToQueue(episode) },
        )
        DetailSegments(
            selected = selectedTab,
            onSelect = { selectedTab = it },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MorningBriefDimensions.pagePadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MBIconAction(
                icon = MBIcon.Reader,
                contentDescription = "专注阅读",
                onClick = {
                    focusEntryFraction = focusScrollFraction(scrollState.value, scrollState.maxValue)
                    onFocusChange(true)
                },
                tint = colors.brand,
                testTagName = "detail-focus-entry",
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "大字 · 少干扰",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
            )
        }
        when (selectedTab) {
            DetailTab.Overview -> {
                AiNotice(episode = episode)
                DescriptionCard(description = episode.description)
                KeyPointsCard(script = episode.script)
                if (episode.sources.isNotEmpty()) {
                    SourceSection(sources = episode.sources)
                }
            }
            DetailTab.Script -> ScriptCard(
                episode = episode,
                expanded = scriptExpanded,
                segmentCovers = segmentCovers,
                onToggle = onToggleScript,
                live = live,
                onPlay = onPlay,
                onTogglePlay = onTogglePlay,
                onSeekTo = onSeekTo,
            )
            DetailTab.Comments -> CommentSection(
                count = episode.commentCount,
                offline = offline,
                onOpen = onOpenComments,
            )
        }
    }
}

/**
 * T07180：专注阅读模式。隐藏封面、播放卡与操作区，只保留标题和大字号正文；
 * 概览/文稿/评论沿用进入前的 Tab，退出后回到原阅读位置所在页面。
 */
@Composable
private fun FocusReading(
    episode: Episode,
    tab: DetailTab,
    commentCount: Int,
    offline: Boolean,
    initialFraction: Float,
    onOpenComments: () -> Unit,
    onExit: (Float) -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val context = LocalContext.current
    val fontPrefs = remember {
        context.getSharedPreferences("morningbrief_focus_reading", 0)
    }
    var fontIndex by remember {
        mutableIntStateOf(fontPrefs.getInt("font_size_index", 1).coerceIn(0, 2))
    }
    val fontScale = LocalDensity.current.fontScale
    val largeFont = fontScale >= 1.8f
    val fontSizes = listOf(15, 17, 19)
    val bodySize = fontSizes[fontIndex]
    val bodyStyle = if (largeFont) {
        MaterialTheme.typography.bodyLarge
    } else {
        MaterialTheme.typography.bodyLarge.copy(
            fontSize = bodySize.sp,
            lineHeight = (bodySize * 1.7f).sp,
        )
    }
    val focusScroll = rememberScrollState()
    val readingProgress by remember {
        derivedStateOf { focusScrollFraction(focusScroll.value, focusScroll.maxValue) }
    }
    var initialRestored by rememberSaveable(episode.id) { mutableStateOf(false) }
    LaunchedEffect(focusScroll.maxValue, initialFraction) {
        if (!initialRestored && initialFraction > 0f && focusScroll.maxValue > 0) {
            focusScroll.scrollTo(
                (initialFraction * focusScroll.maxValue).toInt().coerceIn(0, focusScroll.maxValue),
            )
            initialRestored = true
        }
    }
    BackHandler { onExit(readingProgress) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .testTag("detail-focus-root"),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MorningBriefDimensions.pagePadding, vertical = MorningBriefSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "专注阅读",
                style = MaterialTheme.typography.labelLarge,
                color = colors.brand,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "已读 ${(readingProgress * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("focus-progress"),
            )
            Spacer(Modifier.width(MorningBriefSpacing.sm))
            MBIconAction(
                icon = MBIcon.Close,
                contentDescription = "退出专注",
                onClick = { onExit(readingProgress) },
                testTagName = "detail-focus-exit",
            )
        }
        LinearProgressIndicator(
            progress = { readingProgress },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MorningBriefDimensions.pagePadding)
                .testTag("focus-progress-bar"),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(focusScroll)
                .padding(
                    horizontal = MorningBriefDimensions.pagePadding,
                    vertical = MorningBriefSpacing.md,
                ),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
        ) {
            if (!largeFont) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "字号",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                )
                fontSizes.forEachIndexed { index, size ->
                    FilterChip(
                        selected = index == fontIndex,
                        onClick = {
                            fontIndex = index
                            fontPrefs.edit().putInt("font_size_index", index).apply()
                        },
                        label = { Text("$size") },
                        modifier = Modifier.testTag("focus-font-$size"),
                    )
                }
            }
        }
        Text(
            text = episode.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = MorningBriefFontWeights.semiBold,
            color = colors.textPrimary,
        )
        Text(
            text = "${formatDate(episode.date)} · ${formatDuration(episode.durationMs)}",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        when (tab) {
            DetailTab.Overview -> {
                Text(
                    text = episode.description.ifBlank { "本期暂无节目简介。" },
                    style = bodyStyle,
                    color = colors.textPrimary,
                )
                if (episode.script.isNotEmpty()) {
                    Text(
                        text = "本期要点",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = MorningBriefFontWeights.semiBold,
                        color = colors.textPrimary,
                    )
                    episode.script.take(5).forEach { line ->
                        Text(
                            text = "· ${stripImageMarkup(line).ifBlank { line }}",
                            style = bodyStyle,
                            color = colors.textSecondary,
                        )
                    }
                }
            }
            DetailTab.Script -> {
                if (episode.scriptCues.isNotEmpty()) {
                    episode.scriptCues.forEach { cue ->
                        Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs)) {
                            Text(
                                text = formatCueTime(cue.startMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.brand,
                            )
                            Text(
                                text = stripImageMarkup(cue.text).ifBlank { cue.text },
                                style = bodyStyle,
                                color = colors.textPrimary,
                            )
                        }
                    }
                } else if (episode.script.isNotEmpty()) {
                    episode.script.forEach { paragraph ->
                        Text(
                            text = stripImageMarkup(paragraph).ifBlank { paragraph },
                            style = bodyStyle,
                            color = colors.textPrimary,
                        )
                    }
                } else {
                    Text("本期暂无完整文稿", style = bodyStyle, color = colors.textSecondary)
                }
            }
            DetailTab.Comments -> CommentSection(
                count = commentCount,
                offline = offline,
                onOpen = onOpenComments,
            )
        }
        }
    }
}

private enum class DetailTab(val label: String) {
    Overview("概览"),
    Script("文稿"),
    Comments("评论"),
}

@Composable
private fun DetailHeader(episode: Episode, channelName: String) {
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                    .background(colors.brandSoft)
                    .padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefDimensions.space3),
            ) {
                Text(
                    text = channelName.ifBlank { episode.channelType.label },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.brand,
                )
            }
            Text(
                text = formatDate(episode.date),
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
            )
        }
        Text(
            text = episode.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = MorningBriefFontWeights.semiBold,
            color = colors.textPrimary,
            modifier = Modifier.mbSharedBounds("hero-${episode.id}-title"),
        )
        Text(
            text = buildString {
                append(formatDuration(episode.durationMs))
                append(" · 评论 ${episode.commentCount}")
                if (episode.aiGenerated) append(" · AI 生成")
                if (episode.sources.isNotEmpty()) append(" · 来源 ${episode.sources.size}")
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }
}

/**
 * 顶部图片轮播：优先正文内嵌图/节目级 images，无图时回退单张封面，再回退频道占位。
 * 交互对齐小程序：4 秒自动轮播、手动滑动、点击全屏预览、单图失败只降级该页。
 */
@Composable
private fun DetailCarousel(
    images: List<String>,
    coverUrl: String?,
    channelName: String,
    channelIconUrl: String?,
    episodeId: String,
) {
    val urls = images.ifEmpty { listOfNotNull(coverUrl?.takeIf { it.isNotBlank() }) }
    var iconFailed by remember(channelIconUrl) { mutableStateOf(false) }
    val icon = channelIconUrl?.takeIf { it.isNotBlank() }
    if (urls.isEmpty()) {
        if (icon != null && !iconFailed) {
            AsyncImage(
                model = icon,
                contentDescription = "${channelName.ifBlank { "频道" }}图标",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.detailMediaHeight)
                    .padding(horizontal = MorningBriefDimensions.pagePadding)
                    .mbSharedBounds("hero-$episodeId-cover")
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerLarge)),
                onError = { iconFailed = true },
            )
        } else {
            MBCoverPlaceholder(
                label = channelName.ifBlank { "MorningBrief" },
                seed = channelName.ifBlank { episodeId },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.detailMediaHeight)
                    .padding(horizontal = MorningBriefDimensions.pagePadding)
                    .mbSharedBounds("hero-$episodeId-cover"),
                corner = MorningBriefDimensions.cornerLarge,
                textSize = 56,
            )
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { urls.size })
    var previewIndex by remember(urls) { mutableStateOf<Int?>(null) }
    var aspect by remember(urls) { mutableFloatStateOf(16f / 9f) }

    LaunchedEffect(pagerState, urls.size) {
        if (urls.size <= 1) return@LaunchedEffect
        while (true) {
            delay(CAROUSEL_INTERVAL_MS)
            if (!pagerState.isScrollInProgress) {
                pagerState.animateScrollToPage((pagerState.currentPage + 1) % urls.size)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .aspectRatio(aspect.coerceIn(0.75f, 2.4f))
            .mbSharedBounds("hero-$episodeId-cover")
            .clip(RoundedCornerShape(MorningBriefDimensions.cornerLarge))
            .testTag("detail-carousel"),
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            var failed by remember(urls[page]) { mutableStateOf(false) }
            if (failed && icon != null && !iconFailed) {
                AsyncImage(
                    model = icon,
                    contentDescription = "${channelName.ifBlank { "频道" }}图标",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { previewIndex = page },
                    onError = { iconFailed = true },
                )
            } else if (failed) {
                MBCoverPlaceholder(
                    label = channelName.ifBlank { "图片加载失败" },
                    seed = urls[page],
                    modifier = Modifier.fillMaxSize(),
                    corner = MorningBriefDimensions.cornerLarge,
                    textSize = 28,
                )
            } else {
                AsyncImage(
                    model = urls[page],
                    contentDescription = "节目图片 ${page + 1}/${urls.size}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable { previewIndex = page },
                    onError = { failed = true },
                    onSuccess = { success ->
                        if (page == pagerState.currentPage) {
                            val drawable = success.result.drawable
                            val width = drawable.intrinsicWidth
                            val height = drawable.intrinsicHeight
                            if (width > 0 && height > 0) {
                                aspect = width.toFloat() / height.toFloat()
                            }
                        }
                    },
                )
            }
        }
        if (urls.size > 1) {
            Text(
                text = "${pagerState.currentPage + 1}/${urls.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MorningBriefColors.OnScrim,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(MorningBriefSpacing.sm)
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                    .background(MorningBriefColors.Scrim.copy(alpha = 0.55f).copy(alpha = 0.55f))
                    .padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefSpacing.xxs),
            )
        }
    }

    previewIndex?.let { index ->
        Dialog(
            onDismissRequest = { previewIndex = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MorningBriefColors.Scrim)
                    .clickable { previewIndex = null },
            ) {
                AsyncImage(
                    model = urls[index],
                    contentDescription = "全屏预览 ${index + 1}/${urls.size}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    text = "点击关闭  ${index + 1}/${urls.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MorningBriefColors.OnScrim,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(MorningBriefSpacing.lg),
                )
            }
        }
    }
}

private const val CAROUSEL_INTERVAL_MS = 4_000L

/** 文稿内嵌图：宽度铺满卡片，高度按原图比例并由 [heightIn] 钳制，失败时降级为说明块。 */
@Composable
private fun InlineScriptImage(url: String) {
    val colors = LocalMorningBriefColors.current
    var failed by remember(url) { mutableStateOf(false) }
    var preview by remember(url) { mutableStateOf(false) }
    if (failed) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(MorningBriefDimensions.inlineImageMinHeight)
                .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                .background(colors.brandSoft)
                .testTag("detail-inline-image-failed"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "配图加载失败",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
            )
        }
    } else {
        AsyncImage(
            model = url,
            contentDescription = "文稿配图",
            contentScale = ContentScale.FillWidth,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MorningBriefDimensions.inlineImageMinHeight, max = MorningBriefDimensions.detailHeroHeight)
                .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                .clickable { preview = true }
                .testTag("detail-inline-image"),
            onError = { failed = true },
        )
    }
    if (preview) {
        Dialog(
            onDismissRequest = { preview = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MorningBriefColors.Scrim)
                    .clickable { preview = false }
                    .testTag("detail-inline-image-preview"),
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = "文稿配图全屏预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    text = "点击关闭",
                    style = MaterialTheme.typography.labelMedium,
                    color = MorningBriefColors.OnScrim,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(MorningBriefSpacing.lg),
                )
            }
        }
    }
}

@Composable
private fun DetailPlaybackCard(
    episode: Episode,
    live: PlaybackState?,
    onPlay: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCycleSpeed: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val isCurrent = live != null
    val durationMs = live?.durationMs?.takeIf { it > 0L } ?: episode.durationMs
    val positionMs = live?.positionMs?.coerceAtLeast(0L) ?: 0L
    val ratio = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    var dragging by remember(episode.id) { mutableStateOf<Float?>(null) }
    val shownRatio = dragging ?: ratio

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .testTag("detail-playback-card"),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        colors = CardDefaults.cardColors(containerColor = colors.card),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        !isCurrent -> "本期节目"
                        live?.isPlaying == true -> "正在播放"
                        else -> "已暂停"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isCurrent) colors.brand else colors.textSecondary,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
                    color = colors.brandSoft,
                    modifier = Modifier
                        .heightIn(min = MorningBriefDimensions.capsuleTouch)
                        .clickable(enabled = isCurrent, onClick = onCycleSpeed)
                        .testTag("detail-speed"),
                ) {
                    Text(
                        text = "${formatSpeed(live?.speed ?: 1f)}×",
                        modifier = Modifier.padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefSpacing.xs),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.brand,
                    )
                }
            }
            Slider(
                value = shownRatio,
                onValueChange = { if (isCurrent) dragging = it },
                onValueChangeFinished = {
                    dragging?.let { value -> onSeekTo((value * durationMs).toLong()) }
                    dragging = null
                },
                enabled = isCurrent && durationMs > 0L,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.capsuleTouch)
                    .testTag("detail-progress"),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatTime(positionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = formatTime(durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MorningBriefDimensions.capsuleTouch)
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
                    .background(colors.brand)
                    .clickable { if (isCurrent) onTogglePlay() else onPlay() }
                    .testTag("detail-play-button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                MBIconVector(
                    icon = if (isCurrent && live?.isPlaying == true) MBIcon.Pause else MBIcon.Play,
                    color = colors.onBrand,
                    size = MorningBriefDimensions.iconLg20,
                )
                Spacer(Modifier.width(MorningBriefSpacing.xs))
                Text(
                    text = if (isCurrent && live?.isPlaying == true) "暂停" else "播放",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onBrand,
                )
            }
        }
    }
}

@Composable
private fun DetailActions(
    favorite: Boolean,
    downloadState: String?,
    downloadError: String?,
    offline: Boolean,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    onOpenComments: () -> Unit,
    onAddToQueue: (() -> Unit)?,
) {
    val colors = LocalMorningBriefColors.current
    var moreExpanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DetailAction(
                icon = MBIcon.Heart,
                label = if (favorite) "已收藏" else "收藏",
                selected = favorite,
                onClick = onToggleFavorite,
                tag = "detail-favorite",
            )
            DetailAction(
                icon = MBIcon.Download,
                label = downloadLabel(downloadState, offline),
                enabled = !offline && downloadState != "COMPLETED" && downloadState != "DOWNLOADING" && downloadState != "QUEUED",
                onClick = onDownload,
                tag = "detail-download",
            )
            Box {
                DetailAction(
                    icon = MBIcon.More,
                    label = "更多",
                    onClick = { moreExpanded = true },
                    tag = "detail-more",
                )
                DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("加入队列") },
                        enabled = onAddToQueue != null,
                        modifier = Modifier.testTag("detail-queue"),
                        onClick = {
                            moreExpanded = false
                            onAddToQueue?.invoke()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("查看评论") },
                        enabled = !offline,
                        modifier = Modifier.testTag("open-comments"),
                        onClick = {
                            moreExpanded = false
                            onOpenComments()
                        },
                    )
                }
            }
        }
        if (offline && downloadState == null) {
            Text(
                text = "离线状态，无法发起新下载；已下载节目仍可播放。",
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("detail-offline-hint"),
            )
        }
        if (offline && downloadState == "COMPLETED") {
            Text(
                text = "已下载，可离线播放。",
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("detail-offline-playable"),
            )
        }
        if (downloadState == "FAILED" && !downloadError.isNullOrBlank()) {
            Text(
                text = downloadError.substringAfter('|'),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("detail-download-error"),
            )
        }
    }
}

@Composable
private fun DetailAction(
    icon: com.morningbrief.core.designsystem.MBVector,
    label: String,
    onClick: () -> Unit,
    tag: String,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = LocalMorningBriefColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    Column(
        modifier = Modifier
            .widthIn(min = MorningBriefDimensions.coverMd)
            .heightIn(min = MorningBriefDimensions.rowMinHeight)
            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
            .background(
                when {
                    selected -> colors.brandSoft
                    pressed -> colors.brandSoft.copy(alpha = 0.6f)
                    else -> Color.Transparent
                },
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = MorningBriefSpacing.sm)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
    ) {
        MBIconVector(
            icon = icon,
            color = if (enabled) colors.brand else colors.textSecondary.copy(alpha = 0.4f),
            size = MorningBriefDimensions.iconLg22,
            contentDescription = label,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) colors.brand else colors.textSecondary.copy(alpha = 0.4f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailSegments(selected: DetailTab, onSelect: (DetailTab) -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
    ) {
        DetailTab.entries.forEach { tab ->
            MBChip(
                label = tab.label,
                selected = selected == tab,
                onClick = { onSelect(tab) },
                modifier = Modifier.testTag("detail-tab-${tab.name.lowercase()}"),
            )
        }
    }
}

@Composable
private fun AiNotice(episode: Episode) {
    if (!episode.aiGenerated) return
    val colors = LocalMorningBriefColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .testTag("detail-ai-tip"),
        colors = CardDefaults.cardColors(containerColor = colors.brandSoft),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text(
                text = "AI 提示",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = MorningBriefFontWeights.semiBold,
                color = colors.brand,
            )
            Text(
                text = episode.aiDisclaimer ?: "本节目由 AI 生成，仅供参考；重要信息请核对原始来源。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun DescriptionCard(description: String) {
    val colors = LocalMorningBriefColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text("节目简介", style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
            Text(
                text = description.ifBlank { "本期暂无节目简介。" },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        }
    }
}

@Composable
private fun KeyPointsCard(script: List<String>) {
    if (script.isEmpty()) return
    val colors = LocalMorningBriefColors.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text("本期要点", style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
            script.take(3).forEach { line ->
                Row(verticalAlignment = Alignment.Top) {
                    Text("•", color = colors.brand, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(MorningBriefSpacing.xs))
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                }
            }
        }
    }
}

@Composable
private fun ScriptCard(
    episode: Episode,
    expanded: Boolean,
    segmentCovers: List<String?>,
    onToggle: () -> Unit,
    live: PlaybackState?,
    onPlay: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val cues = episode.scriptCues
    var followEnabled by rememberSaveable(episode.id) { mutableStateOf(false) }
    var pendingSeekMs by remember(episode.id) { mutableStateOf<Long?>(null) }
    val activeIndex = if (followEnabled && live?.episode?.id == episode.id) {
        activeScriptCueIndex(cues, live?.positionMs ?: 0L)
    } else {
        null
    }

    LaunchedEffect(live?.episode?.id, pendingSeekMs) {
        val target = pendingSeekMs ?: return@LaunchedEffect
        if (live?.episode?.id == episode.id) {
            onSeekTo(target)
            pendingSeekMs = null
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("节目文稿", style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
                Spacer(Modifier.weight(1f))
                if (cues.isNotEmpty()) {
                    Text(
                        text = "跟随播放",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    Spacer(Modifier.width(MorningBriefSpacing.xs))
                    Switch(
                        checked = followEnabled,
                        onCheckedChange = { followEnabled = it },
                        modifier = Modifier.testTag("detail-script-follow"),
                    )
                } else if (episode.script.isNotEmpty()) {
                    MBIconAction(
                        icon = if (expanded) MBIcon.ArrowUp else MBIcon.ArrowDown,
                        contentDescription = if (expanded) "收起文稿" else "查看完整文稿",
                        onClick = onToggle,
                        tint = colors.brand,
                        testTagName = "detail-script-toggle",
                    )
                }
            }
            if (episode.script.isEmpty()) {
                Text(
                    text = "本期暂无完整文稿",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = MorningBriefFontWeights.medium,
                    modifier = Modifier.testTag("detail-empty-script"),
                )
                Text(
                    text = "节目简介与音频仍可正常查看；文稿上线后会自动出现在这里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            } else if (cues.isNotEmpty()) {
                cues.forEachIndexed { index, cue ->
                    val active = index == activeIndex
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (active) {
                                    Modifier.testTag("detail-cue-active-$index")
                                } else {
                                    Modifier.testTag("detail-cue-$index")
                                },
                            )
                            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                            .clickable {
                                if (live?.episode?.id == episode.id) {
                                    onSeekTo(cue.startMs)
                                    if (live?.isPlaying == false) onTogglePlay()
                                } else {
                                    pendingSeekMs = cue.startMs
                                    onPlay()
                                }
                            },
                        color = if (active) colors.brandSoft else Color.Transparent,
                        shape = RoundedCornerShape(MorningBriefDimensions.corner),
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = MorningBriefSpacing.sm,
                                vertical = MorningBriefSpacing.xs,
                            ),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (active) {
                                    Text(
                                        text = "正在播放",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.brand,
                                    )
                                    Spacer(Modifier.width(MorningBriefSpacing.xs))
                                }
                                Text(
                                    text = formatCueTime(cue.startMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) colors.brand else colors.textSecondary,
                                )
                            }
                            Text(
                                text = stripImageMarkup(cue.text).ifBlank { cue.text },
                                style = MaterialTheme.typography.bodyMedium,
                                lineHeight = MaterialTheme.typography.bodyLarge.lineHeight,
                            )
                            buildList {
                                segmentCovers.getOrNull(index)?.let(::add)
                                addAll(extractImageUrls(cue.text))
                            }.distinct().forEach { url ->
                                InlineScriptImage(url = url)
                            }
                        }
                    }
                }
                Text(
                    text = if (followEnabled) {
                        "跟随中：播放到哪句就高亮哪句，点句子可跳转。"
                    } else {
                        "已提供逐句时间轴；打开跟随播放后可高亮当前句。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            } else if (expanded) {
                episode.script.forEachIndexed { index, paragraph ->
                    val text = stripImageMarkup(paragraph)
                    if (text.isNotBlank()) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = MaterialTheme.typography.bodyLarge.lineHeight,
                        )
                    }
                    buildList {
                        segmentCovers.getOrNull(index)?.let(::add)
                        addAll(extractImageUrls(paragraph))
                    }.distinct().forEach { url ->
                        InlineScriptImage(url = url)
                    }
                }
            } else {
                Text(
                    text = stripImageMarkup(episode.script.first()).ifBlank { episode.script.first() },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (live == null) {
                Text(
                    text = "播放本节目后可查看实时进度。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
        }
    }
}

private fun formatCueTime(positionMs: Long): String {
    val totalSeconds = (positionMs / 1_000L).coerceAtLeast(0L)
    return "%d:%02d".format(Locale.ROOT, totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun SourceSection(sources: List<EpisodeSource>) {
    val clipboard = LocalClipboardManager.current
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        Text(
            text = "来源",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = MorningBriefFontWeights.semiBold,
            modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = MorningBriefDimensions.pagePadding),
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            items(items = sources, key = { it.title }) { source ->
                AssistChip(
                    onClick = {
                        clipboard.setText(
                            AnnotatedString(source.url ?: "${source.title}（${source.publisher}）"),
                        )
                    },
                    modifier = Modifier.widthIn(max = MorningBriefDimensions.sourceChipMaxWidth),
                    label = {
                        Text(
                            text = source.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        Text(
            text = "点击来源可复制原文链接",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
        )
    }
}

@Composable
private fun CommentSection(count: Int, offline: Boolean, onOpen: () -> Unit) {
    val colors = LocalMorningBriefColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding)
            .heightIn(min = MorningBriefDimensions.coverSm),
        color = colors.card,
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text("评论 ($count)", style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
            Text(
                text = if (offline) "离线状态，评论暂不可用。" else if (count > 0) "查看全部 $count 条评论，可点赞或发布。" else "还没有评论，来听听第一期。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            if (!offline) {
                MBIconAction(
                    icon = MBIcon.Comment,
                    contentDescription = "进入评论",
                    onClick = onOpen,
                    tint = colors.brand,
                    testTagName = "comment-entry",
                )
            }
        }
    }
}

private fun downloadLabel(state: String?, offline: Boolean): String = when (state) {
    null -> if (offline) "离线不可下载" else "下载"
    "QUEUED" -> "已加入下载"
    "DOWNLOADING" -> "下载中"
    "COMPLETED" -> "已下载"
    "PAUSED" -> if (offline) "离线不可继续" else "继续下载"
    "FAILED" -> if (offline) "离线不可重试" else "重试下载"
    else -> if (offline) "离线不可下载" else "下载"
}

private fun formatDate(date: String): String = runCatching {
    LocalDate.parse(date).format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA))
}.getOrDefault(date)

private fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return if (minutes >= 60) {
        "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:00"
    } else {
        "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
    }
}

/** 滚动位置归一化为 0..1；maxValue 尚未布局完成时按 0 处理。 */
internal fun focusScrollFraction(value: Int, maxValue: Int): Float =
    if (maxValue > 0) (value.toFloat() / maxValue).coerceIn(0f, 1f) else 0f

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
}

private fun formatSpeed(value: Float): String =
    if (value == value.toInt().toFloat()) "${value.toInt()}.0" else "%.2f".format(value)


