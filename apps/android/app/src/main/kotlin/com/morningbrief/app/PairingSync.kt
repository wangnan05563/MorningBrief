package com.morningbrief.app

import android.content.Context
import android.os.Build
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.data.BootstrapSummary
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.PairSessionInfo
import kotlinx.coroutines.delay

/**
 * T06370：配对码会话持久化（只存服务端下发的 pairId/code/poll_token 与本地过期时间）。
 * 不存 token：token 由 AppDataContainer.pollPairingSession 在确认后写入加密 TokenStore。
 */
class PairingStore(context: Context) {
    private val prefs = context.getSharedPreferences("pairing", Context.MODE_PRIVATE)

    fun save(info: PairSessionInfo, now: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_PAIR_ID, info.pairId)
            .putString(KEY_CODE, info.pairCode)
            .putString(KEY_POLL_TOKEN, info.pollToken)
            .putLong(KEY_EXPIRES, now + info.expiresInSeconds * 1000L)
            .apply()
    }

    fun currentSession(now: Long = System.currentTimeMillis()): PairingSession? {
        val pairId = prefs.getString(KEY_PAIR_ID, null) ?: return null
        val code = prefs.getString(KEY_CODE, null) ?: return null
        val pollToken = prefs.getString(KEY_POLL_TOKEN, null) ?: return null
        val expires = prefs.getLong(KEY_EXPIRES, 0L)
        return if (expires > now) PairingSession(pairId, code, pollToken, expires) else null
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY_PAIR_ID = "pair_id"
        const val KEY_CODE = "code"
        const val KEY_POLL_TOKEN = "poll_token"
        const val KEY_EXPIRES = "expires"
    }
}

data class PairingSession(
    val pairId: String,
    val code: String,
    val pollToken: String,
    val expiresAt: Long,
)

data class SyncOutcome(
    val favorites: Int,
    val progress: Int,
    val favoritesPushed: Int = 0,
    val progressPushed: Int = 0,
)

sealed class PairingWaitResult {
    data class Synced(val outcome: SyncOutcome, val nickname: String?) : PairingWaitResult()
    data object Expired : PairingWaitResult()
    data class Failed(val message: String) : PairingWaitResult()
}

/**
 * T06370：真实配对链路：
 * 1. createSession 调后端 `/auth/app/pair/create` 生成 6 位码；
 * 2. awaitConfirmation 每秒轮询 `/pair/poll`，确认后拿 token 并由 AppDataContainer 写入 TokenStore；
 * 3. 随后拉 `/sync/snapshot` 调 repository.syncBootstrap 完成双向合并（含墓碑与离线补传）。
 */
class PairingSyncEngine(
    private val container: AppDataContainer,
    private val repository: ContentRepository,
    private val store: PairingStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun createSession(): Result<PairingSession> {
        val version = runCatching { BuildConfig.VERSION_NAME }.getOrDefault("unknown")
        val model = listOf(Build.MANUFACTURER.orEmpty(), Build.MODEL.orEmpty())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        return container.createPairingSession(
            deviceName = model.ifBlank { "Android" },
            deviceModel = "Android ${Build.VERSION.RELEASE.orEmpty()}",
            appVersion = version,
        ).map { info ->
            store.save(info, now())
            PairingSession(
                pairId = info.pairId,
                code = info.pairCode,
                pollToken = info.pollToken,
                expiresAt = now() + info.expiresInSeconds * 1000L,
            )
        }
    }

    suspend fun awaitConfirmation(
        session: PairingSession,
        onTick: (Long) -> Unit = {},
    ): PairingWaitResult {
        while (true) {
            val remaining = session.expiresAt - now()
            if (remaining <= 0L) return PairingWaitResult.Expired
            onTick(remaining)
            val poll = container.pollPairingSession(session.pairId, session.pollToken)
            val result = poll.getOrElse { error ->
                return PairingWaitResult.Failed(error.message ?: "连接服务端失败，请重试")
            }
            when (result.status) {
                "confirmed" -> return completeSync(result.nickname)
                "expired" -> return PairingWaitResult.Expired
                "used" -> return PairingWaitResult.Failed("配对码已使用，请重新生成")
                else -> delay(minOf(1_000L, maxOf(200L, remaining)))
            }
        }
    }

    private suspend fun completeSync(nickname: String?): PairingWaitResult {
        val snapshot = container.fetchPairingSnapshot().getOrElse { error ->
            return PairingWaitResult.Failed(error.message ?: "同步失败，请稍后重试")
        }
        val summary: BootstrapSummary = repository.syncBootstrap(snapshot)
        store.clear()
        return PairingWaitResult.Synced(
            outcome = SyncOutcome(
                favorites = summary.favoritesApplied,
                progress = summary.progressApplied,
                favoritesPushed = summary.favoritesPushed,
                progressPushed = summary.progressPushed,
            ),
            nickname = nickname,
        )
    }

    fun formatCode(session: PairingSession?): String =
        session?.code?.chunked(3)?.joinToString(" ") ?: "— — —"
}