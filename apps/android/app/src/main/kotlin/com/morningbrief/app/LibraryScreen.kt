package com.morningbrief.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.DownloadManager
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBChip
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.DownloadedEpisode
import com.morningbrief.core.model.Episode
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon

private const val DEFAULT_DOWNLOAD_QUOTA_BYTES = 2L * 1024 * 1024 * 1024
private val DOWNLOAD_QUOTA_OPTIONS = listOf(
    1L * 1024 * 1024 * 1024,
    2L * 1024 * 1024 * 1024,
    5L * 1024 * 1024 * 1024,
)

@Composable
fun LibraryScreen(
    kind: String,
    repository: ContentRepository,
    downloadManager: DownloadManager,
    settingsRepository: SettingsRepository,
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
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val quotaBytes = settings?.downloadLimitBytes ?: DEFAULT_DOWNLOAD_QUOTA_BYTES

    val title = when (kind) {
        "favorites" -> "我的收藏"
        "downloads" -> "下载管理"
        else -> "最近收听"
    }
    val list: List<Episode> = when (kind) {
        "favorites" -> episodes.filter { it.id in favorites }
        // downloads() 已按 updatedAt 倒序，按记录顺序映射，避免列表被节目原始顺序打散。
        "downloads" -> downloads.mapNotNull { record ->
            episodes.firstOrNull { it.id == record.episodeId }
        }
        else -> progress.sortedByDescending { it.updatedAt }.mapNotNull { item ->
            episodes.firstOrNull { it.id == item.episodeId }
        }
    }
    val usedBytes = downloads.sumOf { it.bytes }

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
                MBIconAction(
                    icon = MBIcon.Back,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        if (offline) {
            item { MBOfflineBanner() }
        }
        if (kind == "downloads") {
            item {
                DownloadStorageCard(
                    usedBytes = usedBytes,
                    quotaBytes = quotaBytes,
                    completedCount = downloads.count { it.state == "COMPLETED" },
                    onSelectQuota = { bytes ->
                        scope.launch { settingsRepository.setDownloadLimitBytes(bytes) }
                    },
                )
            }
        }
        if (list.isEmpty()) {
            item {
                Text(
                    when (kind) {
                        "downloads" -> "还没有下载内容。到节目详情页点「下载」后，排队、下载、失败和完成状态都会显示在这里。"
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
                    Column(
                        modifier = Modifier.padding(MorningBriefSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
                    ) {
                        Text(episode.title, fontWeight = FontWeight.SemiBold)
                        Text(
                            channels.firstOrNull { it.id == episode.channelId }?.name ?: episode.channelId,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (kind == "downloads" && download != null) {
                            Text(
                                text = downloadSummary(download, offline),
                                style = MaterialTheme.typography.bodySmall,
                                color = when (download.state) {
                                    "FAILED" -> MaterialTheme.colorScheme.error
                                    "COMPLETED" -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.testTag("download-state-${episode.id}"),
                            )
                            if (download.totalBytes > 0 &&
                                (download.state == "DOWNLOADING" || download.state == "PAUSED")
                            ) {
                                val ratio = (download.bytes.toFloat() / download.totalBytes.toFloat())
                                    .coerceIn(0f, 1f)
                                LinearProgressIndicator(
                                    progress = { ratio },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .testTag("download-progress-${episode.id}"),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                )
                            }
                            downloadErrorText(download.error)?.let { reason ->
                                Text(
                                    text = "原因：$reason",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.testTag("download-error-${episode.id}"),
                                )
                            }
                        }
                        if (kind == "downloads" && download != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
                                MBIconAction(
                                    icon = MBIcon.Reader,
                                    contentDescription = "详情",
                                    onClick = { onOpenEpisode(episode.id) },
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                if (download.state == "FAILED" && !offline) {
                                    MBIconAction(
                                        icon = MBIcon.Refresh,
                                        contentDescription = "重试下载",
                                        onClick = { scope.launch { downloadManager.enqueue(episode.id) } },
                                        testTagName = "retry-download-${episode.id}",
                                    )
                                }
                                if (download.state == "PAUSED" && !offline) {
                                    MBIconAction(
                                        icon = MBIcon.Download,
                                        contentDescription = "继续下载",
                                        onClick = { scope.launch { downloadManager.enqueue(episode.id) } },
                                        testTagName = "resume-download-${episode.id}",
                                    )
                                }
                                MBIconAction(
                                    icon = MBIcon.Delete,
                                    contentDescription = deleteDownloadLabel(download.state),
                                    onClick = { scope.launch { downloadManager.delete(episode.id) } },
                                    style = MBIconActionStyle.Danger,
                                    testTagName = "delete-download-${episode.id}",
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                text = when (kind) {
                    "downloads" -> "下载文件存放在 app 私有目录；删除会同时清理 Room 索引。配额上限在列表顶部调整。"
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

@Composable
private fun DownloadStorageCard(
    usedBytes: Long,
    quotaBytes: Long,
    completedCount: Int,
    onSelectQuota: (Long) -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val ratio = if (quotaBytes > 0L) (usedBytes.toFloat() / quotaBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val remaining = (quotaBytes - usedBytes).coerceAtLeast(0L)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg)
            .testTag("download-storage"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "存储占用",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "已下载 $completedCount 期",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
            }
            Text(
                "已用 ${formatBytes(usedBytes)} / 配额 ${formatBytes(quotaBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("download-storage-used"),
            )
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = colors.brand,
                trackColor = colors.divider,
            )
            Text(
                "音频 ${formatBytes(usedBytes)} · 剩余 ${formatBytes(remaining)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "配额上限",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                DOWNLOAD_QUOTA_OPTIONS.forEach { option ->
                    MBChip(
                        label = quotaShortLabel(option),
                        selected = quotaBytes == option,
                        onClick = { onSelectQuota(option) },
                        modifier = Modifier.testTag(
                            "download-quota-" + quotaShortLabel(option).replace(" ", "").lowercase(),
                        ),
                    )
                }
            }
        }
    }
}

private fun downloadSummary(download: DownloadedEpisode, offline: Boolean): String {
    val progress = formatDownloadProgress(download)
    return when (download.state) {
        "COMPLETED" -> "已下载 · 离线可听 · ${formatBytes(download.bytes)}"
        "DOWNLOADING" -> "下载中 · $progress"
        "QUEUED" -> "排队中 · 待开始"
        "PAUSED" -> if (download.totalBytes > 0L) "已暂停 · $progress" else "已暂停 · 等待继续"
        "FAILED" -> if (offline) "下载失败 · 联网后可重试" else "下载失败 · 可重试"
        else -> if (offline) "未下载 · 离线不可用" else "未下载"
    }
}

private fun formatDownloadProgress(download: DownloadedEpisode): String {
    val total = download.totalBytes
    val percent = if (total > 0L) {
        ((download.bytes * 100L) / total).coerceIn(0L, 100L)
    } else {
        null
    }
    return buildString {
        append(formatBytes(download.bytes))
        if (total > 0L) {
            append(" / ")
            append(formatBytes(total))
        }
        if (percent != null) {
            append(" · ")
            append(percent)
            append("%")
        }
    }
}

private fun downloadErrorText(error: String?): String? =
    error?.substringAfter('|')?.takeIf { it.isNotBlank() }

private fun quotaShortLabel(bytes: Long): String =
    "${bytes / (1024L * 1024 * 1024)} GB"

private fun deleteDownloadLabel(state: String): String = when (state) {
    "DOWNLOADING", "QUEUED" -> "取消下载"
    "FAILED" -> "删除记录"
    "COMPLETED" -> "删除文件"
    else -> "删除"
}
