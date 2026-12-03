package com.morningbrief.core.model

/** 内容域模型：与 Room 实体解耦，避免 UI 直接依赖数据库表结构。 */
data class Channel(
    val id: String,
    val name: String,
    val type: ChannelType,
    val coverUrl: String?,
    val description: String,
    val subscribed: Boolean,
    /** 频道头像（小程序频道页优先；缺省回退 coverUrl，再回退首字占位）。 */
    val iconUrl: String? = null,
)

enum class ChannelType(val raw: String, val label: String) {
    NEWS("news", "新闻"),
    COURSE("course", "课程"),
    AUDIOBOOK("audiobook", "有声书"),
    UNKNOWN("unknown", "其他");

    companion object {
        fun from(raw: String?): ChannelType = entries.firstOrNull { it.raw == raw } ?: UNKNOWN
    }
}

data class Episode(
    val id: String,
    val channelId: String,
    val title: String,
    val date: String,
    val durationMs: Long,
    val audioUrl: String,
    val hlsUrl: String?,
    val coverUrl: String?,
    val description: String,
    val channelType: ChannelType,
    val updatedAt: Long,
    /** 完整文稿按段落存储；空列表代表「本期无文稿」，详情页必须给出说明而非留白。 */
    val script: List<String> = emptyList(),
    /**
     * T06564 听读同步的逐句时间轴。空列表代表「无时间轴」：
     * 详情页只展示静态文稿并隐藏跟随开关，不能按字数臆造时间。
     */
    val scriptCues: List<ScriptCue> = emptyList(),
    val sources: List<EpisodeSource> = emptyList(),
    val aiGenerated: Boolean = true,
    val aiDisclaimer: String? = null,
    val commentCount: Int = 0,
)

data class EpisodeSource(
    val title: String,
    val url: String? = null,
    val publisher: String = "",
)

/** 逐句文稿时间轴；startMs 含、endMs 不含，全部来自内容生产侧，不由客户端估算。 */
data class ScriptCue(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

data class PlayProgress(
    val episodeId: String,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val updatedAt: Long,
)

data class DownloadedEpisode(
    val episodeId: String,
    val state: String,
    val bytes: Long,
    val totalBytes: Long,
    val localUri: String?,
    val error: String? = null,
)
