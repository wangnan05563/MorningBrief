package com.morningbrief.core.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun malformedOrEmptyPlanReturnsNull() {
        assertNull(ListeningPlan.decode(null))
        assertNull(ListeningPlan.decode(""))
        assertNull(ListeningPlan.decode("2\n0\n0\n1.0\n0\nep-1"))
        assertNull(ListeningPlan.decode("1\n0\n0\n1.0\n0\n"))
        assertNull(ListeningPlan.decode("1\nx\n0\n1.0\n0\nep-1"))
    }
}
