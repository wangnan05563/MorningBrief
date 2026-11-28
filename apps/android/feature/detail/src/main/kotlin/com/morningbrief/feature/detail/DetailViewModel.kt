package com.morningbrief.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.Episode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val episode: Episode? = null,
    val channel: Channel? = null,
    val favorite: Boolean = false,
    val downloadState: String? = null,
    val downloadError: String? = null,
    val scriptExpanded: Boolean = false,
    val previousEpisodeId: String? = null,
    val nextEpisodeId: String? = null,
)

class DetailViewModel(
    private val repository: ContentRepository,
    private val episodeId: String,
) : ViewModel() {
    private val scriptExpanded = MutableStateFlow(false)

    val uiState: StateFlow<DetailUiState> = combine(
        repository.episodes(),
        repository.channels(),
        repository.favoriteIds(),
        repository.downloads(),
        scriptExpanded,
    ) { episodes, channels, favorites, downloads, expanded ->
        val episode = episodes.firstOrNull { it.id == episodeId }
        val siblings = episode?.let { current ->
            episodes
                .filter { it.channelId == current.channelId }
                .sortedWith(compareByDescending<Episode> { it.date }.thenBy { it.title })
        }.orEmpty()
        val siblingIndex = siblings.indexOfFirst { it.id == episodeId }
        DetailUiState(
            loading = false,
            episode = episode,
            channel = episode?.let { item -> channels.firstOrNull { it.id == item.channelId } },
            favorite = episodeId in favorites,
            downloadState = downloads.firstOrNull { it.episodeId == episodeId }?.state,
            downloadError = downloads.firstOrNull { it.episodeId == episodeId }?.error,
            scriptExpanded = expanded,
            previousEpisodeId = siblings.getOrNull(siblingIndex - 1)?.id,
            nextEpisodeId = siblings.getOrNull(siblingIndex + 1)?.id,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = DetailUiState(),
    )

    fun toggleScript() {
        scriptExpanded.value = !scriptExpanded.value
    }

    fun toggleFavorite() {
        viewModelScope.launch { repository.toggleFavorite(episodeId) }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
