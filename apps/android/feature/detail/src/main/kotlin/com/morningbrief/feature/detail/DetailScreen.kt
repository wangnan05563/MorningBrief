package com.morningbrief.feature.detail

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import coil.compose.AsyncImage
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.DownloadManager
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefFontWeights
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.EpisodeSource
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DetailRoute(
    repository: ContentRepository,
    episodeId: String,
    downloadManager: DownloadManager,
    onBack: () -> Unit,
    onPlay: (Episode) -> Unit,
    onOpenComments: () -> Unit,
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
        onBack = onBack,
        onPlay = { episode -> onPlay(episode) },
        onOpenComments = onOpenComments,
        offline = offline,
        onToggleScript = viewModel::toggleScript,
        onToggleFavorite = viewModel::toggleFavorite,
        onDownload = { downloadManager.enqueue(episodeId) },
    )
}

@Composable
fun DetailScreen(
    state: DetailUiState,
    onBack: () -> Unit,
    onPlay: (Episode) -> Unit,
    onOpenComments: () -> Unit,
    onToggleScript: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
    offline: Boolean = false,
) {
    if (state.loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val episode = state.episode
    Column(modifier = Modifier.fillMaxSize()) {
        DetailTopBar(
            channelName = state.channel?.name ?: episode?.channelType?.label.orEmpty(),
            onBack = onBack,
        )
        if (offline) {
            MBOfflineBanner(
                message = "已下载节目仍可播放；新下载、评论和在线搜索暂不可用。",
                modifier = Modifier.padding(bottom = MorningBriefSpacing.sm),
            )
        }
        if (episode == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("节目不存在或已下线", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            DetailContent(
                episode = episode,
                channelName = state.channel?.name.orEmpty(),
                favorite = state.favorite,
                downloadState = state.downloadState,
                downloadError = state.downloadError,
                scriptExpanded = state.scriptExpanded,
                offline = offline,
                onPlay = { onPlay(episode) },
                onOpenComments = onOpenComments,
                onToggleScript = onToggleScript,
                onToggleFavorite = onToggleFavorite,
                onDownload = onDownload,
            )
        }
    }
}

@Composable
private fun DetailTopBar(channelName: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.sm, vertical = MorningBriefSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) { Text("← 返回") }
        Spacer(Modifier.weight(1f))
        Text(
            text = channelName,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(MorningBriefSpacing.md))
    }
}

@Composable
private fun DetailContent(
    episode: Episode,
    channelName: String,
    favorite: Boolean,
    downloadState: String?,
    downloadError: String?,
    scriptExpanded: Boolean,
    offline: Boolean,
    onPlay: () -> Unit,
    onOpenComments: () -> Unit,
    onToggleScript: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        DetailHero(episode = episode, channelName = channelName)
        DetailActions(
            favorite = favorite,
            downloadState = downloadState,
            downloadError = downloadError,
            offline = offline,
            onPlay = onPlay,
            onToggleFavorite = onToggleFavorite,
            onDownload = onDownload,
        )
        AiNotice(episode = episode)
        DescriptionCard(description = episode.description)
        ScriptCard(episode = episode, expanded = scriptExpanded, onToggle = onToggleScript)
        if (episode.sources.isNotEmpty()) {
            SourceSection(sources = episode.sources)
        }
        CommentSection(count = episode.commentCount, offline = offline, onOpen = onOpenComments)
    }
}

@Composable
private fun DetailHero(episode: Episode, channelName: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(MorningBriefDimensions.detailHeroHeight)
            .padding(horizontal = MorningBriefSpacing.lg)
            .clip(RoundedCornerShape(MorningBriefDimensions.cornerLarge)),
    ) {
        if (!episode.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = episode.coverUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(MorningBriefDimensions.detailBlur),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.primary,
                            ),
                        ),
                    )
                    .blur(MorningBriefDimensions.detailBlur),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = 0.18f),
                            MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                        ),
                    ),
                ),
        )
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(MorningBriefSpacing.lg),
            verticalAlignment = Alignment.Bottom,
        ) {
            EpisodeCover(episode = episode, channelName = channelName)
            Spacer(Modifier.width(MorningBriefSpacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = MorningBriefFontWeights.bold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(MorningBriefSpacing.xs))
                Text(
                    text = "${formatDate(episode.date)} · ${formatDuration(episode.durationMs)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(MorningBriefSpacing.xs))
                Text(
                    text = buildString {
                        if (episode.aiGenerated) append("AI 生成")
                        if (episode.sources.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append("来源 ${episode.sources.size}")
                        }
                    }.ifBlank { channelName },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun EpisodeCover(episode: Episode, channelName: String) {
    Box(
        modifier = Modifier
            .size(MorningBriefDimensions.detailCover)
            .clip(RoundedCornerShape(MorningBriefDimensions.corner))
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (!episode.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = episode.coverUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = channelName.take(1).ifBlank { "M" },
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun DetailActions(
    favorite: Boolean,
    downloadState: String?,
    downloadError: String?,
    offline: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        Button(onClick = onPlay, modifier = Modifier.fillMaxWidth()) {
            Text("▶ 播放")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            OutlinedButton(onClick = onToggleFavorite, modifier = Modifier.weight(1f)) {
                Text(if (favorite) "★ 已收藏" else "☆ 收藏")
            }
            if (!offline || downloadState != null) {
                OutlinedButton(
                    onClick = onDownload,
                    enabled = !offline && (downloadState == null || downloadState == "FAILED"),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(downloadLabel(downloadState, offline))
                }
            }
        }
        if (offline && downloadState == null) {
            Text(
                text = "离线状态，无法发起新下载；已下载节目仍可播放。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("detail-offline-hint"),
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
private fun AiNotice(episode: Episode) {
    if (!episode.aiGenerated) return
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg)
            .testTag("detail-ai-tip"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text(
                text = "AI 提示",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = MorningBriefFontWeights.semiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = episode.aiDisclaimer ?: "本节目由 AI 生成，仅供参考；重要信息请核对原始来源。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun DescriptionCard(description: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text("节目简介", style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
            Text(
                text = description.ifBlank { "本期暂无节目简介。" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScriptCard(episode: Episode, expanded: Boolean, onToggle: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("节目文稿", style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
                Spacer(Modifier.weight(1f))
                if (episode.script.isNotEmpty()) {
                    TextButton(
                        onClick = onToggle,
                        modifier = Modifier.testTag("detail-script-toggle"),
                    ) {
                        Text(if (expanded) "收起文稿" else "查看完整文稿")
                    }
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (expanded) {
                episode.script.forEach { paragraph ->
                    Text(
                        text = paragraph,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = MaterialTheme.typography.bodyLarge.lineHeight,
                    )
                }
            } else {
                Text(
                    text = episode.script.first(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SourceSection(sources: List<EpisodeSource>) {
    val clipboard = LocalClipboardManager.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        Text(
            text = "来源",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = MorningBriefFontWeights.semiBold,
            modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = MorningBriefSpacing.lg),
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
        )
    }
}

@Composable
private fun CommentSection(count: Int, offline: Boolean, onOpen: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg)
            .heightIn(min = MorningBriefDimensions.coverSm),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
        ) {
            Text("评论 ($count)", style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
            Text(
                text = if (offline) "离线状态，评论暂不可用。" else if (count > 0) "查看全部 $count 条评论，可点赞或发布。" else "还没有评论，来听听第一期。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!offline) {
                TextButton(onClick = onOpen, modifier = Modifier.testTag("open-comments")) { Text("进入评论") }
            }
        }
    }
}

private fun downloadLabel(state: String?, offline: Boolean): String = when (state) {
    null -> if (offline) "离线不可下载" else "⬇ 下载"
    "QUEUED" -> "已加入下载"
    "DOWNLOADING" -> "下载中"
    "COMPLETED" -> "已下载"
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
