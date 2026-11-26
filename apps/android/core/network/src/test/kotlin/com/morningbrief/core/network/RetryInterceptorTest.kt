package com.morningbrief.core.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RetryInterceptorTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `retries GET with 500ms and 1500ms delays`() {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(502))
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val sleeper = RecordingSleeper()
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .addInterceptor(RetryInterceptor(sleeper = sleeper))
            .build()

        client.newCall(
            Request.Builder().url(server.url("/api/v1/list")).build(),
        ).execute().use { response ->
            assertEquals(200, response.code)
        }

        assertEquals(listOf(500L, 1_500L), sleeper.delays)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `stops after three GET retries`() {
        repeat(4) { server.enqueue(MockResponse().setResponseCode(500)) }

        val sleeper = RecordingSleeper()
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .addInterceptor(RetryInterceptor(sleeper = sleeper))
            .build()

        client.newCall(
            Request.Builder().url(server.url("/api/v1/list")).build(),
        ).execute().use { response ->
            assertEquals(500, response.code)
        }

        assertEquals(listOf(500L, 1_500L, 4_000L), sleeper.delays)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `does not retry POST`() {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(200))

        val sleeper = RecordingSleeper()
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .addInterceptor(RetryInterceptor(sleeper = sleeper))
            .build()
        val body = """{"name":"test"}""".toRequestBody("application/json".toMediaType())

        client.newCall(
            Request.Builder()
                .url(server.url("/api/v1/write"))
                .post(body)
                .build(),
        ).execute().use { response ->
            assertEquals(500, response.code)
        }

        assertTrue(sleeper.delays.isEmpty())
        assertEquals(1, server.requestCount)
    }

    private class RecordingSleeper : RetrySleeper {
        val delays = mutableListOf<Long>()

        override fun sleep(millis: Long) {
            delays += millis
        }
    }
}
