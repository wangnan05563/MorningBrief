package com.morningbrief.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefFontWeights
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.player.PlaybackErrorKind
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val speedOptions = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
private val sleepOptions = listOf(15, 30, 60)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerRoute(
    state: PlaybackState,
    controller: PlayerController,
    onBack: () -> Unit,
    onDriveMode: () -> Unit,
    onOpenDownloads: () -> Unit,
) {
    var showQueue by remember { mutableStateOf(false) }
    var dragTotal by remember { mutableFloatStateOf(0f) }
    var sleepMinutes by remember { mutableIntStateOf(0) }
    var sleepRemainingMs by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("playerScreen")
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        FlowRow(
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
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            TextButton(onClick = onBack, modifier = Modifier.testTag("playerCollapse")) {
                Text("收起")
            }
            Text(
                "队列 ${state.queueIndex + 1}/${state.queueSize.coerceAtLeast(1)}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = onDriveMode,
                modifier = Modifier.testTag("playerDriveButton"),
            ) {
                Text("驾驶")
            }
            TextButton(
                onClick = { showQueue = true },
                modifier = Modifier.testTag("playerQueueButton"),
            ) {
                Text("队列")
            }
        }

        Box(
            modifier = Modifier
                .size(MorningBriefDimensions.playerCover)
                .clip(RoundedCornerShape(MorningBriefDimensions.cornerLarge))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text("♪", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(
            state.episode?.title ?: "还没有播放内容",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = MorningBriefFontWeights.bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            state.episode?.channelId.orEmpty().ifBlank { "选择一期节目开始播放" },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.usingOffline) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
                modifier = Modifier.testTag("playerOfflineBadge"),
            ) {
                Text(
                    "已下载版本 · 离线播放",
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.md, vertical = MorningBriefSpacing.xs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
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
            Text(formatTime(dragPosition.toLong()), style = MaterialTheme.typography.labelMedium)
            Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = controller::previous, modifier = Modifier.testTag("playerPrevious")) {
                Text("上一首", fontWeight = MorningBriefFontWeights.semiBold)
            }
            Button(
                onClick = controller::toggle,
                modifier = Modifier
                    .size(MorningBriefDimensions.playButton)
                    .testTag("playerToggle"),
                shape = RoundedCornerShape(MorningBriefDimensions.cornerPill),
                contentPadding = PaddingValues(),
            ) {
                Text(
                    if (state.isPlaying) "暂停" else "播放",
                    fontWeight = MorningBriefFontWeights.bold,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            TextButton(onClick = controller::next, modifier = Modifier.testTag("playerNext")) {
                Text("下一首", fontWeight = MorningBriefFontWeights.semiBold)
            }
        }
        if (state.isBuffering) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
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
                        Button(
                            onClick = controller::retry,
                            modifier = Modifier.testTag("playerRetry"),
                        ) {
                            Text("重试")
                        }
                        OutlinedButton(
                            onClick = onOpenDownloads,
                            modifier = Modifier.testTag("playerOpenDownloads"),
                        ) {
                            Text("查看下载")
                        }
                    }
                }
            }
        }

        SettingCard(title = "倍速") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                speedOptions.forEach { speed ->
                    FilterChip(
                        selected = kotlin.math.abs(state.speed - speed) < 0.01f,
                        onClick = { controller.setSpeed(speed) },
                        label = { Text("${speed}x") },
                        modifier = Modifier.testTag("speed-${speed}"),
                    )
                }
            }
            Text(
                "当前 ${state.speed}x，扩展至 3.0x",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingCard(title = "睡眠定时") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                sleepOptions.forEach { minutes ->
                    FilterChip(
                        selected = sleepMinutes == minutes,
                        onClick = {
                            sleepMinutes = if (sleepMinutes == minutes) 0 else minutes
                        },
                        label = { Text("$minutes 分") },
                    )
                }
                FilterChip(
                    selected = sleepMinutes == 0,
                    onClick = { sleepMinutes = 0 },
                    label = { Text("关闭") },
                )
            }
            Text(
                if (sleepMinutes > 0) "剩余 ${formatTime(sleepRemainingMs.toLong())}" else "到点自动暂停",
                modifier = Modifier.testTag("playerSleepStatus"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(
            "上滑可收起播放器；队列支持拖拽排序与删除。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showQueue) {
        ModalBottomSheet(onDismissRequest = { showQueue = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(MorningBriefSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                Text("播放队列", style = MaterialTheme.typography.titleLarge, fontWeight = MorningBriefFontWeights.bold)
                Text(
                    "当前 ${state.queueIndex + 1}/${state.queueSize}；删除当前项会自动播下一首。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.queue.forEachIndexed { index, episode ->
                    val current = index == state.queueIndex
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.playAt(index); showQueue = false }
                            .testTag("queueItem-$index"),
                    ) {
                        Row(
                            modifier = Modifier.padding(MorningBriefSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (current) "▶" else "·", modifier = Modifier.width(MorningBriefDimensions.queueIndicator))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    formatTime(episode.durationMs),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = { controller.moveQueueItem(index, index - 1) },
                                enabled = index > 0,
                            ) { Text("上移") }
                            TextButton(
                                onClick = { controller.moveQueueItem(index, index + 1) },
                                enabled = index < state.queue.lastIndex,
                            ) { Text("下移") }
                            TextButton(onClick = { controller.removeQueueItem(episode.id) }) { Text("删除") }
                        }
                    }
                }
                TextButton(onClick = { showQueue = false }) { Text("关闭队列") }
            }
        }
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

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
}
