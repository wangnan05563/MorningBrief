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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.DownloadManager
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Episode
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    kind: String,
    repository: ContentRepository,
    downloadManager: DownloadManager,
    onBack: () -> Unit,
    onOpenEpisode: (String) -> Unit,
    offline: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val episodes by repository.episodes().collectAsStateWithLifecycle(initialValue = emptyList())
    val channels by repository.channels().collectAsStateWithLifecycle(initialValue = emptyList())
    val favorites by repository.favoriteIds().collectAsStateWithLifecycle(initialValue = emptySet())
    val progress by repository.progress().collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by repository.downloads().collectAsStateWithLifecycle(initialValue = emptyList())

    val title = when (kind) {
        "favorites" -> "我的收藏"
        "downloads" -> "下载管理"
        else -> "最近收听"
    }
    val list: List<Episode> = when (kind) {
        "favorites" -> episodes.filter { it.id in favorites }
        "downloads" -> episodes.filter { episode -> downloads.any { it.episodeId == episode.id } }
        else -> progress.sortedByDescending { it.updatedAt }.mapNotNull { item ->
            episodes.firstOrNull { it.id == item.episodeId }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("library-$kind"),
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
                TextButton(onClick = onBack) { Text("返回") }
                Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (offline) {
            item { MBOfflineBanner() }
        }
        if (list.isEmpty()) {
            item {
                Text(
                    when (kind) {
                        "downloads" -> "还没有下载内容。到节目详情页点「下载」后，完成态会出现在这里。"
                        "favorites" -> "还没有收藏。打开节目详情，点「收藏」即可。"
                        else -> "还没有收听记录。播放任意节目后会按最近更新时间排序。"
                    },
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(list, key = Episode::id) { episode ->
                val download = downloads.firstOrNull { it.episodeId == episode.id }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MorningBriefSpacing.lg)
                        .clickable { onOpenEpisode(episode.id) }
                        .testTag("library-item-${episode.id}"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
                        Text(episode.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            buildString {
                                append(channels.firstOrNull { it.id == episode.channelId }?.name ?: episode.channelId)
                                if (kind == "downloads" && download != null) {
                                    append(" · ")
                                    append(downloadStateLabel(download.state, offline))
                                    append(" · ")
                                    append(formatBytes(download.bytes))
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (kind == "downloads" && download != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                                TextButton(onClick = { onOpenEpisode(episode.id) }) { Text("详情") }
                                if (download.state == "FAILED" && !offline) {
                                    TextButton(
                                        onClick = { scope.launch { downloadManager.enqueue(episode.id) } },
                                        modifier = Modifier.testTag("retry-download-${episode.id}"),
                                    ) { Text("重试下载") }
                                }
                                TextButton(
                                    onClick = { scope.launch { downloadManager.delete(episode.id) } },
                                    modifier = Modifier.testTag("delete-download-${episode.id}"),
                                ) { Text("删除文件") }
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                text = when (kind) {
                    "downloads" -> "下载文件存放在 app 私有目录；删除会同时清理 Room 索引。暂不支持批量删除。"
                    "favorites" -> "收藏按更新时间同步；离线也能查看已缓存详情。"
                    else -> "最近收听按进度更新时间排序；删除下载不会影响收听记录。"
                },
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun downloadStateLabel(state: String, offline: Boolean): String = when (state) {
    "COMPLETED" -> "已下载 · 离线可听"
    "DOWNLOADING" -> "下载中"
    "QUEUED" -> "排队中"
    "PAUSED" -> "已暂停"
    "FAILED" -> if (offline) "下载失败 · 联网后可重试" else "下载失败 · 可重试"
    else -> if (offline) "未下载 · 离线不可用" else "未下载"
}
