package com.morningbrief.core.data

import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.EpisodeSource
import com.morningbrief.core.model.ScriptCue
import com.morningbrief.core.network.ContentApi
import com.morningbrief.core.network.EpisodeDto
import com.morningbrief.core.network.ScriptDto
import kotlinx.serialization.SerializationException

/**
 * 远端内容源抽象：[ContentRepository] 只依赖这个接口，页面与缓存完全不感知 Retrofit。
 * 接口签名与小程序 `services/api.js` 的消费方式一致（频道 / 今日 / 历史 / 详情 / 文稿）。
 */
interface RemoteContentSource {
    suspend fun channels(): List<Channel>

    suspend fun today(): List<Episode>

    suspend fun history(page: Int, size: Int): HistoryPage

    suspend fun episode(id: String): Episode?

    suspend fun script(id: String): ScriptPayload?
}

/** `/episodes/history` 的分页结果。 */
data class HistoryPage(
    val episodes: List<Episode>,
    val total: Int,
)

/** `/episodes/{id}/script` 的懒加载载荷：正文段落 + 时间轴 cues + 版权溯源来源。 */
data class ScriptPayload(
    val paragraphs: List<String>,
    val cues: List<ScriptCue>,
    val sources: List<EpisodeSource>,
    /** 后端聚合的节目级图片集（封面在前，最多 9 张）。 */
    val images: List<String> = emptyList(),
    /** 与 cues / paragraphs 同序的分段封面，空表示该段无配图。 */
    val segmentCovers: List<String?> = emptyList(),
)

/**
 * Retrofit 实现。apiProvider 由宿主注入：地址发现完成前返回兜底客户端，完成后切换到
 * 探测到的地址并缓存。所有调用均 runCatching 兜底——网络失败交给
 * [ContentRepository] 的「本地优先」缓存兜底，不把异常抛给页面。
 */
class RetrofitRemoteContentSource(private val apiProvider: suspend () -> ContentApi) : RemoteContentSource {

    override suspend fun channels(): List<Channel> =
        apiProvider().channels().requireData().list.map { dto ->
            Channel(
                id = dto.id.toString(),
                name = dto.name,
                type = dto.channelType.toChannelType(),
                coverUrl = dto.coverUrl,
                description = dto.description,
                subscribed = dto.isSubscribed,
                iconUrl = dto.iconUrl,
            )
        }

    override suspend fun today(): List<Episode> =
        apiProvider().today().requireData().map { it.toEpisode() }

    override suspend fun history(page: Int, size: Int): HistoryPage {
        val dto = apiProvider().history(page, size).requireData()
        return HistoryPage(episodes = dto.list.map { it.toEpisode() }, total = dto.total)
    }

    override suspend fun episode(id: String): Episode? {
        val numeric = id.toIntOrNull() ?: return null
        return runCatching { apiProvider().episode(numeric).requireData().toEpisode() }
            .onFailure { if (it is SerializationException) throw it }
            .getOrNull()
    }

    override suspend fun script(id: String): ScriptPayload? {
        val numeric = id.toIntOrNull() ?: return null
        return runCatching { apiProvider().script(numeric).requireData().toPayload() }.getOrNull()
    }

    private fun com.morningbrief.core.network.ChannelDto.toChannel() = Channel(
        id = id.toString(),
        name = name,
        type = channelType.toChannelType(),
        coverUrl = null,
        description = description,
        subscribed = isSubscribed,
    )

    private fun EpisodeDto.toEpisode(channelType: ChannelType = ChannelType.UNKNOWN) = Episode(
        id = id.toString(),
        channelId = channelId.toString(),
        title = title,
        date = date.orEmpty(),
        // 后端 duration 单位是秒；列表接口不带文稿/来源，详情懒加载补齐
        durationMs = duration * 1000L,
        audioUrl = audioUrl.orEmpty(),
        hlsUrl = hlsUrl,
        coverUrl = coverUrl,
        description = "",
        channelType = channelType,
        updatedAt = System.currentTimeMillis(),
    )

    private fun ScriptDto.toPayload(): ScriptPayload {
        val visualSegments = segments.filter { it.text.isNotBlank() }
        val paragraphs = visualSegments.map { it.text }
            .ifEmpty { script.orEmpty().lines().filter { it.isNotBlank() } }
        val cues = visualSegments.map { ScriptCue(text = it.text, startMs = it.startMs, endMs = it.endMs) }
        val mappedSources = sources.map { EpisodeSource(title = it.title, url = it.url, publisher = it.publisher) }
        return ScriptPayload(
            paragraphs = paragraphs,
            cues = cues,
            sources = mappedSources,
            images = images.filter { it.isNotBlank() },
            segmentCovers = visualSegments.map { it.coverUrl?.takeIf(String::isNotBlank) },
        )
    }

    private fun String.toChannelType(): ChannelType =
        ChannelType.entries.firstOrNull { it.raw == this } ?: ChannelType.UNKNOWN
}
