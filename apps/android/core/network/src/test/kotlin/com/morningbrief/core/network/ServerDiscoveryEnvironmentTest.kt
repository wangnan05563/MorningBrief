package com.morningbrief.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

/** T07010：debug 测试链路与生产候选的隔离策略。 */
class ServerDiscoveryEnvironmentTest {
    @Test
    fun debugDoesNotRaceProductionByDefault() = runBlocking {
        val testServer = MockWebServer().apply { start() }
        val prodServer = MockWebServer().apply { start() }
        try {
            testServer.enqueue(MockResponse().setResponseCode(200))
            prodServer.enqueue(MockResponse().setResponseCode(200))
            val discovery = ServerDiscovery(
                store = MemoryStore(),
                isDebugBuild = true,
                prodBaseUrls = listOf(prodServer.url("/api/v1/").toString()),
                allowProdFallbackInDebug = false,
                testBaseUrl = testServer.url("/api/v1/").toString(),
            )

            val winner = discovery.discover()
            assertEquals(testServer.url("/api/v1/").toString(), winner)
            assertEquals(1, testServer.requestCount)
            assertEquals(0, prodServer.requestCount)
        } finally {
            testServer.shutdown()
            prodServer.shutdown()
        }
    }

    @Test
    fun debugCanOptIntoProductionFallback() = runBlocking {
        val testServer = MockWebServer().apply { start() }
        val prodServer = MockWebServer().apply { start() }
        try {
            testServer.enqueue(MockResponse().setResponseCode(503))
            prodServer.enqueue(MockResponse().setResponseCode(200))
            val discovery = ServerDiscovery(
                store = MemoryStore(),
                isDebugBuild = true,
                prodBaseUrls = listOf(prodServer.url("/api/v1/").toString()),
                allowProdFallbackInDebug = true,
                testBaseUrl = testServer.url("/api/v1/").toString(),
            )

            val winner = discovery.discover()
            assertEquals(prodServer.url("/api/v1/").toString(), winner)
            assertEquals(1, prodServer.requestCount)
        } finally {
            testServer.shutdown()
            prodServer.shutdown()
        }
    }

    private class MemoryStore : DiscoveryPreferenceStore {
        private var manual: String? = null
        private var lastSuccess: String? = null

        override suspend fun manualBaseUrl(): String? = manual
        override suspend fun setManualBaseUrl(url: String?) { manual = url }
        override suspend fun lastSuccessBaseUrl(): String? = lastSuccess
        override suspend fun setLastSuccessBaseUrl(url: String) { lastSuccess = url }
    }
}
