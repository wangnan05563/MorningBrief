package com.morningbrief.core.player

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPersistenceTest {
    @Test
    fun clearPersistedPlaybackStateClearsQueueAndPlan() = runBlocking {
        var queueCleared = false
        var planCleared = false

        clearPersistedPlaybackState(
            clearQueue = { queueCleared = true },
            clearPlan = { planCleared = true },
        )

        assertTrue(queueCleared)
        assertTrue(planCleared)
    }

    @Test
    fun clearPersistedPlaybackStateStillClearsPlanWhenQueueClearFails() = runBlocking {
        var planCleared = false

        clearPersistedPlaybackState(
            clearQueue = { throw IOException("queue db busy") },
            clearPlan = { planCleared = true },
        )

        assertTrue(planCleared)
    }

    @Test
    fun clearPersistedPlaybackStateStillClearsQueueWhenPlanClearFails() = runBlocking {
        var queueCleared = false

        clearPersistedPlaybackState(
            clearQueue = { queueCleared = true },
            clearPlan = { throw IOException("settings store busy") },
        )

        assertTrue(queueCleared)
    }
}
