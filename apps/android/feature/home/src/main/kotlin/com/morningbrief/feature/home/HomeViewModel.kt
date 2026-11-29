package com.morningbrief.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.morningbrief.core.data.ContentRepository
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive

sealed interface HomeFilter {
    data object All : HomeFilter
    data object Preferred : HomeFilter
    data class Channel(val id: String) : HomeFilter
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
    val todayLabel: String = "",
) {
    val hasContent: Boolean get() = todayCount > 0
}

class HomeViewModel(
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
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

    val uiState: StateFlow<HomeUiState> = combine(
        repository.episodes(),
        repository.channels(),
        repository.progress(),
        settingsRepository.settings,
        sourceWithToday,
    ) { episodes, channels, progress, settings, sourceAndToday ->
        val source = sourceAndToday.first
        buildState(
            allEpisodes = episodes,
            allChannels = channels,
            progress = progress,
            preferredIds = settings.preferredChannelIds,
            activeFilter = source.third,
            downloadedIds = source.first,
            queueIds = source.second,
            wifiOnlyAutoplay = settings.wifiOnlyAutoplay,
            today = sourceAndToday.second,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(loading = true),
    )

    fun selectFilter(value: HomeFilter) {
        filter.value = value
    }

    private fun buildState(
        allEpisodes: List<Episode>,
        allChannels: List<Channel>,
        progress: List<PlayProgress>,
        preferredIds: Set<String>,
        activeFilter: HomeFilter,
        downloadedIds: Set<String>,
        queueIds: Set<String>,
        wifiOnlyAutoplay: Boolean,
        today: LocalDate,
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
            todayLabel = today.format(todayLabelFormatter),
        )
    }
}
