package com.morningbrief.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningOfflineGateTest {
    @Test
    fun disabledSkipsWithoutRetry() {
        assertEquals(
            MorningOfflineGate.Disabled,
            assessMorningOfflineGate(enabled = false, networkAvailable = true, charging = true, freeBytes = Long.MAX_VALUE),
        )
    }

    @Test
    fun networkAndChargingAreRetryable() {
        val offline = assessMorningOfflineGate(true, networkAvailable = false, charging = true, freeBytes = 2_000_000_000L)
        assertTrue(offline is MorningOfflineGate.Retry)
        assertEquals("网络不可用，等待恢复后重试", (offline as MorningOfflineGate.Retry).reason)

        val unplugged = assessMorningOfflineGate(true, networkAvailable = true, charging = false, freeBytes = 2_000_000_000L)
        assertTrue(unplugged is MorningOfflineGate.Retry)
        assertEquals("设备未充电，等待充电后重试", (unplugged as MorningOfflineGate.Retry).reason)
    }

    @Test
    fun storageBelow500MbIsRetryableWithReason() {
        val gate = assessMorningOfflineGate(
            enabled = true,
            networkAvailable = true,
            charging = true,
            freeBytes = 300L * 1024 * 1024,
        )
        assertTrue(gate is MorningOfflineGate.Retry)
        assertEquals("存储空间不足：剩余 300MB，至少需要 500MB", (gate as MorningOfflineGate.Retry).reason)
    }

    @Test
    fun readyWhenAllConditionsMet() {
        assertEquals(
            MorningOfflineGate.Ready,
            assessMorningOfflineGate(
                enabled = true,
                networkAvailable = true,
                charging = true,
                freeBytes = MORNING_OFFLINE_MIN_FREE_BYTES,
            ),
        )
    }
}
