package com.morningbrief.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 网络层的基础配置。生产与开发环境都必须使用 HTTPS，且 base URL 必须以 `/` 结尾，
 * 否则 Retrofit 会在相对路径拼接时丢掉最后一段路径。
 */
data class NetworkConfig(
    val baseUrl: String,
    val connectTimeoutMillis: Long = DEFAULT_CONNECT_TIMEOUT_MILLIS,
    val readTimeoutMillis: Long = DEFAULT_READ_TIMEOUT_MILLIS,
    val writeTimeoutMillis: Long = DEFAULT_WRITE_TIMEOUT_MILLIS,
    val retryDelaysMillis: List<Long> = DEFAULT_RETRY_DELAYS_MILLIS,
) {
    init {
        require(baseUrl.startsWith("https://", ignoreCase = true)) {
            "API base URL must use HTTPS: $baseUrl"
        }
        require(baseUrl.endsWith('/')) {
            "API base URL must end with '/': $baseUrl"
        }
        val parsed = baseUrl.toHttpUrlOrNull()
        require(parsed != null) { "Invalid API base URL: $baseUrl" }
        require(parsed.isHttps) { "API base URL must use HTTPS: $baseUrl" }
        require(parsed.query == null && parsed.fragment == null) {
            "API base URL must not contain query or fragment: $baseUrl"
        }
        require(connectTimeoutMillis > 0) { "Connect timeout must be positive" }
        require(readTimeoutMillis > 0) { "Read timeout must be positive" }
        require(writeTimeoutMillis > 0) { "Write timeout must be positive" }
        require(retryDelaysMillis.isNotEmpty()) { "At least one retry delay is required" }
        require(retryDelaysMillis.all { it >= 0 }) { "Retry delays must not be negative" }
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MILLIS = 10_000L
        const val DEFAULT_READ_TIMEOUT_MILLIS = 20_000L
        const val DEFAULT_WRITE_TIMEOUT_MILLIS = 20_000L
        val DEFAULT_RETRY_DELAYS_MILLIS: List<Long> = listOf(500L, 1_500L, 4_000L)
    }
}
