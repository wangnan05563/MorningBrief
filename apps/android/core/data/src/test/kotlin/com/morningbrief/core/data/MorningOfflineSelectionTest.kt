package com.morningbrief.core.data

import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningOfflineSelectionTest {
    @Test
    fun todayBriefsMatchHomeAndExcludeHero() {
        val episodes = listOf(
            episode("hero", "ch-tech", "2026-11-28", 1_000L),
            episode("news", "ch-news", "2026-11-28", 900L),
            episode("books", "ch-books", "2026-11-28", 800L),
            episode("english", "ch-english", "2026-11-28", 700L),
            episode("news-older", "ch-news", "2026-11-28", 600L),
            episode("yesterday", "ch-news", "2026-11-27", 500L),
        )

        val selection = selectMorningOfflineEpisodes(
            episodes = episodes,
            progress = emptyList(),
            queueIds = emptyList(),
            today = "2026-11-28",
        )

        assertEquals(listOf("news", "books", "english"), selection.todayBriefs.map { it.id })
        assertFalse(selection.todayBriefs.any { it.id == "hero" })
        assertTrue(selection.continueEpisodes.isEmpty())
    }

    @Test
    fun continueUsesQueueOrderThenRecentProgressAndDeduplicatesBriefs() {
        val episodes = listOf(
            episode("hero", "ch-tech", "2026-11-28", 1_000L),
            episode("news", "ch-news", "2026-11-28", 900L),
            episode("books", "ch-books", "2026-11-28", 800L),
            episode("english", "ch-english", "2026-11-28", 700L),
            episode("queued", "ch-tech", "2026-11-27", 600L),
            episode("recent", "ch-news", "2026-11-26", 500L),
            episode("old", "ch-books", "2026-11-25", 400L),
            episode("finished", "ch-english", "2026-11-24", 300L),
        )
        val progress = listOf(
            progress("queued", 10_000L, 1_000L),
            progress("recent", 20_000L, 2_000L),
            progress("old", 15_000L, 3_000L),
            progress("finished", 30_000L, 4_000L, completed = true),
            progress("news", 8_000L, 5_000L),
        )

        val selection = selectMorningOfflineEpisodes(
            episodes = episodes,
            progress = progress,
            queueIds = listOf("queued", "news", "recent"),
            today = "2026-11-28",
        )

        // news 已在今日速览中被去重；queued 按队列优先，其余按最近播放时间。
        assertEquals(listOf("queued", "recent", "old"), selection.continueEpisodes.map { it.id })
    }

    @Test
    fun missingProgressOrPlayableSourceIsNotSelected() {
        val episodes = listOf(
            episode("silent", "ch-news", "2026-11-26", 500L, audioUrl = ""),
            episode("no-progress", "ch-tech", "2026-11-25", 400L),
        )
        val progress = listOf(progress("silent", 10_000L, 1_000L))

        val selection = selectMorningOfflineEpisodes(
            episodes = episodes,
            progress = progress,
            queueIds = emptyList(),
            today = "2026-11-28",
        )

        assertTrue(selection.allEpisodes.isEmpty())
    }

    @Test
    fun retentionDropsOnlyEpisodesOlderThanKeepDays() {
        val episodes = listOf(
            episode("today", "ch-news", "2026-11-28", 1_000L),
            episode("edge", "ch-tech", "2026-11-25", 900L),
            episode("old", "ch-books", "2026-11-24", 800L),
        )

        val retained = retainMorningOfflineEpisodeIds(
            ids = listOf("today", "edge", "old", "missing"),
            episodes = episodes,
            keepDays = 3,
            today = "2026-11-28",
        )

        assertEquals(setOf("today", "edge", "missing"), retained)
    }

    private fun episode(
        id: String,
        channelId: String,
        date: String,
        updatedAt: Long,
        audioUrl: String = "asset:///demo_tone.wav",
    ) = Episode(
        id = id,
        channelId = channelId,
        title = id,
        date = date,
        durationMs = 20_000L,
        audioUrl = audioUrl,
        hlsUrl = null,
        coverUrl = null,
        description = "",
        channelType = ChannelType.NEWS,
        updatedAt = updatedAt,
    )

    private fun progress(
        id: String,
        positionMs: Long,
        updatedAt: Long,
        completed: Boolean = false,
    ) = PlayProgress(id, positionMs, 20_000L, completed, updatedAt)
}

