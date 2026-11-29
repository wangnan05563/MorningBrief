package com.morningbrief.feature.detail

import com.morningbrief.core.model.ScriptCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScriptTimelineTest {
    private val cues = listOf(
        ScriptCue("第一句", 0L, 6_200L),
        ScriptCue("第二句", 6_200L, 13_200L),
        ScriptCue("第三句", 13_200L, 20_000L),
    )

    @Test
    fun emptyTimelineHasNoActiveCue() {
        assertNull(activeScriptCueIndex(emptyList(), 8_000L))
    }

    @Test
    fun boundaryMovesToNextSentenceImmediately() {
        assertEquals(0, activeScriptCueIndex(cues, 0L))
        assertEquals(0, activeScriptCueIndex(cues, 6_199L))
        assertEquals(1, activeScriptCueIndex(cues, 6_200L))
        assertEquals(1, activeScriptCueIndex(cues, 13_199L))
        assertEquals(2, activeScriptCueIndex(cues, 13_200L))
    }

    @Test
    fun positionAfterDurationKeepsLastSentence() {
        assertEquals(2, activeScriptCueIndex(cues, 25_000L))
    }

    @Test
    fun introBeforeFirstCueDoesNotHighlightIt() {
        val delayed = listOf(
            ScriptCue("片头后第一句", 6_000L, 12_000L),
            ScriptCue("第二句", 12_000L, 18_000L),
        )
        assertNull(activeScriptCueIndex(delayed, 0L))
        assertNull(activeScriptCueIndex(delayed, 5_999L))
        assertEquals(0, activeScriptCueIndex(delayed, 6_000L))
    }

    @Test
    fun unsortedCuesAreOrderedBeforeLookup() {
        val unsorted = listOf(
            ScriptCue("第三句", 13_200L, 20_000L),
            ScriptCue("第一句", 0L, 6_200L),
            ScriptCue("第二句", 6_200L, 13_200L),
        )
        assertEquals(0, activeScriptCueIndex(unsorted, 1_000L))
        assertEquals(1, activeScriptCueIndex(unsorted, 7_000L))
        assertEquals(2, activeScriptCueIndex(unsorted, 14_000L))
    }
}
