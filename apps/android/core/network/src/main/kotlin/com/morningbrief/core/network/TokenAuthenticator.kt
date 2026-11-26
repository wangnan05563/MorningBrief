package com.morningbrief.core.network

import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * 401 处理：最多刷新一次令牌并重放原请求。
 *
 * 失败路径会清空本地令牌并触发 [AuthFailureHandler]，宿主应立即跳转重新配对；
 * 已重试过的请求再次 401 时不再刷新，避免 401 循环。
 */
class TokenAuthenticator(
    private val tokenStore: TokenStore,
    private val refresher: TokenRefresher,
    private val authFailureHandler: AuthFailureHandler,
) : Authenticator {

    private val refreshLock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.code != HTTP_UNAUTHORIZED) {
            return null
        }
        val failedRequest = response.request
        val failedAuthorization = failedRequest.header(AuthInterceptor.HEADER_AUTHORIZATION)
            ?: return null
        if (response.priorResponse?.code == HTTP_UNAUTHORIZED) {
            notifyRefreshFailed()
            return null
        }

        val failedToken = failedAuthorization
            .removePrefix(AuthInterceptor.BEARER_PREFIX)
            .trim()
        val currentToken = tokenStore.accessToken()?.trim().orEmpty()
        if (currentToken.isNotEmpty() && currentToken != failedToken) {
            return failedRequest.withBearer(currentToken)
        }

        val refreshedToken = synchronized(refreshLock) {
            val latestToken = tokenStore.accessToken()?.trim().orEmpty()
            if (latestToken.isNotEmpty() && latestToken != failedToken) {
                return@synchronized latestToken
            }

            val refreshToken = tokenStore.refreshToken()?.trim().orEmpty()
            if (refreshToken.isEmpty()) {
                return@synchronized null
            }

            try {
                val tokens = refresher.refresh(refreshToken)
                if (tokens.accessToken.isBlank() || tokens.refreshToken.isBlank()) {
                    throw TokenRefreshException("刷新响应缺少 access_token 或 refresh_token")
                }
                tokenStore.save(tokens)
                tokens.accessToken
            } catch (_: Exception) {
                null
            }
        }

        if (refreshedToken.isNullOrBlank()) {
            notifyRefreshFailed()
            return null
        }
        return failedRequest.withBearer(refreshedToken)
    }

    private fun Request.withBearer(token: String): Request =
        newBuilder()
            .header(AuthInterceptor.HEADER_AUTHORIZATION, "${AuthInterceptor.BEARER_PREFIX}$token")
            .build()

    private fun notifyRefreshFailed() {
        tokenStore.clear()
        runCatching { authFailureHandler.onRefreshFailed() }
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}
