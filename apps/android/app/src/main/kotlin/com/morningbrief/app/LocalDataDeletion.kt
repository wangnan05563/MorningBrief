package com.morningbrief.app

import android.content.Context
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.player.PlayerController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 删除本地数据的应用级事务。
 *
 * 顺序必须是：
 * 1. 取消晨间 WorkManager；
 * 2. 停止并清空播放器（否则 5 秒 ticker 会把进度/队列写回）；
 * 3. 取消并 join 所有下载；
 * 4. 清 DataStore 个人字段 / 加密 token / SharedPreferences；
 * 5. 最后清 Room。
 *
 * 该操作由 Application 的 NonCancellable scope 托管，页面销毁不会中断。
 */
class LocalDataDeletion(
    private val context: Context,
    private val container: AppDataContainer,
    private val player: PlayerController,
) {
    suspend fun deleteAll() {
        MorningOfflineScheduler.cancel(context)

        withContext(Dispatchers.Main.immediate) {
            player.clearQueue()
        }

        container.downloadManager.deleteAllAndJoin()
        container.tokenStore.clear()
        container.settingsRepository.clearPersonalState()

        withContext(Dispatchers.IO) {
            LEGAL_PREFERENCES.forEach { name ->
                context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
            }
            // Room 放在最后：前面任一步失败时仍保留数据库，便于用户重试。
            container.database.clearAllTables()
        }
    }

    private companion object {
        val LEGAL_PREFERENCES = listOf(
            "feedback_local",
            "local_comments",
            "pairing",
            "playback_state",
        )
    }
}
