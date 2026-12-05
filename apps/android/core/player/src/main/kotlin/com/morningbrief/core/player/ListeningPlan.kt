package com.morningbrief.core.player

/**
 * T07177：一次「收听计划」的最小快照。
 *
 * 只保存恢复播放所需的元数据（节目顺序、当前项、进度、倍速、更新时间），
 * 音频地址与详情仍以本地库为准，避免把可能过期的媒体 URL 落盘。
 *
 * 采用逐行文本编码而不是 JSON：字段固定、无转义歧义，JVM 单测无需 Android 依赖，
 * 也方便在 DataStore / 日志里直接阅读与兼容旧版本。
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

    fun encode(): String = buildString {
        append(VERSION).append('\n')
        append(currentIndex).append('\n')
        append(positionMs).append('\n')
        append(speed).append('\n')
        append(updatedAt).append('\n')
        append(episodeIds.joinToString(","))
    }

    companion object {
        const val VERSION = 1

        fun decode(raw: String?): ListeningPlan? {
            if (raw.isNullOrBlank()) return null
            val lines = raw.split('\n')
            if (lines.size < 6) return null
            val version = lines[0].trim().toIntOrNull() ?: return null
            if (version != VERSION) return null
            val index = lines[1].trim().toIntOrNull() ?: return null
            val position = lines[2].trim().toLongOrNull() ?: return null
            val speed = lines[3].trim().toFloatOrNull() ?: return null
            val updatedAt = lines[4].trim().toLongOrNull() ?: 0L
            val ids = lines[5].split(',').map { it.trim() }.filter { it.isNotBlank() }
            if (ids.isEmpty()) return null
            return ListeningPlan(ids, index, position, speed, updatedAt).normalized()
        }
    }
}
