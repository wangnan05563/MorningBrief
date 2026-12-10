package com.morningbrief.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBCoverArtwork
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefFontWeights
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.designsystem.mbSharedBounds
import com.morningbrief.core.model.Episode
import com.morningbrief.core.player.PlaybackErrorKind
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val speedOptions = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
private val sleepOptions = listOf(15, 30, 60)
private const val MAX_QUEUE_UNDO = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerRoute(
    state: PlaybackState,
    controller: PlayerController,
    onBack: () -> Unit,
    onDriveMode: () -> Unit,
    onOpenDownloads: () -> Unit,
    channelName: String = "",
    channelIconUrl: String? = null,
    openQueueInitially: Boolean = false,
    sharedElementKey: String? = null,
) {
    var showQueue by remember { mutableStateOf(openQueueInitially) }
    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var dragTotal by remember { mutableFloatStateOf(0f) }
    var sleepMinutes by remember { mutableIntStateOf(0) }
    var sleepRemainingMs by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }
    val colors = LocalMorningBriefColors.current
    val coverSharedModifier = if (sharedElementKey != null) {
        Modifier.mbSharedBounds("$sharedElementKey-cover")
    } else {
        Modifier
    }
    val titleSharedModifier = if (sharedElementKey != null) {
        Modifier.mbSharedBounds("$sharedElementKey-title")
    } else {
        Modifier
    }

    LaunchedEffect(state.positionMs, dragging) {
        if (!dragging) dragPosition = state.positionMs.toFloat()
    }
    LaunchedEffect(sleepMinutes) {
        if (sleepMinutes <= 0) {
            sleepRemainingMs = 0f
            return@LaunchedEffect
        }
        sleepRemainingMs = sleepMinutes * 60_000f
        while (isActive && sleepRemainingMs > 0f) {
            delay(1_000)
            sleepRemainingMs = (sleepRemainingMs - 1_000f).coerceAtLeast(0f)
        }
        if (sleepRemainingMs <= 0f) {
            controller.pause()
            sleepMinutes = 0
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("playerScreen")
                .background(
                    Brush.verticalGradient(
                        listOf(
                            colors.brandSoft.copy(alpha = 0.7f),
                            colors.page,
                        ),
                    ),
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.sm)
                .padding(bottom = MorningBriefDimensions.playerContentBottom),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
        ) {
            // 头图：收起 + 正在播放 + 队列入口；上滑收起。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragTotal = 0f },
                            onDragCancel = { dragTotal = 0f },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                dragTotal += amount
                            },
                            onDragEnd = {
                                if (dragTotal > 120f) onBack()
                                dragTotal = 0f
                            },
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MBIconButton(
                    icon = MBIcon.ChevronDown,
                    contentDescription = "收起播放器",
                    onClick = onBack,
                    modifier = Modifier.testTag("playerCollapse"),
                )
                Text(
                    text = when {
                        state.isBuffering -> "缓冲中"
                        state.error != null -> "播放失败"
                        state.isPlaying -> "正在播放"
                        state.episode != null -> "已暂停"
                        else -> "播放器"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = MorningBriefFontWeights.semiBold,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = MorningBriefSpacing.sm),
                )
                MBIconAction(
                    icon = MBIcon.Car,
                    contentDescription = "驾驶模式",
                    onClick = onDriveMode,
                    testTagName = "playerDriveButton",
                    tint = colors.textSecondary,
                )
                MBIconButton(
                    icon = MBIcon.Queue,
                    contentDescription = "打开收听计划，当前队列 ${state.queue.size} 条",
                    onClick = { showQueue = true },
                    modifier = Modifier.testTag("playerQueueButton"),
                )
            }

            // 第一屏优先：封面 + 标题 + 频道/时长，一屏内能看到进度与控制。
            Box(
                modifier = Modifier
                    .size(MorningBriefDimensions.playerCoverLarge)
                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerLarge))
                    .then(coverSharedModifier),
            ) {
                MBCoverArtwork(
                    coverUrl = state.episode?.coverUrl,
                    iconUrl = channelIconUrl,
                    label = state.episode?.title.orEmpty().ifBlank { "MB" },
                    seed = state.episode?.channelId.orEmpty().ifBlank { "MorningBrief" },
                    modifier = Modifier.fillMaxSize(),
                    corner = MorningBriefDimensions.cornerLarge,
                    textSize = 48,
                )
            }
            Text(
                text = state.episode?.title ?: "还没有播放内容",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = MorningBriefFontWeights.bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = colors.textPrimary,
                modifier = Modifier
                    .then(titleSharedModifier)
                    .testTag("playerTitle"),
            )
            Text(
                text = buildString {
                    append(channelName.ifBlank { state.episode?.channelType?.label.orEmpty() })
                    if (!state.episode?.date.isNullOrBlank()) {
                        append(" · ")
                        append(state.episode?.date)
                    }
                    if ((state.episode?.durationMs ?: 0L) > 0L) {
                        append(" · ")
                        append(formatTime(state.episode?.durationMs ?: 0L))
                    }
                }.trim(' ', '·'),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("playerMeta"),
            )
            if (state.usingOffline) {
                Surface(
                    color = colors.brandSoft,
                    shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
                    modifier = Modifier.testTag("playerOfflineBadge"),
                ) {
                    Text(
                        "已下载版本 · 离线播放",
                        modifier = Modifier.padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.xs),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.brand,
                    )
                }
            }

            Slider(
                value = dragPosition.coerceIn(0f, state.durationMs.toFloat().coerceAtLeast(1f)),
                onValueChange = {
                    dragging = true
                    dragPosition = it
                },
                onValueChangeFinished = {
                    dragging = false
                    controller.seekTo(dragPosition.toLong())
                },
                valueRange = 0f..state.durationMs.toFloat().coerceAtLeast(1f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("playerProgress"),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(dragPosition.toLong()), style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            }
            if (state.isBuffering) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("playerBuffering"))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MBIconButton(
                    icon = MBIcon.Previous,
                    contentDescription = "上一集",
                    onClick = controller::previous,
                    modifier = Modifier.testTag("playerPrevious"),
                )
                MBIconAction(
                    icon = if (state.isPlaying) MBIcon.Pause else MBIcon.Play,
                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                    onClick = controller::toggle,
                    style = MBIconActionStyle.Pill,
                    pillHeight = MorningBriefDimensions.playButton,
                    pillMinWidth = MorningBriefDimensions.playButton,
                    iconSize = MorningBriefDimensions.iconLg,
                    testTagName = "playerToggle",
                )
                MBIconButton(
                    icon = MBIcon.Next,
                    contentDescription = "下一集",
                    onClick = controller::next,
                    modifier = Modifier.testTag("playerNext"),
                )
            }

            // 首屏第二层：常用设置收成一行 chips，点击打开轻量面板。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("playerQuickChips"),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                FilterChip(
                    selected = false,
                    onClick = { showSpeed = true },
                    label = { Text("倍速 ${state.speed}x") },
                    modifier = Modifier.weight(1f).testTag("playerSpeedChip"),
                )
                FilterChip(
                    selected = sleepMinutes > 0,
                    onClick = { showSleep = true },
                    label = { Text(if (sleepMinutes > 0) "定时 $sleepMinutes 分" else "定时") },
                    modifier = Modifier.weight(1f).testTag("playerSleepChip"),
                )
                FilterChip(
                    selected = showQueue,
                    onClick = { showQueue = true },
                    label = { Text("队列 ${state.queue.size}") },
                    modifier = Modifier.weight(1f).testTag("playerQueueChip"),
                )
            }
            Text(
                text = queueSummary(state),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("playerQueueSummary"),
            )

            state.error?.let { error ->
                val title = when (state.errorKind) {
                    PlaybackErrorKind.OFFLINE -> "当前无网络"
                    PlaybackErrorKind.NETWORK -> "网络不稳定"
                    PlaybackErrorKind.SOURCE -> "音频源不可用"
                    null -> "播放失败"
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.testTag("playerErrorCard"),
                ) {
                    Column(
                        modifier = Modifier.padding(MorningBriefSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                    ) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.testTag("playerErrorMessage"),
                        )
                        Text(
                            text = "错误码 " + when (state.errorKind) {
                                PlaybackErrorKind.OFFLINE -> "ERR_OFFLINE"
                                PlaybackErrorKind.NETWORK -> "ERR_NETWORK"
                                PlaybackErrorKind.SOURCE -> "ERR_SOURCE"
                                null -> "ERR_UNKNOWN"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.testTag("playerErrorCode"),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                            MBIconAction(
                                icon = MBIcon.Refresh,
                                contentDescription = "重试",
                                onClick = controller::retry,
                                testTagName = "playerRetry",
                            )
                            MBIconAction(
                                icon = MBIcon.Download,
                                contentDescription = "查看下载",
                                onClick = onOpenDownloads,
                                style = MBIconActionStyle.Soft,
                                testTagName = "playerOpenDownloads",
                            )
                        }
                    }
                }
            }

            Text(
                "上滑收起 · 左右滑动迷你播放器切歌",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = MorningBriefSpacing.xs),
            )
        }

    }

    if (showQueue) {
        ListeningPlanSheet(
            state = state,
            controller = controller,
            onDismiss = { showQueue = false },
        )
    }
    if (showSpeed) {
        ModalBottomSheet(onDismissRequest = { showSpeed = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MorningBriefSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                Text("播放倍速", style = MaterialTheme.typography.titleLarge, fontWeight = MorningBriefFontWeights.bold)
                Text(
                    "当前 ${state.speed}x，最高 3.0x",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                speedOptions.forEach { speed ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MorningBriefDimensions.capsuleTouch)
                            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                            .clickable {
                                controller.setSpeed(speed)
                                showSpeed = false
                            }
                            .padding(horizontal = MorningBriefSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${speed}x",
                            color = if (abs(state.speed - speed) < 0.01f) colors.brand else colors.textPrimary,
                            fontWeight = if (abs(state.speed - speed) < 0.01f) MorningBriefFontWeights.semiBold else MorningBriefFontWeights.normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (abs(state.speed - speed) < 0.01f) {
                            Text("当前", style = MaterialTheme.typography.labelSmall, color = colors.brand)
                        }
                    }
                }
            }
        }
    }
    if (showSleep) {
        ModalBottomSheet(onDismissRequest = { showSleep = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MorningBriefSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                Text("睡眠定时", style = MaterialTheme.typography.titleLarge, fontWeight = MorningBriefFontWeights.bold)
                Text(
                    if (sleepMinutes > 0) "剩余 ${formatTime(sleepRemainingMs.toLong())}" else "到点自动暂停",
                    modifier = Modifier.testTag("playerSleepStatus"),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                sleepOptions.forEach { minutes ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MorningBriefDimensions.capsuleTouch)
                            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                            .clickable {
                                sleepMinutes = if (sleepMinutes == minutes) 0 else minutes
                                showSleep = false
                            }
                            .padding(horizontal = MorningBriefSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (sleepMinutes == minutes) "$minutes 分（点击取消）" else "$minutes 分",
                            color = if (sleepMinutes == minutes) colors.brand else colors.textPrimary,
                        )
                    }
                }
                MBIconAction(
                    icon = MBIcon.Moon,
                    contentDescription = "关闭定时",
                    onClick = {
                        sleepMinutes = 0
                        showSleep = false
                    },
                    tint = colors.textSecondary,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListeningPlanSheet(
    state: PlaybackState,
    controller: PlayerController,
    onDismiss: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val rowHeightPx = with(LocalDensity.current) { MorningBriefDimensions.queueRowHeight.toPx() }
    val latestState by rememberUpdatedState(state)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var pendingUndos by remember { mutableStateOf<List<UndoRemoval>>(emptyList()) }
    var showClearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(pendingUndos) {
        if (pendingUndos.isNotEmpty()) {
            delay(6_000)
            pendingUndos = pendingUndos.dropLast(1)
        }
    }

    fun removeWithUndo(index: Int) {
        val episode = state.queue.getOrNull(index) ?: return
        val wasCurrent = index == state.queueIndex
        pendingUndos = (listOf(UndoRemoval(episode, index, wasCurrent)) + pendingUndos)
            .take(MAX_QUEUE_UNDO)
        controller.removeQueueItem(episode.id)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MorningBriefSpacing.lg)
                .padding(bottom = MorningBriefSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Text(
                "收听计划",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = MorningBriefFontWeights.bold,
                color = colors.textPrimary,
            )
            Text(
                if (state.queue.isEmpty()) {
                    "收听计划是空的"
                } else {
                    "当前 ${state.queueIndex + 1}/${state.queueSize.coerceAtLeast(state.queue.size)}；拖动排序，删除当前项会自动播下一首，6 秒内可撤销。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            if (state.queue.isEmpty()) {
                Text(
                    "从节目详情加入队列后，可在这里连续收听。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = MorningBriefDimensions.playerSheetMaxHeight)
                    .testTag("listeningPlanSheet"),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
            ) {
                itemsIndexed(state.queue, key = { _, episode -> episode.id }) { index, episode ->
                    val current = index == state.queueIndex
                    val latestIndex by rememberUpdatedState(index)
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (current) colors.brandSoft else colors.card,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MorningBriefDimensions.coverMd)
                            .clickable {
                                controller.playAt(index)
                                onDismiss()
                            }
                            .testTag("queueItem-$index"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(MorningBriefDimensions.capsuleTouch)
                                    .semantics {
                                        contentDescription = if (current) "当前播放，拖动排序" else "拖动排序"
                                    }
                                    .pointerInput(episode.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingIndex = latestIndex
                                                dragOffset = 0f
                                            },
                                            onDragCancel = {
                                                draggingIndex = null
                                                dragOffset = 0f
                                            },
                                            onDragEnd = {
                                                draggingIndex = null
                                                dragOffset = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffset += dragAmount.y
                                                val moving = draggingIndex ?: return@detectDragGesturesAfterLongPress
                                                val lastIndex = latestState.queue.lastIndex
                                                if (lastIndex < 0) return@detectDragGesturesAfterLongPress
                                                val actualRowHeight = listState.layoutInfo.visibleItemsInfo
                                                    .firstOrNull { it.key == episode.id }
                                                    ?.size
                                                    ?.toFloat()
                                                    ?.takeIf { it > 0f }
                                                    ?: rowHeightPx
                                                val target = queueDragTarget(
                                                    currentIndex = moving,
                                                    dragOffsetPx = dragOffset,
                                                    rowHeightPx = actualRowHeight,
                                                    lastIndex = lastIndex,
                                                )
                                                if (target != moving) {
                                                    controller.moveQueueItem(moving, target)
                                                    draggingIndex = target
                                                    dragOffset -= (target - moving) * actualRowHeight
                                                }
                                            },
                                        )
                                    }
                                    .testTag("queueDrag-$index")
                                    .clip(RoundedCornerShape(MorningBriefDimensions.cornerSmall))
                                    .background(if (draggingIndex == index) colors.brand else colors.divider),
                                contentAlignment = Alignment.Center,
                            ) {
                                MBIconVector(
                                    icon = if (current) MBIcon.Play else MBIcon.Reorder,
                                    color = if (draggingIndex == index) colors.heroInk else colors.textSecondary,
                                    size = MorningBriefDimensions.iconLg20,
                                    contentDescription = null,
                                )
                            }
                            Spacer(Modifier.width(MorningBriefSpacing.sm))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    episode.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = colors.textPrimary,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "${if (current) "正在播放" else "第 ${index + 1} 条"} · ${formatTime(episode.durationMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                )
                            }
                            MBIconAction(
                                icon = MBIcon.Delete,
                                contentDescription = "移除",
                                onClick = { removeWithUndo(index) },
                                style = MBIconActionStyle.Danger,
                                testTagName = "queueDelete-$index",
                            )
                        }
                    }
                }
            }
            pendingUndos.firstOrNull()?.let { undo ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.brandSoft),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("queueUndoBar"),
                ) {
                    Row(
                        modifier = Modifier.padding(start = MorningBriefSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (pendingUndos.size > 1) {
                                "已移除「${undo.episode.title.let { if (it.length > 14) it.take(14) + "…" else it }}」等 ${pendingUndos.size} 条，6 秒内可撤销"
                            } else {
                                "已移除「${undo.episode.title.let { if (it.length > 14) it.take(14) + "…" else it }}」，6 秒内可撤销"
                            },
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                        )
                        MBIconAction(
                            icon = MBIcon.Undo,
                            contentDescription = "撤销",
                            onClick = {
                                controller.enqueue(undo.episode)
                                val lastIndex = (controller.state.value.queue.size - 1).coerceAtLeast(0)
                                controller.moveQueueItem(lastIndex, undo.index.coerceAtMost(lastIndex))
                                if (undo.wasCurrent) {
                                    controller.playAt(undo.index.coerceAtMost(controller.state.value.queue.lastIndex))
                                }
                                pendingUndos = pendingUndos.drop(1)
                                scope.launch {
                                    val target = undo.index.coerceAtMost(
                                        controller.state.value.queue.lastIndex.coerceAtLeast(0),
                                    )
                                    listState.animateScrollToItem(target)
                                }
                            },
                            tint = colors.brand,
                            testTagName = "queueUndo",
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                MBIconAction(
                    icon = MBIcon.Delete,
                    contentDescription = "清空计划",
                    onClick = { showClearConfirm = true },
                    style = MBIconActionStyle.Soft,
                    tint = colors.danger,
                    modifier = Modifier.weight(1f),
                    testTagName = "queueClear",
                )
                MBIconAction(
                    icon = MBIcon.Check,
                    contentDescription = "完成",
                    onClick = onDismiss,
                    style = MBIconActionStyle.Pill,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空收听计划？") },
            text = { Text("队列和收听计划会一起清理，清空后无法撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        controller.clearQueue()
                        pendingUndos = emptyList()
                        showClearConfirm = false
                        onDismiss()
                    },
                    modifier = Modifier.testTag("queueClearConfirm"),
                ) { Text("清空", color = colors.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SettingCard(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(modifier = Modifier.padding(MorningBriefSpacing.md), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
            Text(title, fontWeight = MorningBriefFontWeights.semiBold)
            content()
        }
    }
}

private fun queueSummary(state: PlaybackState): String {
    if (state.queue.isEmpty()) return "收听计划是空的"
    val upcoming = if (state.queueIndex >= 0 && state.queueIndex < state.queue.size) {
        state.queue.drop(state.queueIndex + 1)
    } else {
        state.queue
    }
    return when (upcoming.size) {
        0 -> "已是收听计划的最后一期"
        1 -> "接下来 1 条：${upcoming.first().title}"
        else -> "接下来 ${upcoming.size} 条"
    }
}

private data class UndoRemoval(
    val episode: Episode,
    val index: Int,
    val wasCurrent: Boolean,
)

/**
 * 将拖动位移换算成目标行；独立成纯函数便于验证边界：
 * 上移/下移夹紧到 [0, lastIndex]，行高异常时保持原位。
 */
internal fun queueDragTarget(
    currentIndex: Int,
    dragOffsetPx: Float,
    rowHeightPx: Float,
    lastIndex: Int,
): Int {
    if (lastIndex < 0) return currentIndex
    if (rowHeightPx <= 0f) return currentIndex
    val steps = (dragOffsetPx / rowHeightPx).roundToInt()
    return (currentIndex + steps).coerceIn(0, lastIndex)
}

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
}
