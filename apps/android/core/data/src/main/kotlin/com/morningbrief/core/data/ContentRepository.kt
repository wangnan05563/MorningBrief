package com.morningbrief.core.data

import com.morningbrief.core.database.DownloadEntity
import com.morningbrief.core.database.EpisodeEntity
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.DownloadedEpisode
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.EpisodeSource
import com.morningbrief.core.model.PlayProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 内容门面：把 Room 实体映射为 UI 可用的领域模型，页面不直接依赖表结构。
 * 网络刷新由上层在 T06388 接入，当前先保证本地缓存可用。
 */
class ContentRepository(private val local: LocalContentRepository) {
    fun channels(): Flow<List<Channel>> = local.channels().map { rows -> rows.map(::toChannel) }

    fun episodes(): Flow<List<Episode>> = local.episodes().map { rows -> rows.map(::toEpisode) }

    fun episodesOf(channelId: String): Flow<List<Episode>> =
        local.episodesOf(channelId).map { rows -> rows.map(::toEpisode) }

    fun progress(): Flow<List<PlayProgress>> = local.progress().map { rows ->
        rows.map { PlayProgress(it.episodeId, it.positionMs, it.durationMs, it.completed, it.updatedAt) }
    }

    fun favoriteIds(): Flow<Set<String>> = local.favorites().map { rows -> rows.map { it.episodeId }.toSet() }

    fun downloads(): Flow<List<DownloadedEpisode>> = local.downloads().map { rows ->
        rows.map {
            DownloadedEpisode(it.episodeId, it.state, it.bytes, it.totalBytes, it.localUri, it.error)
        }
    }

    fun queueIds(): Flow<List<String>> = local.queue().map { rows -> rows.map { it.episodeId } }

    suspend fun episode(id: String): Episode? = local.episode(id)?.let(::toEpisode)

    suspend fun replaceChannels(channels: List<Channel>) {
        local.replaceChannels(
            channels.map {
                com.morningbrief.core.database.ChannelEntity(
                    id = it.id,
                    name = it.name,
                    type = it.type.raw,
                    coverUrl = it.coverUrl,
                    description = it.description,
                    subscribed = it.subscribed,
                    updatedAt = System.currentTimeMillis(),
                )
            },
        )
    }

    suspend fun replaceEpisodes(episodes: List<Episode>) {
        local.replaceEpisodes(episodes.map(::toEntity))
    }

    suspend fun upsertEpisode(episode: Episode) = local.upsertEpisode(toEntity(episode))

    suspend fun progressOf(episodeId: String): PlayProgress? = local.progressOf(episodeId)?.let {
        PlayProgress(it.episodeId, it.positionMs, it.durationMs, it.completed, it.updatedAt)
    }

    suspend fun saveProgress(progress: PlayProgress, queue: List<String>) {
        local.saveProgress(
            progress = com.morningbrief.core.database.PlayProgressEntity(
                episodeId = progress.episodeId,
                positionMs = progress.positionMs,
                durationMs = progress.durationMs,
                completed = progress.completed,
                updatedAt = progress.updatedAt,
            ),
            queue = queue.mapIndexed { index, id ->
                com.morningbrief.core.database.QueueItemEntity(
                    episodeId = id,
                    position = index,
                    addedAt = progress.updatedAt,
                )
            },
        )
    }

    suspend fun toggleFavorite(episodeId: String): Boolean = local.toggleFavorite(episodeId)

    /** 详情页的「下载」入口先入队；真正的下载/校验由 T06369 的 DownloadWorker 消费 QUEUED。 */
    suspend fun requestDownload(episodeId: String) {
        if (local.downloadOf(episodeId) != null) return
        val now = System.currentTimeMillis()
        local.upsertDownload(
            DownloadEntity(
                episodeId = episodeId,
                state = "QUEUED",
                bytes = 0L,
                totalBytes = 0L,
                updatedAt = now,
            ),
        )
    }

    suspend fun downloadRecord(episodeId: String): com.morningbrief.core.database.DownloadEntity? =
        local.downloadOf(episodeId)

    suspend fun saveDownloadRecord(record: com.morningbrief.core.database.DownloadEntity) =
        local.upsertDownload(record)

    suspend fun updateDownloadState(episodeId: String, state: String, bytes: Long, error: String? = null) =
        local.updateDownloadState(episodeId, state, bytes, error)

    suspend fun removeDownloadRecord(episodeId: String) = local.deleteDownload(episodeId)

    suspend fun completedDownloadBytes(): Long = local.completedDownloadBytes()

    suspend fun allDownloadRecords(): List<com.morningbrief.core.database.DownloadEntity> =
        local.downloads().first()

    private fun toChannel(entity: com.morningbrief.core.database.ChannelEntity): Channel = Channel(
        id = entity.id,
        name = entity.name,
        type = ChannelType.from(entity.type),
        coverUrl = entity.coverUrl,
        description = entity.description,
        subscribed = entity.subscribed,
    )

    private fun toEpisode(entity: EpisodeEntity): Episode = Episode(
        id = entity.id,
        channelId = entity.channelId,
        title = entity.title,
        date = entity.date,
        durationMs = entity.durationMs,
        audioUrl = entity.audioUrl,
        hlsUrl = entity.hlsUrl,
        coverUrl = entity.coverUrl,
        description = entity.description,
        channelType = ChannelType.from(entity.channelType),
        updatedAt = entity.updatedAt,
        script = decodeScript(entity.script),
        sources = decodeSources(entity.sources),
        aiGenerated = entity.aiGenerated,
        aiDisclaimer = entity.aiDisclaimer,
        commentCount = entity.commentCount,
    )

    private fun toEntity(episode: Episode): EpisodeEntity = EpisodeEntity(
        id = episode.id,
        channelId = episode.channelId,
        title = episode.title,
        date = episode.date,
        durationMs = episode.durationMs,
        audioUrl = episode.audioUrl,
        hlsUrl = episode.hlsUrl,
        coverUrl = episode.coverUrl,
        channelType = episode.channelType.raw,
        description = episode.description,
        scriptUpdatedAt = 0L,
        updatedAt = episode.updatedAt,
        script = encodeScript(episode.script),
        sources = encodeSources(episode.sources),
        aiGenerated = episode.aiGenerated,
        aiDisclaimer = episode.aiDisclaimer,
        commentCount = episode.commentCount,
    )

    private fun encodeScript(paragraphs: List<String>): String =
        paragraphs.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(PARAGRAPH_SEPARATOR)

    private fun decodeScript(raw: String): List<String> =
        raw.split(PARAGRAPH_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    private fun encodeSources(sources: List<EpisodeSource>): String = sources.joinToString(SOURCE_ROW_SEPARATOR) { source ->
        listOf(source.title, source.url.orEmpty(), source.publisher).joinToString(SOURCE_FIELD_SEPARATOR)
    }

    private fun decodeSources(raw: String): List<EpisodeSource> {
        if (raw.isBlank()) return emptyList()
        return raw.split(SOURCE_ROW_SEPARATOR).mapNotNull { row ->
            val fields = row.split(SOURCE_FIELD_SEPARATOR)
            val title = fields.firstOrNull()?.trim().orEmpty()
            if (title.isEmpty()) {
                null
            } else {
                EpisodeSource(
                    title = title,
                    url = fields.getOrNull(1)?.takeIf { it.isNotBlank() },
                    publisher = fields.getOrNull(2).orEmpty(),
                )
            }
        }
    }

    private companion object {
        const val PARAGRAPH_SEPARATOR = "\n\n"
        const val SOURCE_FIELD_SEPARATOR = "\u001F"
        const val SOURCE_ROW_SEPARATOR = "\u001E"
    }
}
