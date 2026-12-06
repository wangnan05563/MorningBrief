package com.morningbrief.core.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 一条本地埋点事件；props 只保存非敏感字符串。 */
data class AnalyticsEvent(
    val name: String,
    val at: Long,
    val props: Map<String, String>,
)

/**
 * T07165：本地优先埋点管线。
 *
 * - 事件先追加到 `filesDir/analytics/events.jsonl`，不依赖网络，启动即可用；
 * - 单文件超过 [MAX_BYTES] 时滚动归档，最多保留 [MAX_ARCHIVES] 份，避免无限增长；
 * - 不采集设备号/账号等敏感字段，仅记录 event + 时间 + 页面/对象等业务属性。
 * - 本地事件日志始终只落本机、不上传；[com.morningbrief.core.datastore.AppSettings.analyticsEnabled]
 *   目前是未来上报 drain 的预留开关，不阻止本地记录。
 * - 后续接入上报 SDK 时，只需在 [track] 里追加 drain 逻辑，事件模型与页面埋点不变。
 */
class AnalyticsTracker(
    context: Context,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dir = File(context.applicationContext.filesDir, "analytics")
    private val file = File(dir, "events.jsonl")
    private val lock = Any()
    private val lastEventAt = HashMap<String, Long>()
    private var rotationBlocked = false
    private var writeFailureLogged = false

    /**
     * 记录事件。[dedupeWindowMs] > 0 时，同事件 + 同业务属性在该窗口内只落一条；
     * 首启漏斗等可能被双击/重组重复触发的埋点应传 10_000。
     */
    fun track(
        name: String,
        props: Map<String, String?> = emptyMap(),
        dedupeWindowMs: Long = 0L,
    ) {
        if (name.isBlank()) return
        val at = now()
        val cleanProps = props.filter { (key, value) -> key.isNotBlank() && !value.isNullOrBlank() }
        val dedupeKey = name + "|" + cleanProps.entries.sortedBy { it.key }
            .joinToString("&") { "${it.key}=${it.value}" }
        synchronized(lock) {
            if (dedupeWindowMs > 0L) {
                val last = lastEventAt[dedupeKey]
                if (last != null && at - last in 0 until dedupeWindowMs) return
                if (lastEventAt.size > MAX_DEDUPE_KEYS) {
                    lastEventAt.entries.removeAll { at - it.value >= dedupeWindowMs }
                }
                lastEventAt[dedupeKey] = at
            }
            val payload = JSONObject().apply {
                put("event", name)
                put("at", at)
                cleanProps.forEach { (key, value) -> put(key, value) }
            }
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                if (file.exists() && file.length() > MAX_BYTES && !rotationBlocked) {
                    rotateLocked()
                }
                file.appendText(payload.toString() + "\n", Charsets.UTF_8)
                writeFailureLogged = false
            }.onFailure { error ->
                // 文件被占用/权限不足时至少留一次诊断，不把埋点失败静默掉。
                if (!writeFailureLogged) {
                    writeFailureLogged = true
                    Log.w(TAG, "analytics event write failed", error)
                }
            }
        }
    }

    fun recent(limit: Int = 200): List<AnalyticsEvent> {
        if (limit <= 0) return emptyList()
        val all = ArrayList<AnalyticsEvent>()
        synchronized(lock) {
            runCatching {
                val archives = (MAX_ARCHIVES downTo 1)
                    .map { File(dir, "events.$it.jsonl") }
                    .filter { it.exists() }
                (archives + file).forEach { source ->
                    if (source.exists()) {
                        source.forEachLine { line ->
                            parse(line)?.let(all::add)
                        }
                    }
                }
            }
        }
        return all.takeLast(limit)
    }

    fun exportText(): String = recent(Int.MAX_VALUE).joinToString("\n") { event ->
        JSONObject().apply {
            put("event", event.name)
            put("at", event.at)
            event.props.forEach { (k, v) -> put(k, v) }
        }.toString()
    }

    private fun rotateLocked() {
        val moved = runCatching {
            val oldest = File(dir, "events.$MAX_ARCHIVES.jsonl")
            Files.deleteIfExists(oldest.toPath())
            for (index in MAX_ARCHIVES - 1 downTo 1) {
                val from = File(dir, "events.$index.jsonl")
                if (from.exists()) {
                    Files.move(
                        from.toPath(),
                        File(dir, "events.${index + 1}.jsonl").toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            }
            if (file.exists()) {
                Files.move(
                    file.toPath(),
                    File(dir, "events.1.jsonl").toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            true
        }.getOrElse { error ->
            // 轮转失败后本轮进程不再反复重试，避免每条事件都触发一次失败的 move。
            rotationBlocked = true
            Log.w(TAG, "analytics rotation failed; keep appending to current file", error)
            false
        }
        if (!moved) rotationBlocked = true
    }

    private fun parse(line: String): AnalyticsEvent? = runCatching {
        val json = JSONObject(line)
        val name = json.optString("event")
        if (name.isBlank()) return@runCatching null
        val props = buildMap {
            json.keys().forEach { key ->
                if (key != "event" && key != "at") put(key, json.optString(key))
            }
        }
        AnalyticsEvent(name = name, at = json.optLong("at"), props = props)
    }.getOrNull()

    companion object {
        private const val TAG = "MorningBriefAnalytics"
        const val MAX_BYTES = 1_048_576L
        const val MAX_ARCHIVES = 3
        private const val MAX_DEDUPE_KEYS = 128
    }
}
