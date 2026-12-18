package com.morningbrief.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class EpisodeDao {
    @Query("SELECT * FROM episodes ORDER BY date DESC, title ASC")
    abstract fun observeAll(): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE channelId = :channelId ORDER BY date DESC")
    abstract fun observeByChannel(channelId: String): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM episodes WHERE id = :id")
    abstract suspend fun findById(id: String): EpisodeEntity?

    /** FTS5 只给 episodeId，命中顺序回表后由 repository 还原。 */
    @Query("SELECT * FROM episodes WHERE id IN (:ids)")
    abstract suspend fun findByIds(ids: List<String>): List<EpisodeEntity>

    /**
     * LIKE 回退：FTS5 不可用或中文子串切词失效时使用。
     * 1 字符起搜，`ESCAPE '\'` 防止用户输入的 % 和 _ 被当成通配符。
     */
    @Query(
        "SELECT * FROM episodes WHERE " +
            "(title LIKE :pattern ESCAPE '\\' OR description LIKE :pattern ESCAPE '\\' " +
            "OR script LIKE :pattern ESCAPE '\\') " +
            "AND (:channelType IS NULL OR channelType = :channelType) " +
            "ORDER BY date DESC, updatedAt DESC LIMIT :limit OFFSET :offset",
    )
    abstract suspend fun searchLike(
        pattern: String,
        channelType: String?,
        limit: Int,
        offset: Int,
    ): List<EpisodeEntity>

    @Upsert
    abstract suspend fun upsert(episode: EpisodeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(episodes: List<EpisodeEntity>)

    @Query("DELETE FROM episodes")
    abstract suspend fun clear()

    @Query("DELETE FROM episodes WHERE id = :id")
    abstract suspend fun deleteById(id: String)

    @Transaction
    open suspend fun replaceAll(episodes: List<EpisodeEntity>) {
        clear()
        insertAll(episodes)
    }
}

@Dao
abstract class ChannelDao {
    @Query("SELECT * FROM channels ORDER BY subscribed DESC, name ASC")
    abstract fun observeAll(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE id = :id")
    abstract suspend fun findById(id: String): ChannelEntity?

    @Upsert
    abstract suspend fun upsert(channel: ChannelEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(channels: List<ChannelEntity>)

    @Query("UPDATE channels SET subscribed = :subscribed, updatedAt = :updatedAt WHERE id = :id")
    abstract suspend fun setSubscribed(id: String, subscribed: Boolean, updatedAt: Long)

    @Query("DELETE FROM channels")
    abstract suspend fun clear()

    @Transaction
    open suspend fun replaceAll(channels: List<ChannelEntity>) {
        clear()
        insertAll(channels)
    }
}

@Dao
abstract class PlaybackDao {
    @Query("SELECT * FROM play_progress WHERE episodeId = :episodeId")
    abstract suspend fun findProgress(episodeId: String): PlayProgressEntity?

    @Query("SELECT * FROM play_progress ORDER BY updatedAt DESC")
    abstract fun observeProgress(): Flow<List<PlayProgressEntity>>

    @Upsert
    abstract suspend fun upsertProgress(progress: PlayProgressEntity)

    @Query("DELETE FROM play_progress WHERE episodeId = :episodeId")
    abstract suspend fun deleteProgress(episodeId: String)

    @Query("SELECT * FROM queue_items ORDER BY position ASC, id ASC")
    abstract fun observeQueue(): Flow<List<QueueItemEntity>>

    @Query("SELECT * FROM queue_items ORDER BY position ASC, id ASC")
    abstract suspend fun readQueue(): List<QueueItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertQueue(items: List<QueueItemEntity>)

    @Query("DELETE FROM queue_items")
    abstract suspend fun clearQueue()

    /**
     * 进度与队列必须同事务落库：播放器切歌时若只写其中一半，重启后会回到旧进度或丢队列。
     */
    @Transaction
    open suspend fun saveProgressAndQueue(progress: PlayProgressEntity, queue: List<QueueItemEntity>) {
        upsertProgress(progress)
        clearQueue()
        insertQueue(queue)
    }
}

@Dao
abstract class FavoriteDao {
    @Query("SELECT * FROM favorites WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    abstract fun observeActive(): Flow<List<FavoriteEntity>>

    /** T06370：多端同步合并需要连墓碑一起读取，不能只看 active 列表。 */
    @Query("SELECT * FROM favorites ORDER BY updatedAt DESC")
    abstract suspend fun allRows(): List<FavoriteEntity>

    @Query("SELECT * FROM favorites WHERE episodeId = :episodeId")
    abstract suspend fun find(episodeId: String): FavoriteEntity?

    @Query("SELECT * FROM favorites WHERE episodeId = :episodeId AND deletedAt IS NULL")
    abstract suspend fun findActive(episodeId: String): FavoriteEntity?

    @Upsert
    abstract suspend fun upsert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites")
    abstract suspend fun clear()

    /**
     * 收藏切换使用 tombstone：取消收藏写 deletedAt 而非物理删除，
     * 离线同步时才能把「取消」这个事实带给服务端。
     */
    @Transaction
    open suspend fun toggle(episodeId: String, now: Long): Boolean {
        val current = find(episodeId)
        return if (current == null || current.deletedAt != null) {
            upsert(
                FavoriteEntity(
                    episodeId = episodeId,
                    createdAt = current?.createdAt ?: now,
                    updatedAt = now,
                    deletedAt = null,
                    dirty = true,
                ),
            )
            true
        } else {
            upsert(current.copy(deletedAt = now, updatedAt = now, dirty = true))
            false
        }
    }
}

@Dao
abstract class DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC, episodeId ASC")
    abstract fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE episodeId = :episodeId")
    abstract suspend fun find(episodeId: String): DownloadEntity?

    @Upsert
    abstract suspend fun upsert(download: DownloadEntity)

    @Query("UPDATE downloads SET state = :state, bytes = :bytes, error = :error, updatedAt = :updatedAt WHERE episodeId = :episodeId")
    abstract suspend fun updateState(
        episodeId: String,
        state: String,
        bytes: Long,
        error: String?,
        updatedAt: Long,
    )

    /** 只更新进度字节，不动 updatedAt，避免下载中每 256KB 把列表项顶到最前。 */
    @Query("UPDATE downloads SET bytes = :bytes WHERE episodeId = :episodeId")
    abstract suspend fun updateProgress(episodeId: String, bytes: Long)

    @Query("DELETE FROM downloads WHERE episodeId = :episodeId")
    abstract suspend fun delete(episodeId: String)

    @Query("SELECT COALESCE(SUM(bytes), 0) FROM downloads WHERE state = 'COMPLETED'")
    abstract suspend fun completedBytes(): Long
}

@Dao
abstract class SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT 10")
    abstract fun observeRecent(): Flow<List<SearchHistoryEntity>>

    @Query("SELECT * FROM search_history ORDER BY searchedAt DESC LIMIT 10")
    abstract suspend fun recent(): List<SearchHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insert(history: SearchHistoryEntity)

    @Query("DELETE FROM search_history")
    abstract suspend fun clear()

    @Transaction
    open suspend fun recordAndTrim(keyword: String, now: Long) {
        insert(SearchHistoryEntity(keyword = keyword.trim(), searchedAt = now))
        val rows = recent()
        rows.drop(10).forEach { row ->
            deleteById(row.id)
        }
    }

    @Query("DELETE FROM search_history WHERE id = :id")
    abstract suspend fun deleteById(id: Long)
}

@Dao
abstract class BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE episodeId = :episodeId ORDER BY positionMs ASC")
    abstract fun observeForEpisode(episodeId: String): Flow<List<BookmarkEntity>>

    @Upsert
    abstract suspend fun upsert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    abstract suspend fun delete(id: String)
}

@Dao
abstract class SyncOpDao {
    @Query("SELECT * FROM sync_ops ORDER BY createdAt ASC")
    abstract suspend fun pending(): List<SyncOpEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insert(op: SyncOpEntity)

    @Query("DELETE FROM sync_ops WHERE id = :id")
    abstract suspend fun delete(id: Long)

    /** T06999：同一 episode 只保留最新一条同类型操作，避免每 15s 进度/收藏反复堆积。 */
    @Query("DELETE FROM sync_ops WHERE type = :type")
    abstract suspend fun deleteByType(type: String)

    @Query("UPDATE sync_ops SET retryCount = retryCount + 1 WHERE id = :id")
    abstract suspend fun incrementRetry(id: Long)

    @Query("DELETE FROM sync_ops")
    abstract suspend fun clear()
}
