package com.morningbrief.core.data

import com.morningbrief.core.database.EpisodeEntity
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.DownloadedEpisode
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import kotlinx.coroutines.flow.Flow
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
        rows.map { DownloadedEpisode(it.episodeId, it.state, it.bytes, it.totalBytes, it.localUri) }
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
    )
}
