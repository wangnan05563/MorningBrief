package com.morningbrief.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBVector

/**
 * T06378 驾驶模式：整页只有大触控按钮与扁平队列，不弹二级窗口，避免驾驶中深层操作。
 */
@Composable
fun DriveScreen(
    state: PlaybackState,
    controller: PlayerController,
    onBack: () -> Unit,
) {
    val ratio = if (state.durationMs > 0) {
        (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("driveScreen")
            .background(MaterialTheme.colorScheme.background)
            .padding(MorningBriefSpacing.md),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("驾驶模式", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.weight(1f))
            MBIconAction(
                icon = MBIcon.Close,
                contentDescription = "退出驾驶模式",
                onClick = onBack,
            )
        }
        Text(
            state.episode?.title ?: "还没有播放内容",
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "队列 ${state.queueIndex + 1}/${state.queueSize.coerceAtLeast(1)} · " +
                "${formatDriveTime(state.positionMs)} / ${formatDriveTime(state.durationMs)}",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            DriveControlButton(
                icon = MBIcon.Previous,
                contentDescription = "上一首",
                modifier = Modifier.weight(1f).testTag("drivePrev"),
                onClick = controller::previous,
            )
            DriveControlButton(
                icon = if (state.isPlaying) MBIcon.Pause else MBIcon.Play,
                contentDescription = if (state.isPlaying) "暂停" else "播放",
                modifier = Modifier.weight(1.25f).testTag("drivePlay"),
                onClick = controller::toggle,
            )
            DriveControlButton(
                icon = MBIcon.Next,
                contentDescription = "下一首",
                modifier = Modifier.weight(1f).testTag("driveNext"),
                onClick = controller::next,
            )
        }
        Text("播放队列", style = MaterialTheme.typography.titleLarge)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            itemsIndexed(state.queue, key = { _, episode -> episode.id }) { index, episode ->
                val current = episode.id == state.episode?.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(MorningBriefDimensions.driveQueueRow)
                        .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                        .background(
                            if (current) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface,
                        )
                        .clickable { controller.playAt(index) }
                        .testTag("driveQueue-$index")
                        .padding(horizontal = MorningBriefSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.padding(end = MorningBriefSpacing.sm)) {
                        MBIconVector(
                            icon = if (current) MBIcon.Play else MBIcon.Headphones,
                            color = MaterialTheme.colorScheme.primary,
                            size = 20.dp,
                            contentDescription = if (current) "正在播放" else "待播",
                        )
                    }
                    Text(
                        episode.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        formatDriveTime(episode.durationMs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DriveControlButton(
    icon: MBVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    MBIconAction(
        icon = icon,
        contentDescription = contentDescription,
        onClick = onClick,
        style = MBIconActionStyle.Pill,
        modifier = modifier.height(MorningBriefDimensions.driveControl),
        pillHeight = MorningBriefDimensions.driveControl,
        pillMinWidth = 72.dp,
        iconSize = MorningBriefDimensions.iconLg,
    )
}

private fun formatDriveTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return "$minutes:${(seconds % 60).toString().padStart(2, '0')}"
}
