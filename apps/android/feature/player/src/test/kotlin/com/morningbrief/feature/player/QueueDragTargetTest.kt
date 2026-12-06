package com.morningbrief.feature.player

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueDragTargetTest {
    @Test
    fun smallOffsetKeepsCurrentPosition() {
        assertEquals(2, queueDragTarget(currentIndex = 2, dragOffsetPx = 10f, rowHeightPx = 76f, lastIndex = 4))
    }

    @Test
    fun positiveOffsetRoundsToNearestRowAndClampsAtEnd() {
        assertEquals(4, queueDragTarget(currentIndex = 2, dragOffsetPx = 120f, rowHeightPx = 76f, lastIndex = 4))
        assertEquals(4, queueDragTarget(currentIndex = 2, dragOffsetPx = 900f, rowHeightPx = 76f, lastIndex = 4))
    }

    @Test
    fun negativeOffsetRoundsToNearestRowAndClampsAtStart() {
        assertEquals(1, queueDragTarget(currentIndex = 2, dragOffsetPx = -80f, rowHeightPx = 76f, lastIndex = 4))
        assertEquals(0, queueDragTarget(currentIndex = 2, dragOffsetPx = -900f, rowHeightPx = 76f, lastIndex = 4))
    }

    @Test
    fun invalidRowHeightOrEmptyQueueKeepsCurrentPosition() {
        assertEquals(2, queueDragTarget(currentIndex = 2, dragOffsetPx = 200f, rowHeightPx = 0f, lastIndex = 4))
        assertEquals(0, queueDragTarget(currentIndex = 0, dragOffsetPx = 200f, rowHeightPx = 76f, lastIndex = -1))
    }
}
