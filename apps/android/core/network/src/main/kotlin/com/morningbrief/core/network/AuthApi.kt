package com.morningbrief.core.network

import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.POST

interface AuthApi {
    /** baseUrl 已含 /api/v1/，这里用相对路径（T06958：原 "api/v1/..." 会拼出双前缀 404）。 */
    @POST("auth/app/refresh")
    fun refresh(@Body request: RefreshTokenRequest): Call<ApiEnvelope<TokenPair>>

    /** T06999：首次匿名设备注册，换取可刷新的 TokenPair。 */
    @PublicEndpoint
    @POST("auth/app/register")
    suspend fun register(@Body request: AppDeviceRegisterRequest): ApiEnvelope<TokenPair>
}
