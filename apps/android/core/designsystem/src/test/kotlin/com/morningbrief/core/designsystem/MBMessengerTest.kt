package com.morningbrief.core.designsystem

import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MBMessengerTest {
    private fun messenger(now: () -> Long): MBMessenger = MBMessenger(
        hostState = SnackbarHostState(),
        scope = CoroutineScope(Dispatchers.Unconfined),
        now = now,
    )

    @Test
    fun `same key is suppressed inside ten seconds and allowed after window`() {
        val messenger = messenger { 0L }
        assertTrue(messenger.shouldShow("error:NETWORK", 1_000L))
        assertFalse(messenger.shouldShow("error:NETWORK", 5_000L))
        assertTrue(messenger.shouldShow("error:NETWORK", 11_000L))
    }

    @Test
    fun `different key is not suppressed`() {
        val messenger = messenger { 0L }
        assertTrue(messenger.shouldShow("error:NETWORK", 1_000L))
        assertTrue(messenger.shouldShow("error:SERVER", 2_000L))
    }
}
