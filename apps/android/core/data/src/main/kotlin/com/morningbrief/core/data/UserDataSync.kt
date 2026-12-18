package com.morningbrief.core.data

import android.util.Log
import com.morningbrief.core.database.PlayProgressEntity
import com.morningbrief.core.database.SyncOpEntity

/**
 * T06999：本地优先的用户数据同步。
 *
 * - 播放进度：内存节流 15s，完成态立即上报；失败落 sync_ops（同 episode 只留最新一条）。
 * - 收藏：本地 toggle 成功后远端双写；失败落 sync_ops（同 episode 只留最后一次动作）。
 * - 启动时 [flushPending] 重放积压项，成功才删除，失败保留 retryCount 供下次重试。
 *
 * 为什么不用每 5s 的播放 tick 直接打网络：流量与后端写放大都不可接受；节流后
 * 仍能保证「暂停/切集/完播」在 15s 内落远端，离线时由队列兜底。
 */
class UserDataSync(
    private val remote: RemoteUserData?,
    private val local: LocalContentRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lastReportAt = mutableMapOf<String, Long>()

    suspend fun ensureRegistered() {
        remote?.ensureRegistered()
    }

    suspend fun onProgressSaved(progress: PlayProgressEntity) {
        reportProgress(progress, force = false)
    }

    /** T06370：配对后首次合并需要立即把本地更新的进度推给服务端，不受 15s 节流影响。 */
    suspend fun reportProgressNow(progress: PlayProgressEntity) {
        reportProgress(progress, force = true)
    }

    private suspend fun reportProgress(progress: PlayProgressEntity, force: Boolean) {
        val remote = remote ?: return
        val episodeId = progress.episodeId.toIntOrNull() ?: return
        val current = now()
        val last = lastReportAt[progress.episodeId] ?: 0L
        if (!force && !progress.completed && current - last < PROGRESS_INTERVAL_MS) return
        lastReportAt[progress.episodeId] = current

        val payload = listOf(
            progress.positionMs.coerceAtLeast(0L) / 1000,
            progress.durationMs.coerceAtLeast(0L) / 1000,
            if (progress.completed) 1 else 0,
            progress.listenedSeconds.coerceAtLeast(0L),
        ).joinToString(PAYLOAD_SEPARATOR)
        runCatching {
            remote.reportProgress(
                episodeId = episodeId,
                positionSeconds = payloadField(payload, 0),
                durationSeconds = payloadField(payload, 1),
                completed = payloadField(payload, 2) == 1,
                listenedSeconds = payloadField(payload, 3),
            )
        }.onFailure {
            Log.w(TAG, "进度上报失败，转待补传 episode=$episodeId", it)
            runCatching {
                local.replaceSyncOp(type = progressType(progress.episodeId), payload = payload, at = current)
            }
        }
    }

    suspend fun onFavoriteChanged(episodeId: String, favorite: Boolean) {
        val remote = remote ?: return
        val numeric = episodeId.toIntOrNull() ?: return
        runCatching {
            if (favorite) remote.addFavorite(numeric) else remote.removeFavorite(numeric)
        }.onFailure {
            Log.w(TAG, "收藏双写失败，转待补传 episode=$episodeId favorite=$favorite", it)
            runCatching {
                local.replaceSyncOp(
                    type = favoriteType(episodeId),
                    payload = if (favorite) FAVORITE_ADD else FAVORITE_REMOVE,
                    at = now(),
                )
            }
        }
    }

    /** T06373：频道订阅本地优先写穿后端；失败落 sync_ops，启动/恢复后补传。 */
    suspend fun onChannelSubscribedChanged(channelId: String, subscribed: Boolean) {
        val remote = remote ?: return
        val numeric = channelId.toIntOrNull() ?: return
        runCatching {
            if (subscribed) remote.subscribeChannel(numeric) else remote.unsubscribeChannel(numeric)
        }.onFailure {
            Log.w(TAG, "订阅双写失败，转待补传 channel=$channelId subscribed=$subscribed", it)
            runCatching {
                local.replaceSyncOp(
                    type = subscribedType(channelId),
                    payload = if (subscribed) SUBSCRIBE_ADD else SUBSCRIBE_REMOVE,
                    at = now(),
                )
            }
        }
    }

    /** 启动/网络恢复时调用；逐条重放，成功删除、失败保留并累加 retryCount。 */
    suspend fun flushPending() {
        val remote = remote ?: return
        local.pendingSyncOps().forEach { op ->
            val ok = runCatching { replay(remote, op) }.isSuccess
            if (ok) {
                local.deleteSyncOp(op.id)
            } else {
                local.incrementSyncRetry(op.id)
            }
        }
    }

    private suspend fun replay(remote: RemoteUserData, op: SyncOpEntity) {
        when {
            op.type.startsWith(PROGRESS_PREFIX) -> {
                val episodeId = op.type.removePrefix(PROGRESS_PREFIX).toIntOrNull() ?: return
                remote.reportProgress(
                    episodeId = episodeId,
                    positionSeconds = payloadField(op.payload, 0),
                    durationSeconds = payloadField(op.payload, 1),
                    completed = payloadField(op.payload, 2) == 1,
                    listenedSeconds = payloadField(op.payload, 3),
                )
            }

            op.type.startsWith(FAVORITE_PREFIX) -> {
                val episodeId = op.type.removePrefix(FAVORITE_PREFIX).toIntOrNull() ?: return
                if (op.payload == FAVORITE_ADD) remote.addFavorite(episodeId) else remote.removeFavorite(episodeId)
            }

            op.type.startsWith(SUBSCRIBE_PREFIX) -> {
                val channelId = op.type.removePrefix(SUBSCRIBE_PREFIX).toIntOrNull() ?: return
                if (op.payload == SUBSCRIBE_ADD) {
                    remote.subscribeChannel(channelId)
                } else {
                    remote.unsubscribeChannel(channelId)
                }
            }

            else -> Unit
        }
    }

    private fun payloadField(payload: String, index: Int): Int =
        payload.split(PAYLOAD_SEPARATOR).getOrNull(index)?.toIntOrNull() ?: 0

    private fun progressType(episodeId: String) = "$PROGRESS_PREFIX$episodeId"

    private fun favoriteType(episodeId: String) = "$FAVORITE_PREFIX$episodeId"

    private fun subscribedType(channelId: String) = "$SUBSCRIBE_PREFIX$channelId"

    private companion object {
        const val TAG = "MBUserSync"
        const val PROGRESS_INTERVAL_MS = 15_000L
        const val PROGRESS_PREFIX = "progress:"
        const val FAVORITE_PREFIX = "favorite:"
        const val SUBSCRIBE_PREFIX = "subscribe:"
        const val FAVORITE_ADD = "ADD"
        const val FAVORITE_REMOVE = "REMOVE"
        const val SUBSCRIBE_ADD = "ADD"
        const val SUBSCRIBE_REMOVE = "REMOVE"
        const val PAYLOAD_SEPARATOR = "|"
    }
}
