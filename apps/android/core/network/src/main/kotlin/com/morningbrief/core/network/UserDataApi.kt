package com.morningbrief.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.POST
import retrofit2.http.Path

/** T06999：播放进度上报，字段与后端 `ProgressRequest` 对齐（单位秒）。 */
@Serializable
data class ProgressReportRequest(
    @SerialName("episode_id") val episodeId: Int,
    val position: Int,
    val duration: Int,
    val completed: Boolean = false,
    @SerialName("listened_seconds") val listenedSeconds: Int = 0,
)

@Serializable
data class FavoriteRequest(
    @SerialName("episode_id") val episodeId: Int,
)

/**
 * 用户数据写接口（需 Bearer）。响应 data 为对象或 null，统一用 [JsonElement]
 * 接收，调用方只判断 `code=0`，不关心具体载荷。
 */
interface UserDataApi {
    @POST("playlogs/progress")
    suspend fun reportProgress(
        @Body request: ProgressReportRequest,
    ): ApiEnvelope<JsonElement?>

    @POST("favorites")
    suspend fun addFavorite(
        @Body request: FavoriteRequest,
    ): ApiEnvelope<JsonElement?>

    @DELETE("favorites/{episodeId}")
    suspend fun removeFavorite(
        @Path("episodeId") episodeId: Int,
    ): ApiEnvelope<JsonElement?>

    /** T06373：频道订阅写穿后端（幂等）。 */
    @POST("subscriptions/channels/{channelId}")
    suspend fun subscribeChannel(
        @Path("channelId") channelId: Int,
    ): ApiEnvelope<JsonElement?>

    @DELETE("subscriptions/channels/{channelId}")
    suspend fun unsubscribeChannel(
        @Path("channelId") channelId: Int,
    ): ApiEnvelope<JsonElement?>
}
