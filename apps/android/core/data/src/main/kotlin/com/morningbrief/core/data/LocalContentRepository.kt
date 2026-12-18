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

    /**
     * T08611：搜索分页。优先 FTS5 前缀索引；索引不可用或没有命中（中文子串不切词）时
     * 回退 LIKE。两条路径都多取 1 条来判断 hasMore，避免 count(*) 再扫一遍全表。
     */
    suspend fun searchEpisodes(
        keyword: String,
        channelType: String? = null,
        limit: Int = 20,
        offset: Int = 0,
    ): SearchPage {
        val normalized = keyword.trim()
        if (normalized.isEmpty()) return SearchPage(emptyList(), hasMore = false)
        val pageSize = limit.coerceAtLeast(1)
        val safeOffset = offset.coerceAtLeast(0)
        val ftsRows = queryFts(normalized, channelType, pageSize + 1, safeOffset)
        if (ftsRows != null) {
            if (ftsRows.isNotEmpty()) {
                return SearchPage(ftsRows.take(pageSize), ftsRows.size > pageSize)
            }
            // 首页零命中说明 FTS 切不出该子串（如中文单字），必须回退 LIKE；
            // 仅在翻页越过 FTS 结果尾部时，返回空页才算合法结果。
            if (safeOffset > 0 && !queryFts(normalized, channelType, 1, 0).isNullOrEmpty()) {
                return SearchPage(emptyList(), hasMore = false)
            }
        }
        val likeRows = database.episodeDao().searchLike(
            pattern = likePattern(normalized),
            channelType = channelType,
            limit = pageSize + 1,
            offset = safeOffset,
        )
        return SearchPage(likeRows.take(pageSize), likeRows.size > pageSize)
    }

    /** 返回 null 表示 FTS5 索引不可用；空列表表示索引可用但没有命中。 */
    private suspend fun queryFts(
        keyword: String,
        channelType: String?,
        limit: Int,
        offset: Int,
    ): List<EpisodeEntity>? {
        val sql = "SELECT s.episodeId FROM episode_search s " +
            "JOIN episodes e ON e.id = s.episodeId " +
            "WHERE episode_search MATCH ? " +
            "AND (? IS NULL OR e.channelType = ?) " +
            "ORDER BY e.date DESC, e.updatedAt DESC LIMIT ? OFFSET ?"
        val ids = runCatching {
            database.openHelper.readableDatabase.query(
                sql,
                arrayOf(ftsQuery(keyword), channelType, channelType, limit, offset),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }
        }.getOrElse { return null }
        if (ids.isEmpty()) return emptyList()
        val byId = database.episodeDao().findByIds(ids).associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    /**
     * FTS5 查询串：按空白拆词，每个词加引号后追加 `*` 做前缀匹配。
     * 引号内的内容会转义双引号，避免用户输入被当成 FTS 运算符。
     */
    internal fun ftsQuery(raw: String): String =
        raw.trim().split(WHITESPACE).filter { it.isNotEmpty() }
            .joinToString(" ") { token -> "\"${token.replace("\"", "\"\"")}\"*" }

    /** LIKE 参数：转义 `\`、`%`、`_`，配合 DAO 的 `ESCAPE '\'`。 */
    internal fun likePattern(raw: String): String {
        val escaped = raw.replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        return "%$escaped%"
    }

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

    /** T06370：包含已删除收藏的 tombstone 行，用于配对后的双向合并。 */
    suspend fun allFavoriteRows(): List<com.morningbrief.core.database.FavoriteEntity> =
        database.favoriteDao().allRows()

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

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}

/** 一页搜索结果；[hasMore] 由「多取 1 条」判定，不额外 count。 */
data class SearchPage(val episodes: List<EpisodeEntity>, val hasMore: Boolean)
