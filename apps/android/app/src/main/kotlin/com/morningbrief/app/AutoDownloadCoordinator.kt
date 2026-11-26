package com.morningbrief.app

import com.morningbrief.core.data.DownloadManager
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.data.SettingsRepository
import kotlinx.coroutines.flow.first

/**
 * T06376 原型：启动时为已订阅频道补齐最新 N 期的下载。
 * 仅 Wi-Fi / 配额 / 空间限制由 DownloadManager 复用现有策略；不做智能清理。
 */
class AutoDownloadCoordinator(
    private val repository: ContentRepository,
    private val settingsRepository: SettingsRepository,
    private val downloadManager: DownloadManager,
) {
    suspend fun run() {
        val settings = settingsRepository.current()
        if (!settings.autoDownloadNew) return
        val channels = repository.channels().first().filter { it.subscribed }
        if (channels.isEmpty()) return
        val episodes = repository.episodes().first()
        val downloads = repository.allDownloadRecords().associateBy { it.episodeId }
        channels.forEach { channel ->
            val channelEpisodes = episodes.filter { it.channelId == channel.id }.sortedByDescending { it.date }
            val keep = channelEpisodes.take(settings.autoDownloadKeepCount)
            keep
                .filter { episode -> downloads[episode.id]?.state != "COMPLETED" && !downloadManager.isActive(episode.id) }
                .forEach { episode -> downloadManager.enqueue(episode.id) }
            // 保留最新 N 期：清理该订阅频道更早的已下载文件，避免无限占用配额。
            channelEpisodes.drop(settings.autoDownloadKeepCount)
                .filter { downloads[it.id]?.state == "COMPLETED" }
                .forEach { downloadManager.delete(it.id) }
        }
    }
}
