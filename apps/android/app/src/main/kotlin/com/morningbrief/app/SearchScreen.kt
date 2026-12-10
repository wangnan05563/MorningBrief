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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MorningBriefDimensions
import androidx.compose.ui.unit.dp

/** 搜索页状态：避免「还没搜」和「搜了但为空」共用空列表而闪错误文案。 */
private sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data object Empty : SearchUiState
    data class Results(val episodes: List<Episode>, val hasMore: Boolean) : SearchUiState
}

@Composable
fun SearchScreen(
    repository: ContentRepository,
    onOpenEpisode: (String) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val history by repository.searchHistory().collectAsStateWithLifecycle(initialValue = emptyList())
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<ChannelType?>(null) }
    var state by remember { mutableStateOf<SearchUiState>(SearchUiState.Idle) }
    var loadingMore by remember { mutableStateOf(false) }

    LaunchedEffect(query, filter) {
        loadingMore = false
        val keyword = query.trim()
        if (keyword.isEmpty()) {
            state = SearchUiState.Idle
            return@LaunchedEffect
        }
        state = SearchUiState.Loading
        // 1 字符起搜；300ms 防抖避免每个按键都打一次 FTS。
        delay(SEARCH_DEBOUNCE_MS)
        val page = repository.searchEpisodes(keyword, filter, SEARCH_PAGE_SIZE, 0)
        state = if (page.episodes.isEmpty()) {
            SearchUiState.Empty
        } else {
            SearchUiState.Results(page.episodes, page.hasMore)
        }
        repository.recordSearch(keyword)
    }

    fun loadMore() {
        val current = state as? SearchUiState.Results ?: return
        if (!current.hasMore || loadingMore) return
        val keyword = query.trim()
        val channelType = filter
        loadingMore = true
        scope.launch {
            val page = repository.searchEpisodes(
                keyword = keyword,
                channelType = channelType,
                limit = SEARCH_PAGE_SIZE,
                offset = current.episodes.size,
            )
            if (query.trim() == keyword && filter == channelType) {
                state = SearchUiState.Results(
                    episodes = (current.episodes + page.episodes).distinctBy { it.id },
                    hasMore = page.hasMore,
                )
            }
            loadingMore = false
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("search-screen"),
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
                Text("搜索", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefSpacing.lg)
                    .testTag("search-input"),
                singleLine = true,
                placeholder = { Text("搜索节目标题、简介或文稿（1 字符起）") },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        MBIconAction(
                            icon = MBIcon.Close,
                            contentDescription = "清空搜索词",
                            onClick = { query = "" },
                            buttonSize = 40.dp,
                            iconSize = MorningBriefDimensions.iconLg20,
                        )
                    }
                },
            )
        }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = MorningBriefSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                item {
                    FilterChip(
                        selected = filter == null,
                        onClick = { filter = null },
                        label = { Text("全部") },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
                items(ChannelType.entries.filter { it != ChannelType.UNKNOWN }) { type ->
                    FilterChip(
                        selected = filter == type,
                        onClick = { filter = type },
                        label = { Text(type.label()) },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    )
                }
            }
        }
        if (query.isBlank()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MorningBriefSpacing.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "最近搜索",
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (history.isNotEmpty()) {
                        MBIconAction(
                            icon = MBIcon.Delete,
                            contentDescription = "清空历史",
                            onClick = { scope.launch { repository.clearSearchHistory() } },
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (history.isEmpty()) {
                item {
                    Text(
                        "暂无搜索历史。输入 1 个字符即可搜索本地缓存，防抖 300ms。",
                        modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(history, key = { "history-$it" }) { keyword ->
                    TextButton(
                        onClick = { query = keyword },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MorningBriefSpacing.md)
                            .minimumInteractiveComponentSize(),
                    ) {
                        Text(keyword)
                    }
                }
            }
        } else {
            when (val current = state) {
                SearchUiState.Idle, SearchUiState.Loading -> item {
                    Text(
                        "正在搜索本地缓存…",
                        modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SearchUiState.Empty -> item {
                    Text(
                        "没有匹配的节目。可尝试更短的关键词或切换类型。",
                        modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is SearchUiState.Results -> {
                    item {
                        Text(
                            "找到 ${current.episodes.size} 条" +
                                if (current.hasMore) "（还有更多）" else "" +
                                " · ${if (filter == null) "全部类型" else filter?.label()}",
                            modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(current.episodes, key = { "result-${it.id}" }) { episode ->
                        SearchResultRow(episode = episode, onClick = { onOpenEpisode(episode.id) })
                    }
                    if (current.hasMore) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = MorningBriefSpacing.lg),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                MBIconAction(
                                    icon = MBIcon.ArrowDown,
                                    contentDescription = if (loadingMore) "加载中…" else "加载更多（每页 $SEARCH_PAGE_SIZE 条）",
                                    onClick = ::loadMore,
                                    enabled = !loadingMore,
                                    tint = MaterialTheme.colorScheme.primary,
                                    testTagName = "search-load-more",
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                "搜索优先使用 FTS5 前缀索引，未命中时回退本地 LIKE；1 字符起搜，防抖 300ms。",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val SEARCH_PAGE_SIZE = 20
private const val SEARCH_DEBOUNCE_MS = 300L

@Composable
private fun SearchResultRow(episode: Episode, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefSpacing.lg)
            .clickable(onClick = onClick)
            .testTag("search-result-${episode.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
            Text(
                episode.title,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${episode.channelType.label()} · ${episode.date}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                episode.description,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun ChannelType.label(): String = when (this) {
    ChannelType.NEWS -> "新闻"
    ChannelType.AUDIOBOOK -> "听书"
    ChannelType.COURSE -> "课程"
    else -> name
}
