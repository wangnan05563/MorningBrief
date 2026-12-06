package com.morningbrief.feature.detail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailLoadStatusTest {
    @Test
    fun cachedEpisodeDoesNotUseFullScreenLoading() {
        val status = initialDetailLoadStatus(hasCachedEpisode = true)

        assertFalse(status.loading)
        assertFalse(status.error)
    }

    @Test
    fun missingEpisodeUsesLoadingUntilRemoteReturns() {
        val status = initialDetailLoadStatus(hasCachedEpisode = false)

        assertTrue(status.loading)
        assertFalse(status.error)
    }
}
