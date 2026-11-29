package com.morningbrief.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadQuotaTest {
    @Test
    fun reservedAndCurrentBytesAreAllDeducted() {
        assertEquals(
            200L,
            downloadQuotaLeftBytes(
                limitBytes = 1_000L,
                completedBytes = 300L,
                reservedBytes = 400L,
                currentBytes = 100L,
            ),
        )
    }

    @Test
    fun quotaNeverGoesNegative() {
        assertEquals(
            0L,
            downloadQuotaLeftBytes(
                limitBytes = 1_000L,
                completedBytes = 900L,
                reservedBytes = 500L,
                currentBytes = 0L,
            ),
        )
    }

    @Test
    fun noReservationsLeavesSimpleRemaining() {
        assertEquals(
            700L,
            downloadQuotaLeftBytes(
                limitBytes = 1_000L,
                completedBytes = 300L,
                reservedBytes = 0L,
                currentBytes = 0L,
            ),
        )
    }
}
