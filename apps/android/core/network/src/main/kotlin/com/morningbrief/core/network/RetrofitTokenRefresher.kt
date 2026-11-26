package com.morningbrief.core.network

class RetrofitTokenRefresher(
    private val authApi: AuthApi,
) : TokenRefresher {

    override fun refresh(refreshToken: String): TokenPair {
        require(refreshToken.isNotBlank()) { "refresh_token must not be blank" }

        val response = authApi.refresh(RefreshTokenRequest(refreshToken)).execute()
        try {
            if (!response.isSuccessful) {
                throw TokenRefreshException("令牌刷新失败：HTTP ${response.code()}")
            }
            val envelope = response.body()
                ?: throw TokenRefreshException("令牌刷新失败：响应体为空")
            if (!envelope.isSuccess) {
                throw TokenRefreshException("令牌刷新失败：code=${envelope.code}")
            }
            val tokens = envelope.data
                ?: throw TokenRefreshException("令牌刷新失败：响应 data 为空")
            if (tokens.accessToken.isBlank() || tokens.refreshToken.isBlank()) {
                throw TokenRefreshException("令牌刷新失败：响应缺少令牌")
            }
            return tokens
        } finally {
            response.errorBody()?.close()
        }
    }
}
