package com.morningbrief.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnalyticsTrackerTest {
    private lateinit var context: Context
    private lateinit var tracker: AnalyticsTracker

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "analytics").deleteRecursively()
        tracker = AnalyticsTracker(context)
    }

    @After
    fun tearDown() {
        File(context.filesDir, "analytics").deleteRecursively()
    }

    @Test
    fun eventsArePersistedLocallyWithBusinessProps() {
        tracker.track("home_hero_click", mapOf("episode_id" to "ep-1", "blank" to " "))
        tracker.track("player_open", mapOf("source" to "mini_player"))

        val events = tracker.recent()

        assertEquals(listOf("home_hero_click", "player_open"), events.map { it.name })
        assertEquals("ep-1", events.first().props["episode_id"])
        assertTrue(!events.first().props.containsKey("blank"))
        assertTrue(events.first().at > 0L)
    }

    @Test
    fun blankEventNameIsIgnoredAndMalformedLinesAreSkipped() {
        tracker.track("   ")
        val file = File(File(context.filesDir, "analytics"), "events.jsonl")
        file.parentFile?.mkdirs()
        file.appendText("not-json\n", Charsets.UTF_8)
        tracker.track("valid_event")

        assertEquals(listOf("valid_event"), tracker.recent().map { it.name })
    }

    @Test
    fun exportTextContainsOneJsonPerLine() {
        tracker.track("onboarding_complete", mapOf("step" to "1"))

        val lines = tracker.exportText().lines().filter { it.isNotBlank() }

        assertEquals(1, lines.size)
        assertTrue(lines.first().contains("\"event\":\"onboarding_complete\""))
    }

    @Test
    fun oversizedEventFileIsRotatedBeforeAppending() {
        val dir = File(context.filesDir, "analytics").apply { mkdirs() }
        File(dir, "events.jsonl").writeText("x".repeat((AnalyticsTracker.MAX_BYTES + 1).toInt()))

        tracker.track("after_rotate")

        assertTrue(File(dir, "events.1.jsonl").exists())
        assertTrue(tracker.recent().any { it.name == "after_rotate" })
    }

    @Test
    fun dedupeWindowSuppressesRepeatedFunnelEvent() {
        var clock = 1_000L
        val funnel = AnalyticsTracker(context, now = { clock })
        File(context.filesDir, "analytics").deleteRecursively()

        funnel.track("onboarding_step", mapOf("step" to "1"), dedupeWindowMs = 10_000L)
        funnel.track("onboarding_step", mapOf("step" to "1"), dedupeWindowMs = 10_000L)
        clock += 10_000L
        funnel.track("onboarding_step", mapOf("step" to "1"), dedupeWindowMs = 10_000L)

        assertEquals(2, funnel.recent().size)
    }
}
