package com.morningbrief.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room V1/V2 本地缓存实体。时间统一使用 epoch millis，避免设备时区变化影响排序。
 * `dirty` / tombstone 字段只服务于离线写队列，不代表服务端最终状态。
 */
@Entity(
    tableName = "episodes",
    indices = [Index("channelId"), Index("date")],
)
data class EpisodeEntity(
    @PrimaryKey val id: String,
    val channelId: String,
    val title: String,
    val date: String,
    val durationMs: Long,
    val audioUrl: String,
    val hlsUrl: String? = null,
    val coverUrl: String? = null,
    val channelType: String = "podcast",
    val description: String = "",
    val scriptUpdatedAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** 段落以空行分隔，详情页展开时按段落渲染。 */
    val script: String = "",
    /** T06564 逐句时间轴：start/end/text 以控制字符分隔；空串代表无时间轴。 */
    val scriptCues: String = "",
    /** 来源以 U+001F 分隔字段、U+001E 分隔条目，避免额外建表。 */
    val sources: String = "",
    val aiGenerated: Boolean = true,
    val aiDisclaimer: String? = null,
    val commentCount: Int = 0,
)

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String,
    val coverUrl: String? = null,
    val description: String = "",
    val subscribed: Boolean = false,
    val updatedAt: Long = 0L,
)

@Entity(tableName = "play_progress")
data class PlayProgressEntity(
    @PrimaryKey val episodeId: String,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val updatedAt: Long,
    val dirty: Boolean = true,
    val listenedSeconds: Long = 0L,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val episodeId: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val dirty: Boolean = true,
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val episodeId: String,
    val state: String,
    val bytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localUri: String? = null,
    val quality: String = "standard",
    val error: String? = null,
    /** 入队时间，只用于列表稳定排序；进度/状态更新不得改写。 */
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0L,
    val updatedAt: Long,
)

@Entity(
    tableName = "queue_items",
    indices = [Index(value = ["position"])],
)
data class QueueItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val episodeId: String,
    val position: Int,
    val addedAt: Long,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val keyword: String,
    val searchedAt: Long,
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val episodeId: String,
    val positionMs: Long,
    val note: String,
    val type: String,
    val createdAt: Long,
)

@Entity(tableName = "sync_ops")
data class SyncOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val type: String,
    val payload: String,
    val createdAt: Long,
    val retryCount: Int = 0,
)
