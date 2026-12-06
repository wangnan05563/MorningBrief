package com.morningbrief.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameStatsMonitorTest {
    @Test
    fun payloadComputesP95AndJankAgainstRefreshBudget() {
        val payload = frameStatsPayload(listOf(10L, 20L, 40L), refreshRateHz = 60f)

        assertEquals("3", payload?.get("frames"))
        assertEquals("20", payload?.get("p95_ms"))
        assertEquals("1", payload?.get("jank_frames"))
        assertEquals("60.0", payload?.get("refresh_hz"))
    }

    @Test
    fun tighterRefreshRateCountsMoreJankFrames() {
        val payload = frameStatsPayload(listOf(20L, 40L, 100L), refreshRateHz = 60f)

        assertEquals("40", payload?.get("p95_ms"))
        assertEquals("2", payload?.get("jank_frames"))
    }

    @Test
    fun emptyBatchHasNoPayload() {
        assertNull(frameStatsPayload(emptyList(), refreshRateHz = 60f))
    }
}
