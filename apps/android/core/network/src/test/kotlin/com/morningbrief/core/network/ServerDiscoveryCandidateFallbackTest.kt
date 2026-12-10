package com.morningbrief.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerDiscoveryCandidateFallbackTest {
    private class FakeStore(
        private var manual: String? = null,
        private var lastSuccess: String? = null,
    ) : DiscoveryPreferenceStore {
        override suspend fun manualBaseUrl(): String? = manual

        override suspend fun setManualBaseUrl(url: String?) {
            manual = url
        }

        override suspend fun lastSuccessBaseUrl(): String? = lastSuccess

        override suspend fun setLastSuccessBaseUrl(url: String) {
            lastSuccess = url
        }
    }

    private fun server(code: Int, body: String = """{"status":"ok","data":{"lan_ips":[]}}"""): MockWebServer =
        MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    MockResponse().setResponseCode(code).setBody(body)
            }
            start()
        }

    @Test
    fun releaseUsesHealthyProdCandidateWhenFirstIsDown() = runBlocking {
        val dead = server(503)
        val alive = server(200)
        val deadBase = "http://localhost:${dead.port}/api/v1/"
        val aliveBase = "http://localhost:${alive.port}/api/v1/"
        val store = FakeStore(lastSuccess = deadBase)
        try {
            val discovery = ServerDiscovery(
                store = store,
                isDebugBuild = false,
                prodBaseUrls = listOf(deadBase, aliveBase),
            )

            val result = discovery.discover()

            assertEquals(aliveBase, result)
            assertEquals(aliveBase, store.lastSuccessBaseUrl())
        } finally {
            dead.shutdown()
            alive.shutdown()
        }
    }

    @Test
    fun debugRacesProdCandidatesAfterBootstrap() = runBlocking {
        val dead = server(503)
        val alive = server(200)
        val deadBase = "http://localhost:${dead.port}/api/v1/"
        val aliveBase = "http://localhost:${alive.port}/api/v1/"
        try {
            val discovery = ServerDiscovery(
                store = FakeStore(),
                isDebugBuild = true,
                prodBaseUrls = listOf(deadBase, aliveBase),
                allowProdFallbackInDebug = true,
            )

            val result = discovery.discover()

            assertEquals(aliveBase, result)
        } finally {
            dead.shutdown()
            alive.shutdown()
        }
    }

    @Test
    fun releaseFallsBackToFirstProdCandidateWhenAllAreDown() = runBlocking {
        val dead = server(503)
        val deadBase = "http://localhost:${dead.port}/api/v1/"
        try {
            val discovery = ServerDiscovery(
                store = FakeStore(),
                isDebugBuild = false,
                prodBaseUrls = listOf(deadBase),
            )

            val result = discovery.discover()

            assertEquals(deadBase, result)
        } finally {
            dead.shutdown()
        }
    }
}
