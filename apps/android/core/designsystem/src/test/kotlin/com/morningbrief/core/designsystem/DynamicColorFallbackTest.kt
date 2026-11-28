package com.morningbrief.core.designsystem

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicColorFallbackTest {
    @Test
    fun unsupportedSdkKeepsBrandColorAndSkipsProvider() {
        var providerCalled = false
        val scheme = resolveDynamicColorScheme(
            darkTheme = false,
            dynamicColor = true,
            sdkInt = 30,
            dynamicScheme = { providerCalled = true; lightColorScheme() },
        )

        assertFalse(providerCalled)
        assertEquals(MorningBriefColors.BrandBlue, scheme.primary)
        assertEquals(LightColors.background, scheme.background)
    }

    @Test
    fun disabledDynamicColorKeepsBrandColor() {
        var providerCalled = false
        val scheme = resolveDynamicColorScheme(
            darkTheme = false,
            dynamicColor = false,
            sdkInt = 34,
            dynamicScheme = { providerCalled = true; lightColorScheme() },
        )

        assertFalse(providerCalled)
        assertEquals(MorningBriefColors.BrandBlue, scheme.primary)
    }

    @Test
    fun exceptionFallsBackToBrandColorAndReportsDiagnostic() {
        val events = mutableListOf<Throwable>()
        val scheme = resolveDynamicColorScheme(
            darkTheme = false,
            dynamicColor = true,
            sdkInt = 34,
            dynamicScheme = { throw IllegalStateException("wallpaper palette unavailable") },
            onFailure = { events += it },
        )

        assertEquals(MorningBriefColors.BrandBlue, scheme.primary)
        assertEquals(LightColors.background, scheme.background)
        assertEquals(1, events.size)
        assertTrue(events.single() is IllegalStateException)
    }

    @Test
    fun darkExceptionFallsBackToDarkBrandColor() {
        val scheme = resolveDynamicColorScheme(
            darkTheme = true,
            dynamicColor = true,
            sdkInt = 34,
            dynamicScheme = { throw IllegalArgumentException("no palette") },
        )

        assertEquals(Color(0xFF9CC7E8), scheme.primary)
        assertEquals(DarkColors.background, scheme.background)
    }

    @Test
    fun successAppliesDynamicAccentButKeepsBrandBackgroundAndHeroTokens() {
        val dynamic = lightColorScheme(
            primary = Color(0xFF006A6A),
            onPrimary = Color(0xFF000000),
        )
        val scheme = resolveDynamicColorScheme(
            darkTheme = false,
            dynamicColor = true,
            sdkInt = 34,
            dynamicScheme = { dynamic },
        )

        assertEquals(dynamic.primary, scheme.primary)
        assertEquals(dynamic.onPrimary, scheme.onPrimary)
        assertEquals(LightColors.background, scheme.background)
        assertEquals(MorningBriefColors.BrandBlueDark, LightMorningBriefColors.heroEnd)
    }
}
