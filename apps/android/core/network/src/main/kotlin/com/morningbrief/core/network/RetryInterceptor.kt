package com.morningbrief.core.network

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

fun interface RetrySleeper {
    fun sleep(millis: Long)
}

object ThreadRetrySleeper : RetrySleeper {
    override fun sleep(millis: Long) {
        try {
            Thread.sleep(millis)
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Retry sleep interrupted", exception)
        }
    }
}

/**
 * GET 请求的指数退避重试：默认 500ms / 1.5s / 4s，最多重试 3 次。
 * 写请求不自动重试，由 sync_ops 队列负责补传（NFR-REL-02）。
 */
class RetryInterceptor(
    private val delaysMillis: List<Long> = NetworkConfig.DEFAULT_RETRY_DELAYS_MILLIS,
    private val sleeper: RetrySleeper = ThreadRetrySleeper,
) : Interceptor {

    init {
        require(delaysMillis.isNotEmpty()) { "At least one retry delay is required" }
        require(delaysMillis.all { it >= 0 }) { "Retry delays must not be negative" }
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") {
            return chain.proceed(request)
        }

        var attempt = 0
        while (true) {
            val response = try {
                chain.proceed(request)
            } catch (exception: IOException) {
                if (attempt >= delaysMillis.size) {
                    throw exception
                }
                null
            }

            if (response != null) {
                if (attempt >= delaysMillis.size || !isRetryable(response.code)) {
                    return response
                }
                response.close()
            }

            sleeper.sleep(delaysMillis[attempt])
            attempt++
        }
    }

    private fun isRetryable(code: Int): Boolean =
        code == 408 || code == 429 || code in 500..599
}
