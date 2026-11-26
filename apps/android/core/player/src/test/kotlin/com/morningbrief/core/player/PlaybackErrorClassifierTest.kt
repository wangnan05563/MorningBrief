package com.morningbrief.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackErrorClassifierTest {
    @Test
    fun offlineWinsEvenWhenErrorLooksLikeNetworkFailure() {
        val failure = PlaybackErrorClassifier.classify(
            codeName = "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            offline = true,
        )
        assertEquals(PlaybackErrorKind.OFFLINE, failure.kind)
        assertEquals("当前无网络，该节目还没有下载", failure.message)
    }

    @Test
    fun networkErrorIsClassifiedAsNetwork() {
        val failure = PlaybackErrorClassifier.classify(
            codeName = "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
            offline = false,
        )
        assertEquals(PlaybackErrorKind.NETWORK, failure.kind)
    }

    @Test
    fun decodingErrorFallsBackToSource() {
        val failure = PlaybackErrorClassifier.classify(
            codeName = "ERROR_CODE_DECODING_FAILED",
            offline = false,
        )
        assertEquals(PlaybackErrorKind.SOURCE, failure.kind)
    }
}
