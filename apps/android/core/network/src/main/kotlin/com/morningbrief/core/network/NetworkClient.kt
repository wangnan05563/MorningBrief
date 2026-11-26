package com.morningbrief.core.network

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit

class NetworkClient internal constructor(
    private val retrofit: Retrofit,
) {
    fun <T> create(service: Class<T>): T = retrofit.create(service)

    companion object {
        /**
         * 构建网络客户端。认证刷新使用独立的 Base Client，避免 401 -> 刷新 -> 401 的递归拦截。
         *
         * @param clientBuilder 测试可注入自签证书的 SSLSocketFactory；生产使用默认系统 CA。
         */
        fun create(
            config: NetworkConfig,
            tokenStore: TokenStore,
            authFailureHandler: AuthFailureHandler,
            clientBuilder: OkHttpClient.Builder = OkHttpClient.Builder(),
        ): NetworkClient {
            val baseClient = clientBuilder
                .connectTimeout(config.connectTimeoutMillis, TimeUnit.MILLISECONDS)
                .readTimeout(config.readTimeoutMillis, TimeUnit.MILLISECONDS)
                .writeTimeout(config.writeTimeoutMillis, TimeUnit.MILLISECONDS)
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false)
                .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
                .build()

            val json = Json { ignoreUnknownKeys = true }
            val converterFactory = json.asConverterFactory(
                "application/json".toMediaType(),
            )

            val authRetrofit = Retrofit.Builder()
                .baseUrl(config.baseUrl)
                .client(baseClient)
                .addConverterFactory(converterFactory)
                .build()
            val authApi = authRetrofit.create(AuthApi::class.java)
            val refresher = RetrofitTokenRefresher(authApi)

            val authenticatedClient = baseClient.newBuilder()
                .addInterceptor(RetryInterceptor(config.retryDelaysMillis))
                .addInterceptor(AuthInterceptor(tokenStore))
                .authenticator(
                    TokenAuthenticator(
                        tokenStore = tokenStore,
                        refresher = refresher,
                        authFailureHandler = authFailureHandler,
                    ),
                )
                .build()

            val retrofit = Retrofit.Builder()
                .baseUrl(config.baseUrl)
                .client(authenticatedClient)
                .addConverterFactory(converterFactory)
                .build()

            return NetworkClient(retrofit)
        }
    }
}
