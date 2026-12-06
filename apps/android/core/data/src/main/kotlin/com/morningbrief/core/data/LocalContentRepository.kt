package com.morningbrief.core.data

import com.morningbrief.core.database.BookmarkEntity
import com.morningbrief.core.database.ChannelEntity
import com.morningbrief.core.database.DownloadEntity
import com.morningbrief.core.database.EpisodeEntity
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.database.PlayProgressEntity
import com.morningbrief.core.database.QueueItemEntity
import com.morningbrief.core.database.SyncOpEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * 本地优先的内容仓库：页面先订阅 Room Flow，拿到缓存立即渲染；
 * 网络刷新由上层调用 [replaceEpisodes]/[replaceChannels] 写入缓存。
 */
class LocalContentRepository(private val database: MorningBriefDatabase) {
    fun episodes(): Flow<List<EpisodeEntity>> = database.episodeDao().observeAll()

    fun episodesOf(channelId: String): Flow<List<EpisodeEntity>> =
        database.episodeDao().observeByChannel(channelId)

    fun channels(): Flow<List<ChannelEntity>> = database.channelDao().observeAll()

    fun favorites(): Flow<List<com.morningbrief.core.database.FavoriteEntity>> =
        database.favoriteDao().observeActive()

    fun downloads(): Flow<List<DownloadEntity>> = database.downloadDao().observeAll()

    fun queue(): Flow<List<QueueItemEntity>> = database.playbackDao().observeQueue()

    fun progress(): Flow<List<PlayProgressEntity>> = database.playbackDao().observeProgress()

    fun searchHistory(): Flow<List<com.morningbrief.core.database.SearchHistoryEntity>> =
        database.searchHistoryDao().observeRecent()

    suspend fun episode(id: String): EpisodeEntity? = database.episodeDao().findById(id)

    suspend fun replaceEpisodes(episodes: List<EpisodeEntity>) {
        database.episodeDao().replaceAll(episodes)
    }

    suspend fun upsertEpisode(episode: EpisodeEntity) {
        database.episodeDao().upsert(episode)
    }

    suspend fun replaceChannels(channels: List<ChannelEntity>) {
        database.channelDao().replaceAll(channels)
    }

    suspend fun setChannelSubscribed(id: String, subscribed: Boolean, now: Long = System.currentTimeMillis()) {
        database.channelDao().setSubscribed(id, subscribed, now)
    }

    suspend fun saveProgress(
        progress: PlayProgressEntity,
        queue: List<QueueItemEntity>,
    ) {
        database.playbackDao().saveProgressAndQueue(progress, queue)
    }

    /** 清空播放队列索引；进度记录保留，避免影响单集历史。 */
    suspend fun clearQueue() = database.playbackDao().clearQueue()

    suspend fun progressOf(episodeId: String): PlayProgressEntity? =
        database.playbackDao().findProgress(episodeId)

    suspend fun queueSnapshot(): List<QueueItemEntity> = database.playbackDao().readQueue()

    suspend fun toggleFavorite(episodeId: String, now: Long = System.currentTimeMillis()): Boolean =
        database.favoriteDao().toggle(episodeId, now)

    suspend fun isFavorite(episodeId: String): Boolean =
        database.favoriteDao().findActive(episodeId) != null

    suspend fun favoriteRows(): List<com.morningbrief.core.database.FavoriteEntity> =
        database.favoriteDao().observeActive().first()

    suspend fun progressRows(): List<PlayProgressEntity> =
        database.playbackDao().observeProgress().first()

    suspend fun upsertFavorite(entity: com.morningbrief.core.database.FavoriteEntity) =
        database.favoriteDao().upsert(entity)

    suspend fun upsertProgress(progress: PlayProgressEntity) =
        database.playbackDao().upsertProgress(progress)

    suspend fun recordSearch(keyword: String, now: Long = System.currentTimeMillis()) {
        database.searchHistoryDao().recordAndTrim(keyword, now)
    }

    suspend fun recentSearches() = database.searchHistoryDao().recent()

    suspend fun clearSearches() = database.searchHistoryDao().clear()

    suspend fun upsertBookmark(bookmark: BookmarkEntity) = database.bookmarkDao().upsert(bookmark)

    suspend fun deleteBookmark(id: String) = database.bookmarkDao().delete(id)

    suspend fun upsertDownload(download: DownloadEntity) = database.downloadDao().upsert(download)

    suspend fun downloadOf(episodeId: String): DownloadEntity? = database.downloadDao().find(episodeId)

    suspend fun updateDownloadState(
        episodeId: String,
        state: String,
        bytes: Long,
        error: String? = null,
    ) {
        database.downloadDao().updateState(episodeId, state, bytes, error, System.currentTimeMillis())
    }

    suspend fun updateDownloadProgress(episodeId: String, bytes: Long) {
        database.downloadDao().updateProgress(episodeId, bytes)
    }

    suspend fun deleteDownload(episodeId: String) = database.downloadDao().delete(episodeId)

    suspend fun completedDownloadBytes(): Long = database.downloadDao().completedBytes()

    suspend fun enqueueSyncOp(type: String, payload: String) {
        database.syncOpDao().insert(
            SyncOpEntity(
                type = type,
                payload = payload,
                createdAt = System.currentTimeMillis(),
            ),
        )
    }

    /** T06999：先删同类型旧项再插入，保证离线队列只保留每个 episode 的最新状态。 */
    suspend fun replaceSyncOp(type: String, payload: String, at: Long) {
        database.syncOpDao().deleteByType(type)
        database.syncOpDao().insert(
            SyncOpEntity(type = type, payload = payload, createdAt = at),
        )
    }

    suspend fun pendingSyncOps(): List<SyncOpEntity> = database.syncOpDao().pending()

    suspend fun deleteSyncOp(id: Long) = database.syncOpDao().delete(id)

    suspend fun incrementSyncRetry(id: Long) = database.syncOpDao().incrementRetry(id)
}
