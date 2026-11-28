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
}
