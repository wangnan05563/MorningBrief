package com.morningbrief.core.player

import com.morningbrief.core.model.PlayProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningPlanTest {
    @Test
    fun encodeDecodeRoundTripKeepsOrderIndexSpeed() {
        val plan = ListeningPlan(
            episodeIds = listOf("ep-1", "ep-2", "ep-3"),
            currentIndex = 1,
            positionMs = 42_000L,
            speed = 1.25f,
            updatedAt = 1_700_000_000_000L,
        )

        val decoded = ListeningPlan.decode(plan.encode())

        assertEquals(plan, decoded)
    }

    @Test
    fun encodeDecodeHandlesDelimiterAndLineBreakInIds() {
        val ids = listOf("ep,1", "ep\n2", "中文 id")
        val plan = ListeningPlan(
            episodeIds = ids,
            currentIndex = 2,
            positionMs = 1_000L,
            speed = 1f,
            updatedAt = 5L,
        )

        val encoded = plan.encode()
        val decoded = ListeningPlan.decode(encoded)

        assertEquals(ids, decoded?.episodeIds)
        assertEquals(2, decoded?.currentIndex)
        assertTrue(encoded.lineSequence().count() == 6)
    }

    @Test
    fun decodeStillReadsLegacyCommaSeparatedPlan() {
        val decoded = ListeningPlan.decode("1\n1\n9000\n1.0\n7\nep-1,ep-2")

        assertEquals(listOf("ep-1", "ep-2"), decoded?.episodeIds)
        assertEquals(1, decoded?.currentIndex)
        assertEquals(9_000L, decoded?.positionMs)
        assertEquals(7L, decoded?.updatedAt)
    }

    @Test
    fun normalizeClampsIndexSpeedAndDropsBlankIds() {
        val decoded = ListeningPlan.decode(
            ListeningPlan(
                episodeIds = listOf("ep-1", " ", "ep-2"),
                currentIndex = 99,
                positionMs = -5L,
                speed = 8f,
            ).encode(),
        )

        assertEquals(listOf("ep-1", "ep-2"), decoded?.episodeIds)
        assertEquals(1, decoded?.currentIndex)
        assertEquals(0L, decoded?.positionMs)
        assertEquals(1f, decoded?.speed)
    }

    @Test
    fun resolvedPositionUsesNewerRoomProgress() {
        val plan = ListeningPlan(
            episodeIds = listOf("ep-1"),
            positionMs = 10_000L,
            updatedAt = 100L,
        )

        val newer = PlayProgress(
            episodeId = "ep-1",
            positionMs = 30_000L,
            durationMs = 60_000L,
            completed = false,
            updatedAt = 200L,
        )
        val older = newer.copy(positionMs = 5_000L, updatedAt = 50L)

        assertEquals(30_000L, plan.resolvedPositionMs(newer))
        assertEquals(10_000L, plan.resolvedPositionMs(older))
        assertEquals(10_000L, plan.resolvedPositionMs(null))
    }

    @Test
    fun malformedOrEmptyPlanReturnsNull() {
        assertNull(ListeningPlan.decode(null))
        assertNull(ListeningPlan.decode(""))
        assertNull(ListeningPlan.decode("3\n0\n0\n1.0\n0\nep-1"))
        assertNull(ListeningPlan.decode("2\n0\n0\n1.0\n0\n%%%"))
        assertNull(ListeningPlan.decode("2\n0\n0\n1.0\n0\n"))
        assertNull(ListeningPlan.decode("2\nx\n0\n1.0\n0\n%%%"))
    }
}
