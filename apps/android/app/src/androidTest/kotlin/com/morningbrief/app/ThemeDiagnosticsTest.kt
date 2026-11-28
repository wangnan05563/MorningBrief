package com.morningbrief.app

import com.morningbrief.core.designsystem.ThemeDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeDiagnosticsTest {
    @Test
    fun fallbackEventsAreRecordedAndBounded() {
        ThemeDiagnostics.clear()
        repeat(7) { index ->
            ThemeDiagnostics.recordDynamicColorFallback(
                IllegalStateException("wallpaper palette unavailable #$index"),
            )
        }

        val events = ThemeDiagnostics.recent()
        assertEquals(5, events.size)
        assertTrue(events.last().contains("event=dynamic_color_fallback"))
        assertTrue(events.last().contains("wallpaper palette unavailable #6"))
        ThemeDiagnostics.clear()
    }
}
