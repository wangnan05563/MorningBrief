package com.morningbrief.app

import com.morningbrief.core.datastore.AppSettings
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val profileSyncTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)

internal data class ProfileLocalSummary(
    val todayNewCount: Int,
    val hasAudiobook: Boolean,
    val syncLabel: String,
    val listenMinutes: Long,
    val subscribedChannelCount: Int,
    val favoriteCount: Int,
    val morningEnabled: Boolean,
)

/**
 * 我的页 Hero/面板只依赖这一份汇总，避免 Composable 内散落硬编码，
 * 也便于用固定时区单测「同步时间/今日新增」等本地口径。
 */
internal fun buildProfileLocalSummary(
    settings: AppSettings?,
    channels: List<Channel>,
    episodes: List<Episode>,
    progress: List<PlayProgress>,
    favorites: Set<String>,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): ProfileLocalSummary {
    val todayText = today.toString()
    return ProfileLocalSummary(
        todayNewCount = episodes.count { it.date == todayText },
        hasAudiobook = channels.any { it.type == ChannelType.AUDIOBOOK && it.subscribed },
        syncLabel = settings?.lastSyncAt
            ?.takeIf { it > 0L }
            ?.let { "已同步 ${formatProfileSyncTime(it, zoneId)}" }
            ?: "尚未同步",
        listenMinutes = progress.sumOf { it.positionMs } / 60_000L,
        subscribedChannelCount = channels.count { it.subscribed },
        favoriteCount = favorites.size,
        morningEnabled = settings?.morningOfflineEnabled == true,
    )
}

private fun formatProfileSyncTime(epochMillis: Long, zoneId: ZoneId): String =
    Instant.ofEpochMilli(epochMillis)
        .atZone(zoneId)
        .format(profileSyncTimeFormatter)
