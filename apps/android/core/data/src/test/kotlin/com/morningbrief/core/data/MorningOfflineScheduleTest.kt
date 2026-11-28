package com.morningbrief.core.data

import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class MorningOfflineScheduleTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun beforeSixThirtyRunsSameDay() {
        val now = ZonedDateTime.of(2026, 11, 28, 5, 0, 0, 0, zone)
        assertEquals(Duration.ofMinutes(90), delayUntilNextMorningOffline(now))
        assertEquals(
            ZonedDateTime.of(2026, 11, 28, 6, 30, 0, 0, zone),
            nextMorningOfflineAt(now),
        )
    }

    @Test
    fun atSixThirtyRunsNextDay() {
        val now = ZonedDateTime.of(2026, 11, 28, 6, 30, 0, 0, zone)
        assertEquals(Duration.ofHours(24), delayUntilNextMorningOffline(now))
        assertEquals(
            ZonedDateTime.of(2026, 11, 29, 6, 30, 0, 0, zone),
            nextMorningOfflineAt(now),
        )
    }

    @Test
    fun lateNightRunsNextMorning() {
        val now = ZonedDateTime.of(2026, 11, 28, 23, 0, 0, 0, zone)
        assertEquals(Duration.ofMinutes(450), delayUntilNextMorningOffline(now))
        assertEquals(
            ZonedDateTime.of(2026, 11, 29, 6, 30, 0, 0, zone),
            nextMorningOfflineAt(now),
        )
    }
}
