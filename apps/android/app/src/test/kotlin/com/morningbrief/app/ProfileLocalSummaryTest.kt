package com.morningbrief.app

import com.morningbrief.core.datastore.AppSettings
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileLocalSummaryTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 11, 29)

    @Test
    fun summaryUsesRealSettingsChannelsEpisodesProgressAndFavorites() {
        val settings = AppSettings(
            lastSyncAt = Instant.parse("2026-11-27T00:01:00Z").toEpochMilli(),
            morningOfflineEnabled = true,
        )
        val channels = listOf(
            channel("ch-books", ChannelType.AUDIOBOOK, subscribed = true),
            channel("ch-news", ChannelType.NEWS, subscribed = true),
            channel("ch-course", ChannelType.COURSE, subscribed = false),
        )
        val episodes = listOf(
            episode("ep-1", today.toString()),
            episode("ep-2", today.toString()),
            episode("ep-3", today.minusDays(1).toString()),
        )
        val progress = listOf(
            progress("ep-1", 90_000L),
            progress("ep-2", 30_000L),
        )
        val favorites = setOf("ep-1", "ep-2", "ep-3")

        val summary = buildProfileLocalSummary(
            settings = settings,
            channels = channels,
            episodes = episodes,
            progress = progress,
            favorites = favorites,
            today = today,
            zoneId = zone,
        )

        assertEquals(2, summary.todayNewCount)
        assertTrue(summary.hasAudiobook)
        assertEquals("本地已保存", summary.syncLabel)
        assertEquals(2L, summary.listenMinutes)
        assertEquals(2, summary.subscribedChannelCount)
        assertEquals(3, summary.favoriteCount)
        assertTrue(summary.morningEnabled)
    }

    @Test
    fun syncLabelUsesServerSyncResultInsteadOfPairingTime() {
        val synced = buildProfileLocalSummary(
            settings = AppSettings(
                lastSyncAt = Instant.parse("2026-11-20T00:00:00Z").toEpochMilli(),
                serverLastSyncAt = Instant.parse("2026-11-27T00:01:00Z").toEpochMilli(),
                serverLastSyncSuccess = true,
            ),
            channels = emptyList(),
            episodes = emptyList(),
            progress = emptyList(),
            favorites = emptySet(),
            today = today,
            zoneId = zone,
        )
        assertEquals("已同步 · 11月27日 08:01", synced.syncLabel)

        val failed = buildProfileLocalSummary(
            settings = AppSettings(
                serverLastSyncAt = Instant.parse("2026-11-27T00:01:00Z").toEpochMilli(),
                serverLastSyncSuccess = false,
            ),
            channels = emptyList(),
            episodes = emptyList(),
            progress = emptyList(),
            favorites = emptySet(),
            today = today,
            zoneId = zone,
        )
        assertEquals("最近同步失败", failed.syncLabel)
    }

    @Test
    fun summaryWithoutSettingsFallsBackToNotSyncedAndMorningOff() {
        val summary = buildProfileLocalSummary(
            settings = null,
            channels = emptyList(),
            episodes = emptyList(),
            progress = emptyList(),
            favorites = emptySet(),
            today = today,
            zoneId = zone,
        )

        assertEquals(0, summary.todayNewCount)
        assertFalse(summary.hasAudiobook)
        assertEquals("尚无同步记录", summary.syncLabel)
        assertEquals(0L, summary.listenMinutes)
        assertEquals(0, summary.subscribedChannelCount)
        assertEquals(0, summary.favoriteCount)
        assertFalse(summary.morningEnabled)
    }

    private fun channel(id: String, type: ChannelType, subscribed: Boolean) = Channel(
        id = id,
        name = id,
        type = type,
        coverUrl = null,
        description = "",
        subscribed = subscribed,
    )

    private fun episode(id: String, date: String) = Episode(
        id = id,
        channelId = "ch-news",
        title = id,
        date = date,
        durationMs = 1_000L,
        audioUrl = "asset:///demo_tone.wav",
        hlsUrl = null,
        coverUrl = null,
        description = "",
        channelType = ChannelType.NEWS,
        updatedAt = 0L,
    )

    private fun progress(id: String, positionMs: Long) = PlayProgress(
        episodeId = id,
        positionMs = positionMs,
        durationMs = 120_000L,
        completed = false,
        updatedAt = 0L,
    )
}
