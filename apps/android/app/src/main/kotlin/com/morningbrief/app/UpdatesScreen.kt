package com.morningbrief.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.ContentSyncResult
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBBrandMark
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBCoverArtwork
import com.morningbrief.core.designsystem.MBContentState
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MBOfflineBanner
import com.morningbrief.core.designsystem.MBProgressBar
import com.morningbrief.core.designsystem.MBToast
import com.morningbrief.core.designsystem.MBUpdateCard
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBVector

private const val CATEGORY_PREFERRED = "preferred"
private const val CATEGORY_ALL = "all"
private const val CATEGORY_CHANNEL = "channel:"
private const val UPDATE_PAGE_SIZE = 20

internal enum class UpdateView { Feed, History }

internal enum class UpdateSort { Latest, Earliest }

/** T07168：更新页首次无缓存时的同步状态，驱动加载/错误/离线三态。 */
private enum class UpdatesSyncStatus { Idle, Loading, Ready, Offline, Error }

/**
 * 频道更新的筛选、排序和滚动状态挂在外层，避免进入详情再返回时被重置；
 * 同一 MainScaffold 生命周期内切 Tab 也沿用上次的浏览位置。
 */
private object UpdatesScreenSessionState {
    val listState = LazyListState()
    val viewState = mutableStateOf(UpdateView.Feed)
    val sortState = mutableStateOf(UpdateSort.Latest)
    val categoryKeyState = mutableStateOf(CATEGORY_PREFERRED)
    val didAdjustDefaultCategoryState = mutableStateOf(false)
    val scrollToTopRequest = mutableStateOf(false)
}

@Stable
internal class UpdatesScreenState internal constructor() {
    internal val listState: LazyListState get() = UpdatesScreenSessionState.listState
    internal val viewState get() = UpdatesScreenSessionState.viewState
    internal val sortState get() = UpdatesScreenSessionState.sortState
    internal val categoryKeyState get() = UpdatesScreenSessionState.categoryKeyState
    internal val didAdjustDefaultCategoryState get() = UpdatesScreenSessionState.didAdjustDefaultCategoryState
    internal val scrollToTopRequest get() = UpdatesScreenSessionState.scrollToTopRequest

    /** 我的页「收听」：进入频道更新的收听记录。 */
    internal fun showHistory() {
        viewState.value = UpdateView.History
        categoryKeyState.value = CATEGORY_ALL
        didAdjustDefaultCategoryState.value = true
        scrollToTopRequest.value = true
    }

    /** 我的页「收藏」：进入频道更新的我的偏爱。 */
    internal fun showPreferredFeed() {
        viewState.value = UpdateView.Feed
        categoryKeyState.value = CATEGORY_PREFERRED
        // 用户是从我的页显式进入「我的偏爱」，即使偏爱为空也应保留空态，
        // 不能被首次进入频道更新的默认分类回退逻辑改成「全部」。
        didAdjustDefaultCategoryState.value = true
        scrollToTopRequest.value = true
    }

    /** 我的页「频道」：进入频道更新的全部。 */
    internal fun showAllFeed() {
        viewState.value = UpdateView.Feed
        categoryKeyState.value = CATEGORY_ALL
        didAdjustDefaultCategoryState.value = true
        scrollToTopRequest.value = true
    }
}

@Composable
internal fun rememberUpdatesScreenState(): UpdatesScreenState =
    remember { UpdatesScreenState() }

private data class UpdateCategory(
    val key: String,
    val label: String,
    val channelId: String? = null,
)

private data class UpdatesUiState(
    val episodes: List<Episode>,
    val channels: List<Channel>,
    val channelsById: Map<String, Channel>,
    val progress: Map<String, PlayProgress>,
    val preferredIds: Set<String>,
    val queueCount: Int,
)

/** 列表行展示数据在数据变化时一次算好，滚动首次组合新行不再重复解析日期/扫描频道/拼文案。 */
private data class UpdateRowUi(
    val episode: Episode,
    val meta: String,
    val baseStatus: String,
    val baseProgress: Float,
    val channelLabel: String,
    val channelIconUrl: String?,
)

@Composable
internal fun UpdatesScreen(
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
    screenState: UpdatesScreenState,
    onOpenEpisode: (String) -> Unit,
    onPlayEpisode: (Episode) -> Unit,
    onOpenPlayer: () -> Unit,
    onSearch: () -> Unit,
    onProfile: () -> Unit,
    currentEpisode: Episode? = null,
    currentPositionMs: Long = 0L,
    currentDurationMs: Long = 0L,
    currentIsPlaying: Boolean = false,
    offline: Boolean = false,
) {
    val episodes by repository.episodes().collectAsStateWithLifecycle(initialValue = emptyList())
    val channels by repository.channels().collectAsStateWithLifecycle(initialValue = emptyList())
    val progress by repository.progress().collectAsStateWithLifecycle(initialValue = emptyList())
    val queueIds by repository.queueIds().collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by repository.downloads().collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val downloadedIds = remember(downloads) {
        downloads.filter { it.state == "COMPLETED" }.map { it.episodeId }.toSet()
    }
    val colors = LocalMorningBriefColors.current
    val listState = screenState.listState
    val categoryListState = rememberLazyListState()

    var view by screenState.viewState
    var sort by screenState.sortState
    var categoryKey by screenState.categoryKeyState
    var didAdjustDefaultCategory by screenState.didAdjustDefaultCategoryState
    var filtersInitialized by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var syncStatus by remember { mutableStateOf(UpdatesSyncStatus.Idle) }
    var syncAttempt by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var syncFailure by remember { mutableStateOf<String?>(null) }

    // T07168：有缓存时也后台刷新，列表先展示 Room；无缓存才用全屏加载态。
    LaunchedEffect(syncAttempt) {
        val hadCache = episodes.isNotEmpty()
        if (!hadCache) syncStatus = UpdatesSyncStatus.Loading
        refreshing = true
        syncFailure = null
        val result = runCatching { repository.refreshFromRemote() }
        result.onFailure { if (it is CancellationException) throw it }
        val outcome = result.getOrNull()
        val nextStatus = when (outcome) {
            ContentSyncResult.OK, ContentSyncResult.PARTIAL -> UpdatesSyncStatus.Ready
            ContentSyncResult.OFFLINE -> UpdatesSyncStatus.Offline
            ContentSyncResult.ERROR -> UpdatesSyncStatus.Error
            null -> UpdatesSyncStatus.Error
        }
        refreshing = false
        if (hadCache) {
            syncStatus = UpdatesSyncStatus.Ready
            if (nextStatus != UpdatesSyncStatus.Ready) {
                syncFailure = when (nextStatus) {
                    UpdatesSyncStatus.Offline -> "网络不可用，当前展示本地缓存。"
                    else -> "同步失败，当前展示本地缓存；稍后可点「刷新」重试。"
                }
            }
        } else {
            syncStatus = nextStatus
        }
    }
    LaunchedEffect(episodes.isNotEmpty()) {
        // 同步结果先到、Room 后发时，有内容就退出全屏错误/加载态。
        if (episodes.isNotEmpty() && syncStatus != UpdatesSyncStatus.Ready) {
            syncStatus = UpdatesSyncStatus.Ready
        }
    }

    val preferredIds = settings?.preferredChannelIds.orEmpty()
    val progressMap = remember(progress) { progress.associateBy(PlayProgress::episodeId) }
    val state = remember(episodes, channels, progressMap, preferredIds, queueIds) {
        UpdatesUiState(
            episodes = episodes,
            channels = channels,
            channelsById = channels.associateBy(Channel::id),
            progress = progressMap,
            preferredIds = preferredIds,
            queueCount = queueIds.size,
        )
    }

    // 首次进入时保持 PRD「我的偏爱」默认；若用户尚未选择偏爱频道则回退到全部，避免首屏空白。
    LaunchedEffect(settings, preferredIds) {
        if (!didAdjustDefaultCategory && settings != null) {
            if (preferredIds.isEmpty() && categoryKey == CATEGORY_PREFERRED) {
                categoryKey = CATEGORY_ALL
            }
            didAdjustDefaultCategory = true
        }
    }

    LaunchedEffect(view, categoryKey, sort) {
        // 首次组合不打断已恢复的列表位置；只有用户真正改筛选后才回到顶部。
        if (filtersInitialized) {
            listState.scrollToItem(0)
        } else {
            filtersInitialized = true
        }
    }

    LaunchedEffect(screenState.scrollToTopRequest.value) {
        if (screenState.scrollToTopRequest.value) {
            listState.scrollToItem(0)
            screenState.scrollToTopRequest.value = false
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(1_800)
            notice = null
        }
    }

    val categories = remember(state.channels) {
        buildList {
            add(UpdateCategory(CATEGORY_PREFERRED, "我的偏爱"))
            add(UpdateCategory(CATEGORY_ALL, "全部"))
            state.channels.forEach { channel ->
                add(UpdateCategory("$CATEGORY_CHANNEL${channel.id}", channel.name, channel.id))
            }
        }
    }
    val activeCategory = categories.firstOrNull { it.key == categoryKey } ?: categories[1]

    LaunchedEffect(activeCategory.key, categories.size) {
        val index = categories.indexOfFirst { it.key == activeCategory.key }
        if (index >= 0) {
            categoryListState.animateScrollToItem(index)
        }
    }

    val historyEpisodes = remember(state.episodes, state.progress) {
        state.episodes.filter { episode ->
            val progressRow = state.progress[episode.id]
            progressRow != null && (progressRow.positionMs > 0L || progressRow.completed)
        }
    }
    val visibleEpisodes = remember(
        view,
        sort,
        activeCategory.key,
        activeCategory.channelId,
        state.episodes,
        state.progress,
        state.preferredIds,
        historyEpisodes,
    ) {
        val source = if (view == UpdateView.History) historyEpisodes else state.episodes
        val categoryFiltered = source.filter { episode ->
            when {
                activeCategory.key == CATEGORY_ALL -> true
                activeCategory.key == CATEGORY_PREFERRED -> episode.channelId in state.preferredIds
                activeCategory.channelId != null -> episode.channelId == activeCategory.channelId
                else -> true
            }
        }
        when (view) {
            UpdateView.Feed -> if (sort == UpdateSort.Latest) {
                categoryFiltered.sortedWith(
                    compareByDescending<Episode> { it.date }.thenByDescending { it.updatedAt },
                )
            } else {
                categoryFiltered.sortedWith(
                    compareBy<Episode> { it.date }.thenBy { it.updatedAt },
                )
            }
            UpdateView.History -> if (sort == UpdateSort.Latest) {
                categoryFiltered.sortedByDescending { state.progress[it.id]?.updatedAt ?: 0L }
            } else {
                categoryFiltered.sortedBy { state.progress[it.id]?.updatedAt ?: 0L }
            }
        }
    }
    val progressContinueEpisode = remember(state.episodes, state.progress) {
        state.episodes
            .filter { episode ->
                val progressRow = state.progress[episode.id]
                progressRow != null && !progressRow.completed && progressRow.positionMs > 0L
            }
            .maxByOrNull { state.progress[it.id]?.updatedAt ?: 0L }
    }
    // T08611：列表每页 20 条；续航卡片仍从全量节目里选，不受分页影响。
    var visibleLimit by remember(view, sort, activeCategory) { mutableStateOf(UPDATE_PAGE_SIZE) }
    val allRows = remember(visibleEpisodes, state.channelsById, state.progress, downloadedIds, offline) {
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        visibleEpisodes.map { episode ->
            val progressRow = state.progress[episode.id]
            val ratio = progressRatio(episode, progressRow)
            val percent = (ratio * 100).roundToInt().coerceIn(1, 100)
            val downloaded = episode.id in downloadedIds
            val channel = state.channelsById[episode.channelId]
            val channelLabel = channel?.name.orEmpty().ifBlank { episode.channelId }
            val metaText = buildString {
                append(formatUpdateDate(episode.date, today, yesterday))
                append(" · ")
                append(channelLabel)
                if (offline && downloaded) append(" · 离线可听")
            }
            val baseStatus = when {
                progressRow?.completed == true -> "已听完 · ${formatDuration(episode.durationMs)}"
                progressRow != null && progressRow.positionMs > 0L ->
                    "已听 $percent% · ${formatDuration(episode.durationMs)}"
                offline && downloaded -> "已下载 · 离线可听"
                offline -> "未下载 · 联网后可播放"
                else -> "未播放 · ${formatDuration(episode.durationMs)}"
            }
            UpdateRowUi(
                episode = episode,
                meta = metaText,
                baseStatus = baseStatus,
                baseProgress = ratio,
                channelLabel = channelLabel,
                channelIconUrl = channel?.let { it.iconUrl ?: it.coverUrl },
            )
        }
    }
    val pagedRows = remember(allRows, visibleLimit) {
        allRows.take(visibleLimit)
    }
    val hasMoreEpisodes = pagedRows.size < visibleEpisodes.size
    LaunchedEffect(listState, visibleEpisodes.size) {
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }
            .distinctUntilChanged()
            .collect { lastVisible ->
                if (lastVisible >= listState.layoutInfo.totalItemsCount - 2 &&
                    visibleLimit < visibleEpisodes.size
                ) {
                    visibleLimit = (visibleLimit + UPDATE_PAGE_SIZE)
                        .coerceAtMost(visibleEpisodes.size)
                }
            }
    }
    val continueEpisode = if (view == UpdateView.Feed) {
        currentEpisode ?: progressContinueEpisode
    } else {
        null
    }

    fun resetFilters() {
        categoryKey = CATEGORY_ALL
        sort = UpdateSort.Latest
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            MBCapsuleNav(
                leading = { MBBrandMark() },
                trailing = {
                    Box {
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .fillMaxHeight()
                                .clickable(role = Role.Button) { menuOpen = true }
                                .testTag("updates-more"),
                            contentAlignment = Alignment.Center,
                        ) {
                            MBIconVector(
                                icon = MBIcon.More,
                                color = colors.textSecondary,
                                size = 20.dp,
                                contentDescription = "更多操作",
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("播放队列") },
                                onClick = {
                                    menuOpen = false
                                    if (state.queueCount == 0) {
                                        notice = "播放队列还是空的"
                                    } else {
                                        onOpenPlayer()
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("全部更新") },
                                onClick = {
                                    menuOpen = false
                                    resetFilters()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("搜索") },
                                onClick = {
                                    menuOpen = false
                                    onSearch()
                                },
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(MorningBriefDimensions.divider)
                            .height(20.dp)
                            .background(colors.dividerStrong),
                    )
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .fillMaxHeight()
                            .clickable(role = Role.Button, onClick = onProfile)
                            .testTag("updates-profile"),
                        contentAlignment = Alignment.Center,
                    ) {
                        MBIconVector(
                            icon = MBIcon.Person,
                            color = colors.textSecondary,
                            size = 20.dp,
                            contentDescription = "打开我的",
                        )
                    }
                },
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("updates-screen"),
                contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
            ) {
                item {
                    UpdateViewTabs(
                        selected = view,
                        onSelect = { view = it },
                    )
                }
                if (offline) {
                    item { MBOfflineBanner() }
                }
                if (!offline && syncFailure != null) {
                    item {
                        MBOfflineBanner(
                            title = "同步未完成",
                            message = syncFailure.orEmpty(),
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MorningBriefDimensions.pagePadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "数据来源：本地节目库（按频道聚合往期更新）；找刚听过的节目请点「收听记录」。",
                            modifier = Modifier.weight(1f),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        MBIconAction(
                            icon = MBIcon.Refresh,
                            contentDescription = if (refreshing) "刷新中…" else "刷新",
                            onClick = { syncAttempt += 1 },
                            enabled = !refreshing,
                            // T06384：禁用态用正文色而非 38% 透明度图标，保证对比度达标。
                            tint = if (refreshing) colors.textPrimary else colors.brand,
                            testTagName = "updates-refresh",
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MorningBriefDimensions.pagePadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            modifier = Modifier
                                // T06384：无障碍最小可点尺寸要求 ≥48dp；视觉 52dp 留出边界余量。
                                .size(52.dp)
                                .clickable(role = Role.Button, onClick = onSearch)
                                .testTag("updates-search"),
                            shape = CircleShape,
                            color = colors.card,
                            border = BorderStroke(MorningBriefDimensions.divider, colors.dividerStrong),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                MBIconVector(
                                    icon = MBIcon.Search,
                                    color = colors.textSecondary,
                                    size = 20.dp,
                                    contentDescription = "搜索频道更新",
                                )
                            }
                        }
                        Spacer(Modifier.width(MorningBriefSpacing.sm))
                        LazyRow(
                            state = categoryListState,
                            modifier = Modifier.weight(1f).testTag("updates-categories"),
                            horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.lg),
                        ) {
                            items(categories, key = { it.key }) { category ->
                                UpdateCategoryTab(
                                    label = category.label,
                                    selected = activeCategory.key == category.key,
                                    onClick = { categoryKey = category.key },
                                    testTag = "updates-cat-${category.key}",
                                )
                            }
                        }
                    }
                }
                if (continueEpisode != null) {
                    item {
                        val progressRow = state.progress[continueEpisode.id]
                        val isLive = currentEpisode?.id == continueEpisode.id
                        val offlinePlayable = !offline || continueEpisode.id in downloadedIds
                        val ratio = if (isLive) {
                            liveProgressRatio(continueEpisode, currentPositionMs, currentDurationMs)
                        } else {
                            progressRatio(continueEpisode, progressRow)
                        }
                        ContinueUpdateCard(
                            meta = when {
                                offline && offlinePlayable -> "已下载 · 离线可听"
                                offline -> "未下载 · 联网后可播"
                                else -> "${formatUpdateDate(continueEpisode.date)} · 继续播放"
                            },
                            title = continueEpisode.title,
                            progress = ratio,
                            channel = channelName(state.channels, continueEpisode.channelId),
                            modifier = Modifier
                                .padding(horizontal = MorningBriefDimensions.pagePadding)
                                .testTag("updates-continue"),
                            onClick = {
                                if (offlinePlayable) {
                                    onPlayEpisode(continueEpisode)
                                }
                                onOpenEpisode(continueEpisode.id)
                            },
                        )
                    }
                }
                item {
                    UpdatesToolbar(
                        sort = sort,
                        queueCount = state.queueCount,
                        onToggleSort = {
                            sort = if (sort == UpdateSort.Latest) UpdateSort.Earliest else UpdateSort.Latest
                        },
                        onQueue = {
                            if (state.queueCount == 0) {
                                notice = "播放队列还是空的"
                            } else {
                                onOpenPlayer()
                            }
                        },
                        onReset = ::resetFilters,
                    )
                }
                if (visibleEpisodes.isEmpty()) {
                    item {
                        val emptyState = when {
                            state.episodes.isEmpty() &&
                                (syncStatus == UpdatesSyncStatus.Idle || syncStatus == UpdatesSyncStatus.Loading) ->
                                MBContentState.Loading
                            state.episodes.isEmpty() && syncStatus == UpdatesSyncStatus.Error -> MBContentState.Error
                            state.episodes.isEmpty() &&
                                (syncStatus == UpdatesSyncStatus.Offline || offline) -> MBContentState.Offline
                            else -> MBContentState.Empty
                        }
                        com.morningbrief.core.designsystem.MBStateView(
                            state = emptyState,
                            title = when (emptyState) {
                                MBContentState.Loading -> "正在同步更新"
                                MBContentState.Error -> "更新加载失败"
                                MBContentState.Offline -> "当前处于离线状态"
                                else -> "这个分类还没有更新"
                            },
                            body = when (emptyState) {
                                MBContentState.Loading -> "正在从服务器拉取频道和往期节目，本地缓存会先展示。"
                                MBContentState.Error -> "服务器暂时不可用，请重试；已缓存的节目仍可浏览。"
                                MBContentState.Offline -> "网络恢复后可重试；已下载节目仍可离线收听。"
                                else -> if (activeCategory.key == CATEGORY_PREFERRED) {
                                    "「我的偏爱」下还没有节目，先去首页选择频道，或查看全部更新。"
                                } else {
                                    "「${activeCategory.label}」下暂时没有节目，试试其他分类。"
                                }
                            },
                            actionLabel = when (emptyState) {
                                MBContentState.Error, MBContentState.Offline -> "重试"
                                MBContentState.Empty -> "查看全部"
                                else -> null
                            },
                            onAction = when (emptyState) {
                                MBContentState.Error, MBContentState.Offline -> ({ syncAttempt += 1 })
                                MBContentState.Empty -> ::resetFilters
                                else -> null
                            },
                            compact = true,
                        )
                    }
                } else {
                    items(pagedRows, key = { it.episode.id }, contentType = { "update-row" }) { row ->
                        val episode = row.episode
                        val isLive = currentEpisode?.id == episode.id
                        val ratio = if (isLive) {
                            liveProgressRatio(episode, currentPositionMs, currentDurationMs)
                        } else {
                            row.baseProgress
                        }
                        val statusText = if (isLive) {
                            val percent = (ratio * 100).roundToInt().coerceIn(1, 100)
                            val stateLabel = if (currentIsPlaying) "正在播放" else "已暂停"
                            val total = currentDurationMs.takeIf { it > 0L } ?: episode.durationMs
                            "$stateLabel $percent% · ${formatDuration(total)}"
                        } else {
                            row.baseStatus
                        }
                        MBUpdateCard(
                            title = episode.title,
                            meta = row.meta,
                            progress = ratio,
                            statusText = statusText,
                            modifier = Modifier
                                .padding(horizontal = MorningBriefDimensions.pagePadding)
                                .testTag("updates-feed-${episode.id}"),
                            onClick = { onOpenEpisode(episode.id) },
                            leading = {
                                MBCoverArtwork(
                                    coverUrl = episode.coverUrl,
                                    iconUrl = row.channelIconUrl,
                                    label = row.channelLabel,
                                    seed = episode.channelId,
                                    modifier = Modifier.size(56.dp),
                                    corner = 12.dp,
                                    textSize = 18,
                                )
                            },
                        )
                    }
                }
                if (hasMoreEpisodes) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MorningBriefDimensions.pagePadding),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            MBIconAction(
                                icon = MBIcon.ArrowDown,
                                contentDescription = "加载更多（每页 $UPDATE_PAGE_SIZE 条）",
                                onClick = {
                                    visibleLimit = (visibleLimit + UPDATE_PAGE_SIZE)
                                        .coerceAtMost(visibleEpisodes.size)
                                },
                                tint = colors.brand,
                                testTagName = "updates-load-more",
                            )
                        }
                    }
                }
                item {
                    Text(
                        "本地节目库 · 按频道聚合 · 每页 $UPDATE_PAGE_SIZE 条，" +
                            "已展示 ${pagedRows.size}/${visibleEpisodes.size} 期 · " +
                            "队列 ${state.queueCount} 期",
                        modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }
        notice?.let { message ->
            MBToast(
                message = message,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = MorningBriefSpacing.lg),
            )
        }
    }
}

@Composable
private fun UpdateViewTabs(
    selected: UpdateView,
    onSelect: (UpdateView) -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
    ) {
        listOf(UpdateView.Feed to "频道更新", UpdateView.History to "收听记录").forEach { (value, label) ->
            val isSelected = selected == value
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(value) },
                    )
                    .padding(top = MorningBriefSpacing.sm, bottom = MorningBriefSpacing.xs)
                    .testTag("updates-view-${value.name.lowercase()}"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(
                    MorningBriefSpacing.xs,
                    Alignment.CenterVertically,
                ),
            ) {
                Text(
                    label,
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = if (isSelected) colors.brand else colors.textSecondary,
                    // T06384：与页面标题区分读屏文本，避免「频道更新」标题与 Tab 重名。
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = "视图：$label"
                    },
                )
                Box(
                    modifier = Modifier
                        .width(32.dp)
                        .height(3.dp)
                        .background(
                            if (isSelected) colors.brand else Color.Transparent,
                            RoundedCornerShape(2.dp),
                        ),
                )
            }
        }
    }
}

@Composable
private fun UpdateCategoryTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    val colors = LocalMorningBriefColors.current
    Column(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = MorningBriefSpacing.xs)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Text(
            label,
            style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
            color = if (selected) colors.brand else colors.textSecondary,
            maxLines = 1,
            // T06384：分类「全部」与工具栏「全部」动作重名，读屏补充分类语境。
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = "分类：$label"
            },
        )
        Box(
            modifier = Modifier
                .height(2.dp)
                .fillMaxWidth()
                .background(if (selected) colors.brand else Color.Transparent),
        )
    }
}

@Composable
private fun ContinueUpdateCard(
    meta: String,
    title: String,
    progress: Float,
    channel: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(MorningBriefDimensions.corner),
        color = colors.card,
        border = BorderStroke(MorningBriefDimensions.divider, colors.brandSoft),
    ) {
        Row(
            modifier = Modifier.padding(MorningBriefSpacing.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(colors.brandSoft, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                MBIconVector(icon = MBIcon.Play, color = colors.brand, size = 18.dp)
            }
            Spacer(Modifier.width(MorningBriefSpacing.compact))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
            ) {
                Text(meta, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                Text(
                    title,
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(channel, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, color = colors.textSecondary)
                MBProgressBar(progress = progress)
            }
            Spacer(Modifier.width(MorningBriefSpacing.xs))
            MBIconVector(icon = MBIcon.Chevron, color = colors.textSecondary, size = 18.dp)
        }
    }
}

@Composable
private fun UpdatesToolbar(
    sort: UpdateSort,
    queueCount: Int,
    onToggleSort: () -> Unit,
    onQueue: () -> Unit,
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolAction(
            label = if (sort == UpdateSort.Latest) "最新" else "最早",
            icon = MBIcon.Clock,
            onClick = onToggleSort,
            testTag = "updates-sort",
            semanticsLabel = "排序：${if (sort == UpdateSort.Latest) "最新" else "最早"}",
        )
        ToolAction(
            label = "队列",
            icon = MBIcon.Queue,
            onClick = onQueue,
            testTag = "updates-queue",
            badge = queueCount.takeIf { it > 0 }?.toString(),
            semanticsLabel = "播放队列",
        )
        ToolAction(
            label = "全部",
            icon = MBIcon.Grid,
            onClick = onReset,
            testTag = "updates-reset",
            // T06384：与分类「全部」区分，明确这是重置筛选动作。
            semanticsLabel = "重置筛选：全部",
        )
    }
}

@Composable
private fun ToolAction(
    label: String,
    icon: com.morningbrief.core.designsystem.MBVector,
    onClick: () -> Unit,
    testTag: String,
    badge: String? = null,
    semanticsLabel: String = label,
) {
    val colors = LocalMorningBriefColors.current
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
    ) {
        MBIconVector(icon = icon, color = colors.textSecondary, size = 18.dp)
        Text(
            label,
            style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
            color = colors.textSecondary,
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = semanticsLabel
            },
        )
        if (badge != null) {
            Text(
                badge,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                color = colors.brand,
            )
        }
    }
}

private fun liveProgressRatio(episode: Episode, positionMs: Long, durationMs: Long): Float {
    val duration = durationMs.takeIf { it > 0L } ?: episode.durationMs
    if (duration <= 0L) return 0f
    return (positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
}

private fun progressRatio(episode: Episode, progress: PlayProgress?): Float {
    if (progress == null) return 0f
    if (progress.completed) return 1f
    val duration = progress.durationMs.takeIf { it > 0L } ?: episode.durationMs
    if (duration <= 0L) return 0f
    return (progress.positionMs.toFloat() / duration).coerceIn(0f, 1f)
}

private fun channelName(channels: List<Channel>, channelId: String): String =
    channels.firstOrNull { it.id == channelId }?.name.orEmpty().ifBlank { channelId }

private val updateMonthDayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)

private fun formatUpdateDate(
    raw: String,
    today: LocalDate = LocalDate.now(),
    yesterday: LocalDate = today.minusDays(1),
): String {
    return runCatching {
        val date = LocalDate.parse(raw)
        when (date) {
            today -> "今天"
            yesterday -> "昨天"
            else -> date.format(updateMonthDayFormatter)
        }
    }.getOrDefault(raw)
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    return "$minutes:${(totalSeconds % 60).toString().padStart(2, '0')}"
}
