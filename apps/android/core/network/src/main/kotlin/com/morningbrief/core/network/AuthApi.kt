package com.morningbrief.core.network

import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.POST

interface AuthApi {
    @POST("api/v1/auth/app/refresh")
    fun refresh(@Body request: RefreshTokenRequest): Call<ApiEnvelope<TokenPair>>
}
