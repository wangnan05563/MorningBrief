package com.morningbrief.app

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress

private data class UpdateFilter(val label: String, val type: ChannelType?)

private val updateFilters = listOf(
    UpdateFilter("全部", null),
    UpdateFilter("新闻", ChannelType.NEWS),
    UpdateFilter("听书", ChannelType.AUDIOBOOK),
    UpdateFilter("课程", ChannelType.COURSE),
)

@Composable
fun UpdatesScreen(
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
    onOpenEpisode: (String) -> Unit,
    onPlayEpisode: (Episode) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val episodes by repository.episodes().collectAsStateWithLifecycle(initialValue = emptyList())
    val channels by repository.channels().collectAsStateWithLifecycle(initialValue = emptyList())
    val progress by repository.progress().collectAsStateWithLifecycle(initialValue = emptyList())
    val queue by repository.queueIds().collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    var filter by remember { mutableStateOf(updateFilters.first()) }
    var visible by remember(filter) { mutableIntStateOf(PAGE_SIZE) }
    val progressMap = remember(progress) { progress.associateBy(PlayProgress::episodeId) }
    val filtered = remember(episodes, filter) {
        episodes.filter { filter.type == null || it.channelType == filter.type }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("updates-screen"),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text("更新", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "全部频道的最近节目 · 队列 ${queue.size} 期",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (queue.isNotEmpty()) {
                    TextButton(onClick = onOpenPlayer) { Text("查看队列") }
                }
            }
        }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = MorningBriefSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                items(updateFilters) { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        label = { Text(item.label) },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
            }
        }
        if (filtered.isEmpty()) {
            item {
                Text(
                    "这个频道还没有缓存节目。联网后会自动刷新。",
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(filtered.take(visible), key = Episode::id) { episode ->
                EpisodeFeedRow(
                    episode = episode,
                    channelName = channels.firstOrNull { it.id == episode.channelId }?.name.orEmpty(),
                    progress = progressMap[episode.id],
                    onOpen = { onOpenEpisode(episode.id) },
                    onPlay = { onPlayEpisode(episode) },
                )
            }
            if (visible < filtered.size) {
                item {
                    Button(
                        onClick = { visible += PAGE_SIZE },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MorningBriefSpacing.lg)
                            .testTag("updates-load-more"),
                    ) {
                        Text("加载更多（剩余 ${filtered.size - visible}）")
                    }
                }
            }
        }
        item {
            Text(
                text = if (settings?.lastSyncAt?.let { it > 0 } == true) {
                    "本地缓存 · 下拉刷新由真实网络接入后替换为接口刷新"
                } else {
                    "本地缓存 · 首屏 $PAGE_SIZE 条，搜索 1 字符起防抖 300ms"
                },
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EpisodeFeedRow(
    episode: Episode,
    channelName: String,
    progress: PlayProgress?,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg)
            .clickable(onClick = onOpen)
            .testTag("feed-${episode.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    episode.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${channelName.ifBlank { episode.channelId }} · ${episode.date} · ${formatDuration(episode.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    when {
                        progress?.completed == true -> "✓ 已听完"
                        (progress?.positionMs ?: 0L) > 0L -> "已听 ${formatDuration(progress?.positionMs ?: 0L)}"
                        else -> "未播放"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (progress != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onPlay,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Text("播放")
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "${totalSeconds / 60}:${(totalSeconds % 60).toString().padStart(2, '0')}"
}

private const val PAGE_SIZE = 20
