package com.morningbrief.core.designsystem

import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun semanticColorsMeetWcagAaForNormalText() {
        val pairs = listOf(
            Triple("light textPrimary/page", LightMorningBriefColors.textPrimary, LightMorningBriefColors.page),
            Triple("light textSecondary/page", LightMorningBriefColors.textSecondary, LightMorningBriefColors.page),
            Triple("light textPrimary/card", LightMorningBriefColors.textPrimary, LightMorningBriefColors.card),
            Triple("light brand/card", LightMorningBriefColors.brand, LightMorningBriefColors.card),
            Triple("light brand/brandSoft", LightMorningBriefColors.brand, LightMorningBriefColors.brandSoft),
            Triple("light heroInk/heroEnd", LightMorningBriefColors.heroInk, LightMorningBriefColors.heroEnd),
            Triple("light onBrand/brand", LightMorningBriefColors.onBrand, LightMorningBriefColors.brand),
            Triple("light heroStart/heroInk", LightMorningBriefColors.heroStart, LightMorningBriefColors.heroInk),
            Triple("light danger/card", LightMorningBriefColors.danger, LightMorningBriefColors.card),
            Triple("light greenInk/card", LightMorningBriefColors.greenInk, LightMorningBriefColors.card),
            Triple("light textPrimary/sunriseSoft", LightMorningBriefColors.textPrimary, LightMorningBriefColors.sunriseSoft),
            Triple("light textSecondary/sunriseSoft", LightMorningBriefColors.textSecondary, LightMorningBriefColors.sunriseSoft),
            Triple("dark textPrimary/card", DarkMorningBriefColors.textPrimary, DarkMorningBriefColors.card),
            Triple("dark textSecondary/page", DarkMorningBriefColors.textSecondary, DarkMorningBriefColors.page),
            Triple("dark textSecondary/card", DarkMorningBriefColors.textSecondary, DarkMorningBriefColors.card),
            Triple("dark brand/card", DarkMorningBriefColors.brand, DarkMorningBriefColors.card),
            Triple("dark brand/brandSoft", DarkMorningBriefColors.brand, DarkMorningBriefColors.brandSoft),
            Triple("dark heroInk/heroEnd", DarkMorningBriefColors.heroInk, DarkMorningBriefColors.heroEnd),
            Triple("dark onBrand/brand", DarkMorningBriefColors.onBrand, DarkMorningBriefColors.brand),
            Triple("dark heroStart/heroInk", DarkMorningBriefColors.heroStart, DarkMorningBriefColors.heroInk),
            Triple("dark danger/card", DarkMorningBriefColors.danger, DarkMorningBriefColors.card),
            Triple("dark textPrimary/sunriseSoft", DarkMorningBriefColors.textPrimary, DarkMorningBriefColors.sunriseSoft),
            Triple("dark textSecondary/sunriseSoft", DarkMorningBriefColors.textSecondary, DarkMorningBriefColors.sunriseSoft),
        )

        pairs.forEach { (name, foreground, background) ->
            val ratio = contrastRatio(foreground, background)
            assertTrue("$name contrast ${"%.2f".format(ratio)} < 4.5", ratio >= 4.5)
        }
    }

    private fun contrastRatio(a: Color, b: Color): Double {
        val hi = max(relativeLuminance(a), relativeLuminance(b))
        val lo = min(relativeLuminance(a), relativeLuminance(b))
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun channel(value: Float): Double {
            val v = value.toDouble()
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}
