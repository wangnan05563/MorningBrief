package com.morningbrief.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * C 端内容接口的传输模型，字段与后端 `_episode_to_dict` / 频道列表契约一一对应。
 * 全部字段带默认值并配合 `ignoreUnknownKeys`，后端新增字段不会破坏旧客户端。
 * 后端 id 是 int，领域模型用 String，由映射层（core:data）转换。
 */
@Serializable
data class ChannelDto(
    val id: Int = 0,
    val name: String = "",
    @SerialName("channel_type") val channelType: String = "news",
    @SerialName("type_label") val typeLabel: String? = null,
    val description: String = "",
    @SerialName("display_order") val displayOrder: Int = 0,
    @SerialName("is_subscribed") val isSubscribed: Boolean = false,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("icon_url") val iconUrl: String? = null,
)

/**
 * T06958 联调修正：后端 `GET /channels` 的 data 是 `{list: [...]}` 包装对象
 * （与 `/episodes/history` 的 HistoryDto 口径一致），不是裸数组；
 * 直接声明 List<ChannelDto> 会抛 SerializationException 并被上游
 * runCatching 静默吞掉，导致频道表为空、首页“今日”恒为空态。
 */
@Serializable
data class ChannelListDto(
    val list: List<ChannelDto> = emptyList(),
)

@Serializable
data class EpisodeDto(
    val id: Int = 0,
    val date: String? = null,
    val title: String = "",
    /** 后端单位是秒（Episode.duration 列注释），映射层 ×1000 转毫秒。 */
    val duration: Int = 0,
    @SerialName("audio_url") val audioUrl: String? = null,
    @SerialName("hls_url") val hlsUrl: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    val categories: List<String> = emptyList(),
    @SerialName("channel_id") val channelId: Int = 0,
    @SerialName("channel_cover") val channelCover: String? = null,
    @SerialName("channel_icon") val channelIcon: String? = null,
    @SerialName("play_count") val playCount: Int = 0,
    /** T09079：后端节目接口返回的评论总数；历史缓存缺失时默认 0。 */
    @SerialName("comment_count") val commentCount: Int = 0,
)

@Serializable
data class HistoryDto(
    val list: List<EpisodeDto> = emptyList(),
    val total: Int = 0,
)

@Serializable
data class SegmentDto(
    val seq: Int = 0,
    val text: String = "",
    @SerialName("start_ms") val startMs: Long = 0,
    @SerialName("end_ms") val endMs: Long = 0,
    @SerialName("cover_url") val coverUrl: String? = null,
)

@Serializable
data class SourceDto(
    val seq: Int = 0,
    val title: String = "",
    val url: String? = null,
    val publisher: String = "",
)

@Serializable
data class ScriptDto(
    /** 整篇文本兜底：segments 缺失时按段落切分。 */
    val script: String? = null,
    val segments: List<SegmentDto> = emptyList(),
    val sources: List<SourceDto> = emptyList(),
    /** 节目级图片集（封面在前、正文顺序、去重且后端截断 9 张；空表示回退正文/分段图）。 */
    val images: List<String> = emptyList(),
)
