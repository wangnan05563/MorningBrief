package com.morningbrief.core.network

class FakeTokenStore(
    accessValue: String? = null,
    refreshValue: String? = null,
) : TokenStore {

    @Volatile
    private var access: String? = accessValue

    @Volatile
    private var refresh: String? = refreshValue

    override fun accessToken(): String? = access

    override fun refreshToken(): String? = refresh

    override fun save(tokens: TokenPair) {
        access = tokens.accessToken
        refresh = tokens.refreshToken
    }

    override fun clear() {
        access = null
        refresh = null
    }
}
