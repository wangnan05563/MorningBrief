package com.morningbrief.feature.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class DetailFocusScrollTest {
    @Test
    fun scrollFractionNormalizesAndClamps() {
        assertEquals(0f, focusScrollFraction(value = 0, maxValue = 0))
        assertEquals(0f, focusScrollFraction(value = 0, maxValue = 1_000))
        assertEquals(0.5f, focusScrollFraction(value = 500, maxValue = 1_000))
        assertEquals(1f, focusScrollFraction(value = 1_200, maxValue = 1_000))
    }
}
