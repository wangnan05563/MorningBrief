package com.morningbrief.feature.home

import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress

const val MORNING_QUEUE_LIMIT = 5

/**
 * 一键晨听选单：只取今天、未听、未下载完成、有可播放源的节目；
 * 频道优先级按“偏爱频道 -> 其余频道列表顺序”，同频道按发布时间倒序；排除已在队列的节目。
 */
fun buildMorningQueue(
    episodes: List<Episode>,
    channels: List<Channel>,
    progress: List<PlayProgress>,
    completedDownloadIds: Set<String>,
    queueIds: Collection<String>,
    preferredChannelIds: Set<String>,
    today: String,
): List<Episode> {
    val progressById = progress.associateBy { it.episodeId }
    val channelOrder = buildList {
        channels.filter { it.id in preferredChannelIds }.forEach { add(it.id) }
        channels.filterNot { it.id in preferredChannelIds }.forEach { add(it.id) }
    }.distinct()
    val priorityById = channelOrder.withIndex().associate { (index, id) -> id to index }

    return episodes
        .asSequence()
        .filter { it.date == today }
        .filter { it.id !in queueIds }
        .filter { episode ->
            val row = progressById[episode.id]
            row == null || (!row.completed && row.positionMs <= 0L)
        }
        .filter { it.id !in completedDownloadIds }
        .filter { it.audioUrl.isNotBlank() || !it.hlsUrl.isNullOrBlank() }
        .distinctBy { it.id }
        .sortedWith(
            compareBy<Episode> { priorityById[it.channelId] ?: channelOrder.size }
                .thenByDescending { it.date }
                .thenByDescending { it.updatedAt },
        )
        .take(MORNING_QUEUE_LIMIT)
        .toList()
}

/** 非 Wi-Fi 网络且开启仅 Wi-Fi 自动播放时只入队，不自动播。 */
fun shouldAutoPlayMorningListen(isWifi: Boolean, wifiOnlyAutoplay: Boolean): Boolean =
    isWifi || !wifiOnlyAutoplay
