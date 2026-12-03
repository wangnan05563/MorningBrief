package com.morningbrief.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ListenTimeTest {
    @Test
    fun countsNormalPersistInterval() {
        assertEquals(5L, listenedSecondsDelta(previousMs = 10_000L, currentMs = 15_000L))
    }

    @Test
    fun ignoresSeekForwardAndBackward() {
        assertEquals(0L, listenedSecondsDelta(previousMs = 10_000L, currentMs = 40_000L))
        assertEquals(0L, listenedSecondsDelta(previousMs = 40_000L, currentMs = 10_000L))
    }

    @Test
    fun firstProgressDoesNotInventListeningTime() {
        assertEquals(0L, listenedSecondsDelta(previousMs = null, currentMs = 8_000L))
        assertEquals(0L, listenedSecondsDelta(previousMs = 8_000L, currentMs = 8_000L))
    }
}
