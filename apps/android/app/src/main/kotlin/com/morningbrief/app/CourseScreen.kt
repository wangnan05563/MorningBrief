package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.DownloadManager
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon

@Composable
fun CourseScreen(
    repository: ContentRepository,
    downloadManager: DownloadManager,
    onBack: () -> Unit,
    onOpenEpisode: (String) -> Unit,
    offline: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val channels by repository.channels().collectAsStateWithLifecycle(initialValue = emptyList())
    val episodes by repository.episodes().collectAsStateWithLifecycle(initialValue = emptyList())
    val progress by repository.progress().collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by repository.downloads().collectAsStateWithLifecycle(initialValue = emptyList())
    val courseChannels = remember(channels) {
        channels.filter { it.type == ChannelType.COURSE || it.type == ChannelType.AUDIOBOOK }
    }
    var selectedId by remember { mutableStateOf<String?>(null) }
    val selected = courseChannels.firstOrNull { it.id == (selectedId ?: courseChannels.firstOrNull()?.id) }
    val chapters = remember(episodes, selected) {
        selected?.let { channel -> episodes.filter { it.channelId == channel.id } }.orEmpty()
    }
    val completed = chapters.count { chapter -> progress.firstOrNull { it.episodeId == chapter.id }?.completed == true }
    val downloaded = chapters.count { chapter -> downloads.firstOrNull { it.episodeId == chapter.id }?.state == "COMPLETED" }
    val completion = if (chapters.isEmpty()) 0f else completed.toFloat() / chapters.size

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("course-screen"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MBIconAction(
                    icon = MBIcon.Back,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Text("课程与有声书", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (offline) {
            item { MBOfflineBanner(message = "已下载章节仍可播放；批量下载和在线章节暂不可用。") }
        }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = MorningBriefSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                items(courseChannels, key = { it.id }) { channel ->
                    FilterChip(
                        selected = selected?.id == channel.id,
                        onClick = { selectedId = channel.id },
                        label = { Text(channel.name) },
                    )
                }
            }
        }
        if (selected == null) {
            item {
                Text(
                    "当前没有课程或有声书频道。等待内容同步后再试。",
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            item {
                CourseHeader(
                    channel = selected,
                    chapterCount = chapters.size,
                    completed = completed,
                    downloaded = downloaded,
                    completion = completion,
                    offline = offline,
                    onSubscribe = { subscribed ->
                        scope.launch { repository.setChannelSubscribed(selected.id, subscribed) }
                    },
                    onDownloadAll = {
                        downloadManager.enqueueAll(chapters.map(Episode::id))
                    },
                    onPauseAll = {
                        chapters.forEach { downloadManager.pause(it.id) }
                    },
                )
            }
            items(chapters, key = Episode::id) { chapter ->
                val itemProgress = progress.firstOrNull { it.episodeId == chapter.id }
                val download = downloads.firstOrNull { it.episodeId == chapter.id }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MorningBriefSpacing.lg)
                        .testTag("chapter-${chapter.id}"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Row(
                        modifier = Modifier.padding(MorningBriefSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(chapter.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                when {
                                    itemProgress?.completed == true -> "✓ 已学完"
                                    (itemProgress?.positionMs ?: 0L) > 0L -> "进行中 ${formatCourseTime(itemProgress?.positionMs ?: 0L)} / ${formatCourseTime(chapter.durationMs)}"
                                    else -> "未开始 · ${formatCourseTime(chapter.durationMs)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                downloadStatus(download?.state, download?.bytes ?: 0L, download?.error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            MBIconAction(
                                icon = MBIcon.Reader,
                                contentDescription = "打开章节",
                                onClick = { onOpenEpisode(chapter.id) },
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            if (!offline) {
                                MBIconAction(
                                    icon = if (downloadManager.isActive(chapter.id)) MBIcon.Pause else MBIcon.Download,
                                    contentDescription = if (downloadManager.isActive(chapter.id)) "暂停下载" else "下载",
                                    onClick = {
                                        if (downloadManager.isActive(chapter.id)) {
                                            downloadManager.pause(chapter.id)
                                        } else {
                                            downloadManager.enqueue(chapter.id)
                                        }
                                    },
                                    testTagName = "chapter-download-${chapter.id}",
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                "完成度按已学完章节/总章节计算；批量下载逐集入队，暂停后再次下载走 Range 续传。自动下载新节目由 T06376 实现。",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CourseHeader(
    channel: Channel,
    chapterCount: Int,
    completed: Int,
    downloaded: Int,
    completion: Float,
    offline: Boolean,
    onSubscribe: (Boolean) -> Unit,
    onDownloadAll: () -> Unit,
    onPauseAll: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(modifier = Modifier.padding(MorningBriefSpacing.md), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(channel.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${channel.description.ifBlank { "系统课程" }}", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = channel.subscribed, onCheckedChange = onSubscribe)
            }
            Text("完成度 ${(completion * 100).toInt()}% · $completed/$chapterCount 章 · 已下载 $downloaded 章")
            LinearProgressIndicator(progress = { completion }, modifier = Modifier.fillMaxWidth())
            if (!offline) {
                Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    MBIconAction(
                        icon = MBIcon.Download,
                        contentDescription = "整课批量下载",
                        onClick = onDownloadAll,
                        style = MBIconActionStyle.Pill,
                        modifier = Modifier.weight(1f),
                        testTagName = "course-download-all",
                    )
                    MBIconAction(
                        icon = MBIcon.Pause,
                        contentDescription = "暂停全部",
                        onClick = onPauseAll,
                        style = MBIconActionStyle.Soft,
                        modifier = Modifier.weight(1f),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        testTagName = "course-pause-all",
                    )
                }
            } else {
                Text(
                    "离线模式：仅可播放已下载章节。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun downloadStatus(state: String?, bytes: Long, error: String? = null): String = when (state) {
    "COMPLETED" -> "已下载 · 离线可听 ${formatBytes(bytes)}"
    "DOWNLOADING" -> "下载中 ${formatBytes(bytes)}"
    "QUEUED" -> "排队中"
    "PAUSED" -> "已暂停 ${formatBytes(bytes)}"
    "FAILED" -> error?.substringAfter('|')?.takeIf { it.isNotBlank() } ?: "下载失败，可重试"
    else -> "未下载"
}

private fun formatCourseTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
