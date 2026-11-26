package com.morningbrief.core.network

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Call
import retrofit2.Retrofit
import retrofit2.http.GET

class AuthInterceptorTest {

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
    fun `adds bearer token to a protected request`() {
        server.enqueue(MockResponse().setBody("ok"))

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(FakeTokenStore(accessValue = "access-1")))
            .build()

        client.newCall(
            Request.Builder().url(server.url("/api/v1/protected")).build(),
        ).execute().use { response ->
            assertEquals(200, response.code)
        }

        val recorded = server.takeRequest()
        assertEquals("Bearer access-1", recorded.getHeader("Authorization"))
    }

    @Test
    fun `does not attach token to public endpoint`() {
        server.enqueue(MockResponse().setBody("ok"))

        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(FakeTokenStore(accessValue = "access-1")))
            .build()
        val retrofit = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .build()
        val api = retrofit.create(PublicApi::class.java)

        val response = api.config().execute()
        try {
            assertEquals(200, response.code())
        } finally {
            response.body()?.close()
        }

        val recorded = server.takeRequest()
        assertNull(recorded.getHeader("Authorization"))
    }

    private interface PublicApi {
        @PublicEndpoint
        @GET("api/v1/app/config")
        fun config(): Call<ResponseBody>
    }
}
