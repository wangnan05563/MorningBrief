package com.morningbrief.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.ContentSyncResult
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface HomeFilter {
    data object All : HomeFilter
    data object Preferred : HomeFilter
    data class Channel(val id: String) : HomeFilter
}

/** T07181：首页可配置显隐的模块 id，设置页与首页共用。 */
object HomeModuleIds {
    const val Continue = "continue"
    const val Briefs = "briefs"
    const val MorningListen = "morning_listen"
    const val Featured = "featured"

    val all = listOf(Continue, Briefs, MorningListen, Featured)

    /** 默认顺序与 PRD UX-06 一致：继续收听 > 今日速览 > 一键晨听 > 为你精选。 */
    val defaultOrder: List<String> = all

    /** 去重、剔除未知 id，并把未出现在保存顺序里的模块按默认顺序补到末尾。 */
    fun normalized(order: List<String>): List<String> {
        val cleaned = order.filter { it in all }.distinct()
        return cleaned + all.filter { it !in cleaned }
    }

    fun label(id: String): String = when (id) {
        Continue -> "继续收听"
        Briefs -> "今日速览"
        MorningListen -> "一键晨听"
        Featured -> "为你精选"
        else -> id
    }
}

private val todayLabelFormatter = DateTimeFormatter.ofPattern("M月d日 · EEEE", Locale.CHINA)

/**
 * 首页日期流：只在新日期发射一次，然后挂起到下一个午夜后 1 秒再检查。
 * 抽成顶层函数便于用假 Clock + 虚拟时间做跨午夜回归。
 */
internal fun homeTodayFlow(clock: Clock): Flow<LocalDate> = flow {
    var last: LocalDate? = null
    while (currentCoroutineContext().isActive) {
        val now = ZonedDateTime.now(clock)
        val today = now.toLocalDate()
        if (last != today) {
            last = today
            emit(today)
        }
        val nextMidnight = today.plusDays(1).atStartOfDay(now.zone)
        val waitMs = Duration.between(now, nextMidnight).toMillis().coerceAtLeast(0L)
        delay(waitMs + 1_000L)
    }
}.distinctUntilChanged()

data class ChannelSection(
    val channel: Channel,
    val episodes: List<Episode>,
    val total: Int,
)

data class HomeSyncState(
    val result: ContentSyncResult = ContentSyncResult.OK,
    val refreshing: Boolean = false,
)

data class HomeUiState(
    val loading: Boolean = true,
    val channels: List<Channel> = emptyList(),
    val filter: HomeFilter = HomeFilter.All,
    val hero: Episode? = null,
    val continueEpisode: Episode? = null,
    val continueProgress: PlayProgress? = null,
    val briefs: List<Episode> = emptyList(),
    val morningCandidates: List<Episode> = emptyList(),
    val todayHasContent: Boolean = false,
    val todayCount: Int = 0,
    val wifiOnlyAutoplay: Boolean = true,
    val sections: List<ChannelSection> = emptyList(),
    val preferredEmpty: Boolean = false,
    val preferredChannelIds: Set<String> = emptySet(),
    /** T07173：首启完成后在首页出现的偏爱卡片；保存或跳过后不再出现。 */
    val preferenceCardVisible: Boolean = false,
    /** T07181：设置页里被隐藏的首页模块。 */
    val homeHiddenModules: Set<String> = emptySet(),
    /** T07181：可配置内容区的展示顺序。 */
    val homeModuleOrder: List<String> = HomeModuleIds.defaultOrder,
    val todayLabel: String = "",
    val syncResult: ContentSyncResult = ContentSyncResult.OK,
    val isRefreshing: Boolean = false,
    /** 首帧是否已有本地缓存的今日内容，用于 home_ready 的 cache_hit 口径。 */
    val cacheHit: Boolean = false,
) {
    val hasContent: Boolean get() = todayCount > 0
}

class HomeViewModel(
    private val repository: ContentRepository,
    private val settingsRepository: SettingsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val syncState = MutableStateFlow(HomeSyncState())
    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val events: SharedFlow<String> = _events.asSharedFlow()

    init {
        // 本地优先：先渲染缓存，再后台拉生产数据写回 Room（隐私同意后才访问网络）。
        viewModelScope.launch {
            if (settingsRepository.current().privacyConsent) {
                refresh(silent = true)
            }
        }
    }

    private val filter = MutableStateFlow<HomeFilter>(HomeFilter.All)

    private val todayFlow = homeTodayFlow(clock)

    private val sourceContext = combine(
        repository.downloads(),
        repository.queueIds(),
        filter,
    ) { downloads, queueIds, activeFilter ->
        Triple(
            downloads.filter { it.state == "COMPLETED" }.map { it.episodeId }.toSet(),
            queueIds.toSet(),
            activeFilter,
        )
    }

    private val sourceWithToday = combine(sourceContext, todayFlow) { source, today -> source to today }

    private val sourceWithSync = combine(sourceWithToday, syncState) { sourceAndToday, sync ->
        Triple(sourceAndToday.first, sourceAndToday.second, sync)
    }

    val uiState: StateFlow<HomeUiState> = combine(
        repository.episodes(),
        repository.channels(),
        repository.progress(),
        settingsRepository.settings,
        sourceWithSync,
    ) { episodes, channels, progress, settings, sourceAndTodaySync ->
        val source = sourceAndTodaySync.first
        val sync = sourceAndTodaySync.third
        buildState(
            allEpisodes = episodes,
            allChannels = channels,
            progress = progress,
            preferredIds = settings.preferredChannelIds,
            preferenceCardDismissed = settings.preferenceCardDismissed,
            hiddenModules = settings.homeHiddenModules,
            moduleOrder = settings.homeModuleOrder,
            activeFilter = source.third,
            downloadedIds = source.first,
            queueIds = source.second,
            wifiOnlyAutoplay = settings.wifiOnlyAutoplay,
            today = sourceAndTodaySync.second,
            sync = sync,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(loading = true),
    )

    fun refresh() {
        refresh(silent = false)
    }

    private fun refresh(silent: Boolean) {
        viewModelScope.launch {
            if (!settingsRepository.current().privacyConsent) {
                if (!silent) _events.tryEmit("请先同意隐私政策，再刷新在线内容")
                return@launch
            }
            if (syncState.value.refreshing) return@launch
            syncState.value = syncState.value.copy(refreshing = true)
            val result = runCatching { repository.refreshFromRemote() }
                .getOrDefault(ContentSyncResult.ERROR)
            syncState.value = HomeSyncState(result = result, refreshing = false)
            if (!silent && result != ContentSyncResult.OK) {
                _events.tryEmit(syncMessage(result))
            }
        }
    }

    private fun syncMessage(result: ContentSyncResult): String = when (result) {
        ContentSyncResult.OFFLINE -> "无法连接服务器，已继续使用本地缓存"
        ContentSyncResult.ERROR -> "服务器返回异常，已继续使用本地缓存"
        ContentSyncResult.PARTIAL -> "部分内容同步失败，已继续展示本地缓存"
        ContentSyncResult.OK -> ""
    }

    fun selectFilter(value: HomeFilter) {
        filter.value = value
    }

    /** T07173：保存偏爱频道并收起卡片；空集合等同「先随便看看」。 */
    fun savePreferredChannels(ids: Set<String>) {
        viewModelScope.launch {
            val result = runCatching { settingsRepository.savePreferredChannels(ids) }
            result.fold(
                onSuccess = {
                    _events.tryEmit(
                        if (ids.isEmpty()) "已跳过，随时可在「我的」里设置常听频道"
                        else "已保存 ${ids.size} 个常听频道，首页会优先展示",
                    )
                },
                onFailure = {
                    // 不把 DataStore 异常暴露给用户；但必须明确告知保存未成功。
                    _events.tryEmit("保存失败，请稍后重试")
                },
            )
        }
    }

    fun dismissPreferenceCard() {
        viewModelScope.launch {
            runCatching { settingsRepository.dismissPreferenceCard() }
        }
    }

    private fun buildState(
        allEpisodes: List<Episode>,
        allChannels: List<Channel>,
        progress: List<PlayProgress>,
        preferredIds: Set<String>,
        preferenceCardDismissed: Boolean,
        hiddenModules: Set<String>,
        moduleOrder: List<String>,
        activeFilter: HomeFilter,
        downloadedIds: Set<String>,
        queueIds: Set<String>,
        wifiOnlyAutoplay: Boolean,
        today: LocalDate,
        sync: HomeSyncState,
    ): HomeUiState {
        val filteredChannels = when (activeFilter) {
            HomeFilter.All -> allChannels
            HomeFilter.Preferred -> allChannels.filter { it.id in preferredIds }
            is HomeFilter.Channel -> allChannels.filter { it.id == activeFilter.id }
        }
        val preferredEmpty = activeFilter == HomeFilter.Preferred && preferredIds.isEmpty()
        val filteredEpisodes = allEpisodes.filter { it.channelId in filteredChannels.map(Channel::id).toSet() }
        val todayText = today.toString()
        val todayEpisodes = filteredEpisodes.filter { it.date == todayText }
        val hero = todayEpisodes.maxWithOrNull(compareBy<Episode> { it.date }.thenBy { it.updatedAt })
        val briefs = filteredEpisodes
            .filter { it.date == todayText && it.id != hero?.id }
            .sortedWith(compareByDescending<Episode> { it.date }.thenByDescending { it.updatedAt })
            .distinctBy { it.channelId }
            .take(3)
        val morningCandidates = buildMorningQueue(
            episodes = filteredEpisodes,
            channels = filteredChannels,
            progress = progress,
            completedDownloadIds = downloadedIds,
            queueIds = queueIds,
            preferredChannelIds = preferredIds,
            today = todayText,
        )
        val sections = filteredChannels.mapNotNull { channel ->
            val rows = filteredEpisodes.filter { it.channelId == channel.id }
            if (rows.isEmpty()) null else ChannelSection(channel, rows.take(3), rows.size)
        }
        val progressByEpisode = progress.associateBy { it.episodeId }
        val continueItem = allEpisodes
            .filter { episode ->
                val row = progressByEpisode[episode.id]
                row != null && !row.completed && row.positionMs > 0 && episode.id != hero?.id
            }
            .maxByOrNull { progressByEpisode[it.id]?.updatedAt ?: 0L }
        return HomeUiState(
            loading = false,
            channels = allChannels,
            filter = activeFilter,
            hero = hero,
            continueEpisode = continueItem,
            continueProgress = continueItem?.let { progressByEpisode[it.id] },
            briefs = briefs,
            morningCandidates = morningCandidates,
            todayHasContent = todayEpisodes.isNotEmpty(),
            todayCount = todayEpisodes.size,
            wifiOnlyAutoplay = wifiOnlyAutoplay,
            sections = sections,
            preferredEmpty = preferredEmpty,
            preferredChannelIds = preferredIds,
            preferenceCardVisible = preferredIds.isEmpty() && !preferenceCardDismissed && allChannels.isNotEmpty(),
            homeHiddenModules = hiddenModules,
            homeModuleOrder = HomeModuleIds.normalized(moduleOrder),
            todayLabel = today.format(todayLabelFormatter),
            syncResult = sync.result,
            isRefreshing = sync.refreshing,
            // Room 是首页首帧的数据源；首帧已有今日内容即视为缓存命中。
            cacheHit = allEpisodes.any { it.date == todayText },
        )
    }
}
