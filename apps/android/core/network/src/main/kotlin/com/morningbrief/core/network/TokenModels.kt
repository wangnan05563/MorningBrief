package com.morningbrief.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class TokenPair(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresInSeconds: Long? = null,
)

@Serializable
data class RefreshTokenRequest(
    @SerialName("refresh_token") val refreshToken: String,
)

/** T06999：Android 匿名设备注册请求，device_id 由 SettingsDataStore 稳定生成。 */
@Serializable
data class AppDeviceRegisterRequest(
    @SerialName("device_id") val deviceId: String,
)

/**
 * 令牌存储抽象。实现方负责线程安全，并保证令牌只落在加密存储中（见 NFR-SEC-02）。
 */
interface TokenStore {
    fun accessToken(): String?

    fun refreshToken(): String?

    fun save(tokens: TokenPair)

    fun clear()
}

/**
 * 刷新令牌。实现必须同步执行，因为 OkHttp Authenticator 在阻塞线程上调用。
 */
fun interface TokenRefresher {
    fun refresh(refreshToken: String): TokenPair
}

/**
 * 401 刷新失败后的出口。宿主应在这里清理页面状态并跳转「绑定账号 / 重新配对」。
 */
fun interface AuthFailureHandler {
    fun onRefreshFailed()
}

class TokenRefreshException(message: String, cause: Throwable? = null) : Exception(message, cause)
