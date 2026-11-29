package com.morningbrief.feature.home

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeTodayFlowTest {
    @Test
    fun emitsNewDateAfterMidnightWithoutBusyLooping() = runTest {
        val zone = ZoneId.of("Asia/Shanghai")
        val clock = MutableClock(Instant.parse("2026-11-29T15:59:59Z"), zone)
        val emitted = mutableListOf<LocalDate>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            homeTodayFlow(clock).take(2).toList(emitted)
        }
        runCurrent()
        assertEquals(LocalDate.of(2026, 11, 29), emitted.single())

        clock.current = Instant.parse("2026-11-29T16:00:01Z")
        advanceTimeBy(2_001L)
        runCurrent()

        assertEquals(listOf(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 11, 30)), emitted)
    }
}

private class MutableClock(
    var current: Instant,
    private val zone: ZoneId,
) : Clock() {
    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = MutableClock(current, zone)

    override fun instant(): Instant = current
}
