package com.morningbrief.core.data

import com.morningbrief.core.network.ApiException
import java.io.IOException
import java.net.UnknownHostException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentSyncResultTest {
    @Test
    fun connectivityFailuresAreDetectedThroughCauseChain() {
        assertTrue(UnknownHostException("api.local").isConnectivityFailure())
        assertTrue(RuntimeException(IOException("socket closed")).isConnectivityFailure())
        assertFalse(ApiException(code = 500, serverMessage = "server error").isConnectivityFailure())
    }
}
