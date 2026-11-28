package com.morningbrief.feature.home

import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningQueueTest {
    private val today = "2026-11-28"

    private fun channel(id: String) = Channel(
        id = id,
        name = id,
        type = ChannelType.NEWS,
        coverUrl = null,
        description = "",
        subscribed = true,
    )

    private fun episode(
        id: String,
        channelId: String,
        updatedAt: Long,
        date: String = today,
        audioUrl: String = "https://example.com/$id.mp3",
    ) = Episode(
        id = id,
        channelId = channelId,
        title = id,
        date = date,
        durationMs = 60_000L,
        audioUrl = audioUrl,
        hlsUrl = null,
        coverUrl = null,
        description = "",
        channelType = ChannelType.NEWS,
        updatedAt = updatedAt,
    )

    @Test
    fun buildsAtMostFiveUniqueUnheardUndownloadedEpisodes() {
        val channels = listOf(channel("c1"), channel("c2"), channel("c3"))
        val episodes = listOf(
            episode("queued", "c1", 20),
            episode("done", "c1", 19),
            episode("partial", "c1", 18),
            episode("downloaded", "c1", 17),
            episode("no-source", "c1", 16, audioUrl = ""),
            episode("old", "c1", 15, date = "2026-11-27"),
            episode("g3", "c1", 3),
            episode("g4", "c1", 4),
            episode("g2", "c2", 8),
            episode("g1", "c2", 7),
            episode("g7", "c3", 9),
            episode("g6", "c3", 6),
            episode("g5", "c3", 5),
        )
        val progress = listOf(
            PlayProgress("done", 60_000L, 60_000L, completed = true, updatedAt = 1L),
            PlayProgress("partial", 500L, 60_000L, completed = false, updatedAt = 2L),
        )

        val result = buildMorningQueue(
            episodes = episodes,
            channels = channels,
            progress = progress,
            completedDownloadIds = setOf("downloaded"),
            queueIds = setOf("queued"),
            preferredChannelIds = emptySet(),
            today = today,
        )

        assertEquals(listOf("g4", "g3", "g2", "g1", "g7"), result.map { it.id })
    }

    @Test
    fun preferredChannelsLeadTheQueue() {
        val channels = listOf(channel("c1"), channel("c2"), channel("c3"))
        val episodes = listOf(
            episode("g1", "c1", 30),
            episode("g2", "c2", 20),
            episode("g3", "c3", 10),
        )

        val result = buildMorningQueue(
            episodes = episodes,
            channels = channels,
            progress = emptyList(),
            completedDownloadIds = emptySet(),
            queueIds = emptySet(),
            preferredChannelIds = setOf("c3"),
            today = today,
        )

        assertEquals(listOf("c3", "c1", "c2"), result.map { it.channelId })
    }

    @Test
    fun cellularWithWifiOnlyAutoplayEnqueuesWithoutPlaying() {
        assertFalse(shouldAutoPlayMorningListen(isWifi = false, wifiOnlyAutoplay = true))
        assertTrue(shouldAutoPlayMorningListen(isWifi = true, wifiOnlyAutoplay = true))
        assertTrue(shouldAutoPlayMorningListen(isWifi = false, wifiOnlyAutoplay = false))
    }
}
