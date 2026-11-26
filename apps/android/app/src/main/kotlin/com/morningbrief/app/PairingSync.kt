package com.morningbrief.app

import android.content.Context
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.RemoteFavorite
import com.morningbrief.core.data.RemoteProgress
import com.morningbrief.core.data.RemoteSnapshot
import java.util.Locale
import java.util.Random
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * T06370：配对码会话与同步合并的原型实现。
 * 生产后端未定（PRD Q-09/O-01），本实现把「对端快照」抽成可注入接口；
 * debug 下用本地回环快照验证 6 位码、120 秒有效、合并冲突取最新与离线补传标记。
 */
class PairingStore(context: Context) {
    private val prefs = context.getSharedPreferences("pairing", Context.MODE_PRIVATE)

    fun createSession(now: Long = System.currentTimeMillis()): PairingSession {
        val code = String.format(Locale.US, "%06d", Random().nextInt(1_000_000))
        prefs.edit()
            .putString(KEY_CODE, code)
            .putLong(KEY_EXPIRES, now + VALID_MS)
            .putBoolean(peerKey(code), false)
            .apply()
        return PairingSession(code, now + VALID_MS)
    }

    fun currentSession(): PairingSession? {
        val code = prefs.getString(KEY_CODE, null) ?: return null
        val expires = prefs.getLong(KEY_EXPIRES, 0L)
        return if (expires > System.currentTimeMillis()) PairingSession(code, expires) else null
    }

    fun isPeerConfirmed(code: String): Boolean = prefs.getBoolean(peerKey(code), false)

    /** debug 回环：模拟小程序输入配对码并上传一份对端快照。 */
    fun simulatePeerConfirm(code: String, snapshot: RemoteSnapshot) {
        prefs.edit()
            .putBoolean(peerKey(code), true)
            .putString(snapshotKey(code), snapshot.toJson())
            .apply()
    }

    fun takeSnapshot(code: String): RemoteSnapshot? =
        prefs.getString(snapshotKey(code), null)?.let { raw -> parseRemoteSnapshot(raw) }

    private fun peerKey(code: String) = "peer_$code"
    private fun snapshotKey(code: String) = "snapshot_$code"

    private companion object {
        const val KEY_CODE = "code"
        const val KEY_EXPIRES = "expires"
        const val VALID_MS = 120_000L
    }
}

data class PairingSession(val code: String, val expiresAt: Long)

data class SyncOutcome(val favorites: Int, val progress: Int)

class PairingSyncEngine(
    private val repository: ContentRepository,
    private val store: PairingStore,
) {
    suspend fun awaitPeer(code: String, onTick: (Long) -> Unit = {}): RemoteSnapshot? {
        while (System.currentTimeMillis() < store.currentSession()?.expiresAt ?: 0L) {
            if (store.isPeerConfirmed(code)) return store.takeSnapshot(code)
            onTick((store.currentSession()?.expiresAt ?: 0L) - System.currentTimeMillis())
            delay(1_000)
        }
        return null
    }

    suspend fun merge(snapshot: RemoteSnapshot): SyncOutcome {
        val result = repository.mergeRemote(snapshot)
        return SyncOutcome(result.favoritesApplied, result.progressApplied)
    }

    fun demoSnapshot(): RemoteSnapshot {
        val now = System.currentTimeMillis()
        return RemoteSnapshot(
            favorites = listOf(RemoteFavorite("ep-tech-today", now)),
            progress = listOf(
                RemoteProgress(
                    episodeId = "ep-news-today",
                    positionMs = 12_000,
                    durationMs = 20_000,
                    completed = false,
                    updatedAt = now,
                    listenedSeconds = 12,
                ),
            ),
        )
    }
}

private fun RemoteSnapshot.toJson(): String {
    val root = JSONObject()
    root.put("favorites", JSONArray().also { array ->
        favorites.forEach { favorite ->
            array.put(
                JSONObject()
                    .put("episodeId", favorite.episodeId)
                    .put("updatedAt", favorite.updatedAt)
                    .put("createdAt", favorite.createdAt ?: favorite.updatedAt)
                    .put("deletedAt", favorite.deletedAt ?: JSONObject.NULL),
            )
        }
    })
    root.put("progress", JSONArray().also { array ->
        progress.forEach { item ->
            array.put(
                JSONObject()
                    .put("episodeId", item.episodeId)
                    .put("positionMs", item.positionMs)
                    .put("durationMs", item.durationMs)
                    .put("completed", item.completed)
                    .put("updatedAt", item.updatedAt)
                    .put("listenedSeconds", item.listenedSeconds),
            )
        }
    })
    return root.toString()
}

private fun parseRemoteSnapshot(raw: String): RemoteSnapshot? = runCatching {
    val root = JSONObject(raw)
    val favoritesJson = root.optJSONArray("favorites") ?: JSONArray()
    val progressJson = root.optJSONArray("progress") ?: JSONArray()
    RemoteSnapshot(
        favorites = buildList {
            for (index in 0 until favoritesJson.length()) {
                val item = favoritesJson.getJSONObject(index)
                add(
                    RemoteFavorite(
                        episodeId = item.getString("episodeId"),
                        updatedAt = item.getLong("updatedAt"),
                        createdAt = item.optLong("createdAt").takeIf { it > 0L },
                        deletedAt = if (item.isNull("deletedAt")) null else item.optLong("deletedAt"),
                    ),
                )
            }
        },
        progress = buildList {
            for (index in 0 until progressJson.length()) {
                val item = progressJson.getJSONObject(index)
                add(
                    RemoteProgress(
                        episodeId = item.getString("episodeId"),
                        positionMs = item.getLong("positionMs"),
                        durationMs = item.getLong("durationMs"),
                        completed = item.optBoolean("completed"),
                        updatedAt = item.getLong("updatedAt"),
                        listenedSeconds = item.optLong("listenedSeconds"),
                    ),
                )
            }
        },
    )
}.getOrNull()
