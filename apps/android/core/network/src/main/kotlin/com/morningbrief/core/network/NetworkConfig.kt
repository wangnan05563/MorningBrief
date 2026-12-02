package com.morningbrief.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 网络层的基础配置。生产与开发环境都必须使用 HTTPS，且 base URL 必须以 `/` 结尾，
 * 否则 Retrofit 会在相对路径拼接时丢掉最后一段路径。
 */
data class NetworkConfig(
    val baseUrl: String,
    /**
     * debug 联调专用：允许 http 明文直连 adb reverse / 局域网开发机。
     * release 必须保持默认 false——生产一律 https，且明文仅限本机/局域网 IP。
     */
    val allowInsecure: Boolean = false,
    val connectTimeoutMillis: Long = DEFAULT_CONNECT_TIMEOUT_MILLIS,
    val readTimeoutMillis: Long = DEFAULT_READ_TIMEOUT_MILLIS,
    val writeTimeoutMillis: Long = DEFAULT_WRITE_TIMEOUT_MILLIS,
    val retryDelaysMillis: List<Long> = DEFAULT_RETRY_DELAYS_MILLIS,
) {
    init {
        if (!allowInsecure) {
            require(baseUrl.startsWith("https://", ignoreCase = true)) {
                "API base URL must use HTTPS: $baseUrl"
            }
        }
        require(baseUrl.endsWith('/')) {
            "API base URL must end with '/': $baseUrl"
        }
        val parsed = baseUrl.toHttpUrlOrNull()
        require(parsed != null) { "Invalid API base URL: $baseUrl" }
        if (!allowInsecure) {
            require(parsed.isHttps) { "API base URL must use HTTPS: $baseUrl" }
        } else {
            // 明文只放行本机与局域网 IP，防止把公网生产地址配置成 http
            require(
                parsed.host == "localhost" ||
                    parsed.host == "127.0.0.1" ||
                    parsed.host.matches(INSECURE_HOST_REGEX),
            ) { "allowInsecure 只允许本机或局域网 IP: $baseUrl" }
        }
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
        private val INSECURE_HOST_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
        const val DEFAULT_CONNECT_TIMEOUT_MILLIS = 10_000L
        const val DEFAULT_READ_TIMEOUT_MILLIS = 20_000L
        const val DEFAULT_WRITE_TIMEOUT_MILLIS = 20_000L
        val DEFAULT_RETRY_DELAYS_MILLIS: List<Long> = listOf(500L, 1_500L, 4_000L)
    }
}
