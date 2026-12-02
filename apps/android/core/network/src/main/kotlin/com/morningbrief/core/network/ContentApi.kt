package com.morningbrief.core.network

import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * C 端内容接口（契约同小程序 `services/api.js`）。
 * base URL 已含 `/api/v1/`，这里全部用相对路径。
 * 内容接口全部走 [PublicEndpoint] 匿名访问，令牌刷新失败不影响浏览。
 */
interface ContentApi {
    @GET("channels")
    suspend fun channels(): ApiEnvelope<List<ChannelDto>>

    /** 未指定频道时返回全部频道今日最新一期（列表）；未发布时后端返回业务码 2001。 */
    @GET("episodes/today")
    suspend fun today(): ApiEnvelope<List<EpisodeDto>>

    @GET("episodes/history")
    suspend fun history(
        @Query("page") page: Int,
        @Query("size") size: Int,
    ): ApiEnvelope<HistoryDto>

    @GET("episodes/{id}")
    suspend fun episode(@Path("id") id: Int): ApiEnvelope<EpisodeDto>

    @GET("episodes/{id}/script")
    suspend fun script(@Path("id") id: Int): ApiEnvelope<ScriptDto>
}
