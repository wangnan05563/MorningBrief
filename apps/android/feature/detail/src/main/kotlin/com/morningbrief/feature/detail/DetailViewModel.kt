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
import kotlinx.coroutines.flow.firstOrNull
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
    /** 顶部轮播：正文内嵌图 + 节目级 images + 分段封面，按小程序口径去重排序。 */
    val carouselImages: List<String> = emptyList(),
    /** 与文稿段落 / 逐句时间轴同序的分段配图，空串表示该段无图。 */
    val segmentCovers: List<String?> = emptyList(),
)

private data class ScriptVisuals(
    val carouselImages: List<String> = emptyList(),
    val segmentCovers: List<String?> = emptyList(),
)

class DetailViewModel(
    private val repository: ContentRepository,
    private val episodeId: String,
) : ViewModel() {
    private val scriptVisuals = MutableStateFlow(ScriptVisuals())

    init {
        reload()
    }

    /** T07168：详情加载失败时的显式重试入口，直播文稿与配图一起补拉。 */
    fun reload() {
        // 历史列表项不含音频/文稿：打开详情时懒加载补齐，写回缓存后 UI 自动更新。
        viewModelScope.launch {
            runCatching { repository.refreshEpisodeFromRemote(episodeId) }
            runCatching { repository.loadScriptPayload(episodeId) }.getOrNull()?.let { payload ->
                val episode = repository.episodes().firstOrNull()?.firstOrNull { it.id == episodeId }
                scriptVisuals.value = ScriptVisuals(
                    carouselImages = mergeCarouselImages(
                        script = episode?.script.orEmpty(),
                        payloadImages = payload.images,
                        segmentCovers = payload.segmentCovers,
                    ),
                    segmentCovers = payload.segmentCovers,
                )
            }
        }
    }

    private val scriptExpanded = MutableStateFlow(false)

    private val contentState = combine(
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
    }

    val uiState: StateFlow<DetailUiState> = combine(contentState, scriptVisuals) { base, visuals ->
        base.copy(
            carouselImages = visuals.carouselImages,
            segmentCovers = visuals.segmentCovers,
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

private val MARKDOWN_IMAGE = Regex("""!\[[^\]]*]\(([^)\s]+)\)""")
private val HTML_IMAGE = Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
private val HTML_IMAGE_TAG = Regex("""<img[^>]*>""", RegexOption.IGNORE_CASE)

/** 从一段正文中按出现顺序提取 Markdown / HTML 图片 URL。 */
internal fun extractImageUrls(text: String): List<String> = buildList {
    MARKDOWN_IMAGE.findAll(text).forEach { add(it.groupValues[1]) }
    HTML_IMAGE.findAll(text).forEach { add(it.groupValues[1]) }
}.filter { it.isNotBlank() }

/** 去掉图片标记，只留可读正文；避免用户在文稿里看到 ![](...) 源码。 */
internal fun stripImageMarkup(text: String): String =
    text.replace(MARKDOWN_IMAGE, "").replace(HTML_IMAGE_TAG, "").trim()

/**
 * 与小程序 parseImages 同口径：正文内嵌图（真实混排顺序）→ 节目级 images → 分段封面，
 * 同一 URL 只保留首次出现，避免轮播重复。
 */
internal fun mergeCarouselImages(
    script: List<String>,
    payloadImages: List<String>,
    segmentCovers: List<String?>,
): List<String> = buildList {
    script.forEach { addAll(extractImageUrls(it)) }
    addAll(payloadImages)
    segmentCovers.filterNotNull().forEach(::add)
}.filter { it.isNotBlank() }.distinct()
