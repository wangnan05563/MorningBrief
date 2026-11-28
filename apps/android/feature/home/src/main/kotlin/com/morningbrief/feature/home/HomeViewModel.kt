package com.morningbrief.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.SettingsRepository
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

sealed interface HomeFilter {
    data object All : HomeFilter
    data object Preferred : HomeFilter
    data class Channel(val id: String) : HomeFilter
}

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
) {
    val hasContent: Boolean get() = todayCount > 0
}

class HomeViewModel(
    repository: ContentRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    private val filter = MutableStateFlow<HomeFilter>(HomeFilter.All)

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

    val uiState: StateFlow<HomeUiState> = combine(
        repository.episodes(),
        repository.channels(),
        repository.progress(),
        settingsRepository.settings,
        sourceContext,
    ) { episodes, channels, progress, settings, source ->
        buildState(
            allEpisodes = episodes,
            allChannels = channels,
            progress = progress,
            preferredIds = settings.preferredChannelIds,
            activeFilter = source.third,
            downloadedIds = source.first,
            queueIds = source.second,
            wifiOnlyAutoplay = settings.wifiOnlyAutoplay,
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
    ): HomeUiState {
        val filteredChannels = when (activeFilter) {
            HomeFilter.All -> allChannels
            HomeFilter.Preferred -> allChannels.filter { it.id in preferredIds }
            is HomeFilter.Channel -> allChannels.filter { it.id == activeFilter.id }
        }
        val preferredEmpty = activeFilter == HomeFilter.Preferred && preferredIds.isEmpty()
        val filteredEpisodes = allEpisodes.filter { it.channelId in filteredChannels.map(Channel::id).toSet() }
        val today = LocalDate.now().toString()
        val todayEpisodes = filteredEpisodes.filter { it.date == today }
        val hero = todayEpisodes.maxWithOrNull(compareBy<Episode> { it.date }.thenBy { it.updatedAt })
        val briefs = filteredEpisodes
            .filter { it.date == today && it.id != hero?.id }
            .sortedWith(compareByDescending<Episode> { it.date }.thenByDescending { it.updatedAt })
            .distinctBy { it.channelId }
            .take(3)
        val morningCandidates = buildMorningQueue(
            episodes = allEpisodes,
            channels = allChannels,
            progress = progress,
            completedDownloadIds = downloadedIds,
            queueIds = queueIds,
            preferredChannelIds = preferredIds,
            today = today,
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
        )
    }
}
