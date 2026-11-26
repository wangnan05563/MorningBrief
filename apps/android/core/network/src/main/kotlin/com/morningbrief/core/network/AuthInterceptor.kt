package com.morningbrief.core.network

import okhttp3.Interceptor
import okhttp3.Response
import retrofit2.Invocation

/**
 * 给需要鉴权的请求附加 Bearer Token。
 *
 * - 已显式设置 Authorization 的请求不覆盖调用方意图；
 * - 标注 [PublicEndpoint] 的 Retrofit 方法不附加令牌；
 * - 无令牌时保持原请求，服务端返回 401 后由 TokenAuthenticator 决定是否刷新。
 */
class AuthInterceptor(
    private val tokenStore: TokenStore,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(HEADER_AUTHORIZATION) != null) {
            return chain.proceed(request)
        }
        if (request.isPublicEndpoint()) {
            return chain.proceed(request)
        }
        val token = tokenStore.accessToken()?.trim().orEmpty()
        if (token.isEmpty()) {
            return chain.proceed(request)
        }
        return chain.proceed(
            request.newBuilder()
                .header(HEADER_AUTHORIZATION, "$BEARER_PREFIX$token")
                .build(),
        )
    }

    private fun okhttp3.Request.isPublicEndpoint(): Boolean {
        val method = tag(Invocation::class.java)?.method() ?: return false
        return method.isAnnotationPresent(PublicEndpoint::class.java)
    }

    companion object {
        const val HEADER_AUTHORIZATION = "Authorization"
        const val BEARER_PREFIX = "Bearer "
    }
}
