package com.morningbrief.core.player

import com.morningbrief.core.model.PlayProgress
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * T07177：一次「收听计划」的最小快照。
 *
 * 只保存恢复播放所需的元数据（节目顺序、当前项、进度、倍速、更新时间），
 * 音频地址与详情仍以本地库为准，避免把可能过期的媒体 URL 落盘。
 *
 * 采用逐行文本编码而不是 JSON：字段固定，JVM 单测无需 Android 依赖，
 * 也方便在 DataStore / 日志里直接阅读。V2 起 episode id 以 URL-safe Base64
 * 单行编码，避免 id 内含逗号/换行时破坏协议；解码仍兼容 V1 的逗号分隔格式。
 */
data class ListeningPlan(
    val episodeIds: List<String> = emptyList(),
    val currentIndex: Int = 0,
    val positionMs: Long = 0L,
    val speed: Float = 1f,
    val updatedAt: Long = 0L,
) {
    fun normalized(): ListeningPlan {
        val ids = episodeIds.filter { it.isNotBlank() }.distinct()
        return copy(
            episodeIds = ids,
            currentIndex = if (ids.isEmpty()) 0 else currentIndex.coerceIn(0, ids.lastIndex),
            positionMs = positionMs.coerceAtLeast(0L),
            speed = speed.takeIf { it in 0.5f..3.0f } ?: 1f,
        )
    }

    /**
     * 恢复时若 Room 进度比计划快照更新，以 Room 为准，避免旧计划把进度拉回去。
     * 计划缺少 updatedAt（旧版/V1）时视为最旧，优先使用 Room 的进度。
     */
    fun resolvedPositionMs(progress: PlayProgress?): Long =
        if (progress != null && progress.updatedAt > updatedAt) {
            progress.positionMs.coerceAtLeast(0L)
        } else {
            positionMs
        }

    fun encode(): String = buildString {
        append(VERSION).append('\n')
        append(currentIndex).append('\n')
        append(positionMs).append('\n')
        append(speed).append('\n')
        append(updatedAt).append('\n')
        append(episodeIds.joinToString(",") { id -> encodeId(id) })
    }

    companion object {
        const val VERSION = 2
        private const val LEGACY_VERSION = 1

        fun decode(raw: String?): ListeningPlan? {
            if (raw.isNullOrBlank()) return null
            val lines = raw.split('\n')
            if (lines.size < 6) return null
            val version = lines[0].trim().toIntOrNull() ?: return null
            if (version != VERSION && version != LEGACY_VERSION) return null
            val index = lines[1].trim().toIntOrNull() ?: return null
            val position = lines[2].trim().toLongOrNull() ?: return null
            val speed = lines[3].trim().toFloatOrNull() ?: return null
            val updatedAt = lines[4].trim().toLongOrNull() ?: 0L
            val ids = if (version == VERSION) {
                decodeIdsV2(lines[5])
            } else {
                lines[5].split(',').map { it.trim() }.filter { it.isNotBlank() }
            } ?: return null
            if (ids.isEmpty()) return null
            return ListeningPlan(ids, index, position, speed, updatedAt).normalized()
        }

        private fun encodeId(id: String): String =
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(id.toByteArray(StandardCharsets.UTF_8))

        private fun decodeIdsV2(raw: String): List<String>? {
            if (raw.isBlank()) return emptyList()
            return raw.split(',').map { token ->
                runCatching {
                    String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8)
                }.getOrNull() ?: return null
            }.filter { it.isNotBlank() }
        }
    }
}
