package com.morningbrief.feature.home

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import coil.compose.AsyncImage
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.designsystem.MorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefFontWeights
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.Episode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeRoute(
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onSearch: () -> Unit,
    onOpenEpisode: (String) -> Unit,
    onPlayEpisode: (Episode) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val viewModel: HomeViewModel = viewModel(
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                HomeViewModel(repository, settingsRepository) as T
        },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HomeScreen(
        state = state,
        guestMode = guestMode,
        onAcceptPrivacy = onAcceptPrivacy,
        onSelectFilter = viewModel::selectFilter,
        onSearch = onSearch,
        onOpenEpisode = onOpenEpisode,
        onPlayEpisode = onPlayEpisode,
        onOpenPlayer = onOpenPlayer,
    )
}

@Composable
fun HomeScreen(
    state: HomeUiState,
    guestMode: Boolean,
    onAcceptPrivacy: () -> Unit,
    onSelectFilter: (HomeFilter) -> Unit,
    onSearch: () -> Unit,
    onOpenEpisode: (String) -> Unit,
    onPlayEpisode: (Episode) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    if (state.loading) {
        HomeSkeleton()
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.lg),
    ) {
        item {
            HomeHeader(onSearch = onSearch)
        }
        if (guestMode) {
            item { GuestBanner(onAcceptPrivacy = onAcceptPrivacy) }
        }
        item {
            ChannelFilters(state = state, onSelectFilter = onSelectFilter)
        }
        if (state.preferredEmpty) {
            item { PreferredEmpty(onSeeAll = { onSelectFilter(HomeFilter.All) }) }
        } else if (!state.hasContent) {
            item { TodayEmpty(onOpenUpdates = { onSelectFilter(HomeFilter.All) }) }
        } else {
            state.hero?.let { hero ->
                item {
                    HeroCard(
                        episode = hero,
                        channelName = channelName(state.channels, hero.channelId),
                        onPlay = { onPlayEpisode(hero) },
                        onOpen = { onOpenEpisode(hero.id) },
                    )
                }
            }
            state.continueEpisode?.let { episode ->
                item {
                    ContinueCard(
                        episode = episode,
                        progressMs = state.continueProgress?.positionMs ?: 0L,
                        onPlay = { onPlayEpisode(episode) },
                        onOpenPlayer = onOpenPlayer,
                    )
                }
            }
            items(items = state.sections, key = { it.channel.id }) { section ->
                ChannelSectionBlock(
                    section = section,
                    onSeeAll = { onSelectFilter(HomeFilter.Channel(section.channel.id)) },
                    onOpenEpisode = onOpenEpisode,
                    onPlayEpisode = onPlayEpisode,
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(onSearch: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = LocalDate.now().format(
                    DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA),
                ),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = MorningBriefFontWeights.semiBold,
            )
            Text(
                text = "每天早上，听见世界",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onSearch) {
            Text("搜索")
        }
    }
}

@Composable
private fun GuestBanner(onAcceptPrivacy: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        colors = CardDefaults.cardColors(containerColor = MorningBriefColors.GuestBanner),
        shape = RoundedCornerShape(MorningBriefDimensions.cornerLarge),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Text("游客模式 · 仅本地内容", fontWeight = MorningBriefFontWeights.semiBold)
            Text(
                "尚未同意隐私政策，不会发起网络请求；本地缓存与已下载内容仍可播放。",
                style = MaterialTheme.typography.bodySmall,
                color = MorningBriefColors.Muted,
            )
            Button(onClick = onAcceptPrivacy) {
                Text("同意隐私政策并启用网络")
            }
        }
    }
}

@Composable
private fun ChannelFilters(state: HomeUiState, onSelectFilter: (HomeFilter) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = MorningBriefSpacing.lg),
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
    ) {
        item {
            FilterChip(
                selected = state.filter == HomeFilter.All,
                onClick = { onSelectFilter(HomeFilter.All) },
                label = { Text("全部") },
            )
        }
        item {
            FilterChip(
                selected = state.filter == HomeFilter.Preferred,
                onClick = { onSelectFilter(HomeFilter.Preferred) },
                label = { Text("我的偏爱") },
            )
        }
        items(items = state.channels, key = { it.id }) { channel ->
            FilterChip(
                selected = state.filter == HomeFilter.Channel(channel.id),
                onClick = { onSelectFilter(HomeFilter.Channel(channel.id)) },
                label = { Text(channel.name) },
            )
        }
    }
}

@Composable
private fun HeroCard(
    episode: Episode,
    channelName: String,
    onPlay: () -> Unit,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        onClick = onOpen,
        shape = RoundedCornerShape(MorningBriefDimensions.cornerLarge),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(MorningBriefDimensions.heroHeight)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.primary,
                        ),
                    ),
                ),
        ) {
            if (!episode.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = episode.coverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(MorningBriefSpacing.lg),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "今日节目",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = episode.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = MorningBriefFontWeights.bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(MorningBriefSpacing.xs))
                        Text(
                            text = "$channelName · ${formatDuration(episode.durationMs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    TextButtonForPlay(onPlay = onPlay, light = true)
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(
    episode: Episode,
    progressMs: Long,
    onPlay: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val ratio = if (episode.durationMs > 0) (progressMs.toFloat() / episode.durationMs).coerceIn(0f, 1f) else 0f
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        onClick = onOpenPlayer,
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
            Text("继续收听", style = MaterialTheme.typography.labelLarge, color = MorningBriefColors.BrandBlue)
            Spacer(Modifier.height(MorningBriefSpacing.xs))
            Text(episode.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = MorningBriefFontWeights.semiBold)
            Spacer(Modifier.height(MorningBriefSpacing.sm))
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.progressHeight),
            )
            Spacer(Modifier.height(MorningBriefSpacing.xs))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "${formatDuration(progressMs)} / ${formatDuration(episode.durationMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onPlay) { Text("继续播放") }
            }
        }
    }
}

@Composable
private fun ChannelSectionBlock(
    section: ChannelSection,
    onSeeAll: () -> Unit,
    onOpenEpisode: (String) -> Unit,
    onPlayEpisode: (Episode) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MorningBriefSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(section.channel.name, style = MaterialTheme.typography.titleMedium, fontWeight = MorningBriefFontWeights.semiBold)
            Spacer(Modifier.weight(1f))
            if (section.total > section.episodes.size) {
                TextButton(onClick = onSeeAll) { Text("查看全部") }
            }
        }
        section.episodes.forEach { episode ->
            EpisodeRow(
                episode = episode,
                channelName = section.channel.name,
                onClick = { onOpenEpisode(episode.id) },
                onPlay = { onPlayEpisode(episode) },
            )
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: Episode,
    channelName: String,
    onClick: () -> Unit,
    onPlay: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EpisodeCover(episode = episode, channelName = channelName)
        Spacer(Modifier.width(MorningBriefSpacing.md))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                episode.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = MorningBriefFontWeights.medium,
            )
            Spacer(Modifier.height(MorningBriefSpacing.xs))
            Text(
                "${formatDate(episode.date)} · ${formatDuration(episode.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onPlay) {
            Text("▶", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun EpisodeCover(episode: Episode, channelName: String) {
    Box(
        modifier = Modifier
            .size(MorningBriefDimensions.coverSm)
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
                channelName.take(1),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun TextButtonForPlay(onPlay: () -> Unit, light: Boolean) {
    val container = if (light) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
    val content = if (light) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
    Box(
        modifier = Modifier
            .size(MorningBriefDimensions.playButton)
            .clip(RoundedCornerShape(MorningBriefDimensions.cornerPill))
            .background(container)
            .clickable(onClick = onPlay),
        contentAlignment = Alignment.Center,
    ) {
        Text("▶", style = MaterialTheme.typography.headlineSmall, color = content)
    }
}

@Composable
private fun PreferredEmpty(onSeeAll: () -> Unit) {
    EmptyCard(
        title = "还没有偏爱频道",
        body = "在「我的」里选择常听的频道，首页就会只看这些内容。",
        action = "先看全部",
        onAction = onSeeAll,
    )
}

@Composable
private fun TodayEmpty(onOpenUpdates: () -> Unit) {
    EmptyCard(
        title = "今日节目尚未发布",
        body = "先听听往期内容，或到「更新」查看历史节目。",
        action = "查看更新",
        onAction = onOpenUpdates,
    )
}

@Composable
private fun EmptyCard(title: String, body: String, action: String, onAction: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(MorningBriefDimensions.cornerLarge),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = MorningBriefFontWeights.semiBold)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun HomeSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        CircularProgressIndicator()
        repeat(3) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MorningBriefDimensions.coverSm)
                    .clip(RoundedCornerShape(MorningBriefDimensions.corner))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
        }
    }
}

private fun channelName(channels: List<Channel>, id: String): String =
    channels.firstOrNull { it.id == id }?.name ?: "MorningBrief"

private fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    return if (minutes >= 60) "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:00"
    else "${minutes}:${(seconds % 60).toString().padStart(2, '0')}"
}

private fun formatDate(date: String): String = date.takeLast(5).replace('-', '/')
