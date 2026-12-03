package com.morningbrief.core.network

import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Call
import retrofit2.http.GET

class TokenAuthenticatorTest {

    private lateinit var server: MockWebServer
    private lateinit var clientCertificates: HandshakeCertificates

    @Before
    fun setUp() {
        val heldCertificate = HeldCertificate.Builder()
            .commonName("localhost")
            .addSubjectAlternativeName("localhost")
            .build()
        val serverCertificates = HandshakeCertificates.Builder()
            .heldCertificate(heldCertificate)
            .build()
        clientCertificates = HandshakeCertificates.Builder()
            .addTrustedCertificate(heldCertificate.certificate)
            .build()

        server = MockWebServer()
        server.useHttps(serverCertificates.sslSocketFactory(), false)
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `refreshes once with refresh token and retries original request`() {
        val store = FakeTokenStore(accessValue = "access-1", refreshValue = "refresh-1")
        val failureCount = AtomicInteger()
        val api = createApi(store, AuthFailureHandler { failureCount.incrementAndGet() })

        server.enqueue(jsonResponse(401, """{"code":401,"message":"expired","data":null}"""))
        server.enqueue(
            jsonResponse(
                200,
                """{"code":0,"message":"ok","data":{"access_token":"access-2","refresh_token":"refresh-2","expires_in":7200}}""",
            ),
        )
        server.enqueue(jsonResponse(200, """{"code":0,"message":"ok","data":"secret"}"""))

        val response = api.protectedContent().execute()
        assertTrue(response.isSuccessful)
        assertEquals("secret", response.body()?.requireData())

        assertEquals(0, failureCount.get())
        assertEquals("access-2", store.accessToken())
        assertEquals("refresh-2", store.refreshToken())

        val original = server.takeRequest()
        assertEquals("/api/v1/protected", original.path)
        assertEquals("Bearer access-1", original.getHeader("Authorization"))

        val refresh = server.takeRequest()
        // T06958：AuthApi 路径已改为相对路径 auth/app/refresh（baseUrl 含 /api/v1/，
        // 旧写法会拼出双前缀）；本测试 baseUrl 是 "/"，故最终路径为 /auth/app/refresh。
        assertEquals("/auth/app/refresh", refresh.path)
        assertTrue(refresh.body.readUtf8().contains("\"refresh_token\":\"refresh-1\""))

        val retried = server.takeRequest()
        assertEquals("/api/v1/protected", retried.path)
        assertEquals("Bearer access-2", retried.getHeader("Authorization"))
    }

    @Test
    fun `clears tokens and requests re-pairing when refresh fails`() {
        val store = FakeTokenStore(accessValue = "access-1", refreshValue = "refresh-1")
        val failureCount = AtomicInteger()
        val api = createApi(store, AuthFailureHandler { failureCount.incrementAndGet() })

        server.enqueue(jsonResponse(401, """{"code":401,"message":"expired","data":null}"""))
        server.enqueue(jsonResponse(401, """{"code":401,"message":"refresh expired","data":null}"""))

        val response = api.protectedContent().execute()
        assertEquals(401, response.code())

        assertEquals(1, failureCount.get())
        assertNull(store.accessToken())
        assertNull(store.refreshToken())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `does not refresh twice when retried request is still unauthorized`() {
        val store = FakeTokenStore(accessValue = "access-1", refreshValue = "refresh-1")
        val failureCount = AtomicInteger()
        val api = createApi(store, AuthFailureHandler { failureCount.incrementAndGet() })

        server.enqueue(jsonResponse(401, """{"code":401,"message":"expired","data":null}"""))
        server.enqueue(
            jsonResponse(
                200,
                """{"code":0,"message":"ok","data":{"access_token":"access-2","refresh_token":"refresh-2"}}""",
            ),
        )
        server.enqueue(jsonResponse(401, """{"code":401,"message":"still unauthorized","data":null}"""))

        val response = api.protectedContent().execute()
        assertEquals(401, response.code())

        assertEquals(1, failureCount.get())
        assertNull(store.accessToken())
        assertNull(store.refreshToken())
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `does not refresh when request had no token`() {
        val store = FakeTokenStore()
        val failureCount = AtomicInteger()
        val api = createApi(store, AuthFailureHandler { failureCount.incrementAndGet() })

        server.enqueue(jsonResponse(401, """{"code":401,"message":"login required","data":null}"""))

        val response = api.protectedContent().execute()
        assertEquals(401, response.code())

        assertEquals(0, failureCount.get())
        assertEquals(1, server.requestCount)
    }

    private fun createApi(store: TokenStore, failureHandler: AuthFailureHandler): TestApi {
        val clientBuilder = OkHttpClient.Builder()
            .sslSocketFactory(
                clientCertificates.sslSocketFactory(),
                clientCertificates.trustManager,
            )
        val networkClient = NetworkClient.create(
            config = NetworkConfig(baseUrl()),
            tokenStore = store,
            authFailureHandler = failureHandler,
            clientBuilder = clientBuilder,
        )
        assertNotNull(networkClient)
        return networkClient.create(TestApi::class.java)
    }

    private fun baseUrl(): String = server.url("/")
        .newBuilder()
        .host("localhost")
        .build()
        .toString()

    private fun jsonResponse(code: Int, body: String): MockResponse =
        MockResponse()
            .setResponseCode(code)
            .setHeader("Content-Type", "application/json")
            .setBody(body)

    private interface TestApi {
        @GET("api/v1/protected")
        fun protectedContent(): Call<ApiEnvelope<String>>
    }
}
