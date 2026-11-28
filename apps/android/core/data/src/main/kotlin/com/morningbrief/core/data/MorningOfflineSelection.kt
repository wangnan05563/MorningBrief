package com.morningbrief.core.data

import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import java.time.LocalDate

/**
 * T06565 晨间离线包选单：
 * - 今日速览：与首页一致，取今天除 Hero 外的 3 条，同频道只保留最新一条；
 * - 继续收听：优先沿用播放队列顺序，再按最近播放时间，只取有真实进度且未听完的 3 条；
 * - 两类去重，且都要求有可播放源。
 */
data class MorningOfflineSelection(
    val todayBriefs: List<Episode>,
    val continueEpisodes: List<Episode>,
) {
    val allEpisodes: List<Episode> get() = todayBriefs + continueEpisodes
    val allIds: Set<String> get() = allEpisodes.map { it.id }.toSet()
}

fun selectMorningOfflineEpisodes(
    episodes: List<Episode>,
    progress: List<PlayProgress>,
    queueIds: Collection<String>,
    today: String,
    briefLimit: Int = 3,
    continueLimit: Int = 3,
): MorningOfflineSelection {
    // 与首页 Hero 口径一致：今天最新的节目会占据 Hero，不重复进入今日速览。
    val hero = episodes
        .filter { it.date == today }
        .maxWithOrNull(compareBy<Episode> { it.date }.thenBy { it.updatedAt })
    val briefs = episodes
        .asSequence()
        .filter { it.date == today && it.id != hero?.id }
        .filter { it.hasPlayableSource() }
        .sortedWith(compareByDescending<Episode> { it.date }.thenByDescending { it.updatedAt })
        .distinctBy { it.channelId }
        .take(briefLimit)
        .toList()

    val progressById = progress.associateBy { it.episodeId }
    val continueOrder = buildList {
        queueIds.forEach { add(it) }
        progress.sortedByDescending { it.updatedAt }.forEach { add(it.episodeId) }
    }.distinct()
    val continueEpisodes = continueOrder
        .asSequence()
        .filter { it !in briefs.map(Episode::id) }
        .mapNotNull { progressById[it]?.takeIf { row -> !row.completed && row.positionMs > 0L } }
        .mapNotNull { row -> episodes.firstOrNull { it.id == row.episodeId } }
        .filter { it.hasPlayableSource() }
        .distinctBy { it.id }
        .take(continueLimit)
        .toList()

    return MorningOfflineSelection(todayBriefs = briefs, continueEpisodes = continueEpisodes)
}

/**
 * 清理超过保留天数的旧离线包；没有可解析日期的历史记录保守保留，避免误删。
 */
fun retainMorningOfflineEpisodeIds(
    ids: Collection<String>,
    episodes: List<Episode>,
    keepDays: Int,
    today: String,
): Set<String> {
    val cutoff = LocalDate.parse(today).minusDays(keepDays.toLong())
    return ids.filterTo(mutableSetOf()) { id ->
        val date = episodes.firstOrNull { it.id == id }
            ?.date
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        date == null || !date.isBefore(cutoff)
    }
}

private fun Episode.hasPlayableSource(): Boolean = audioUrl.isNotBlank() || !hlsUrl.isNullOrBlank()
