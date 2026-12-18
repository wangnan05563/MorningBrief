package com.morningbrief.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

/** T06370：安卓 App 配对码登录与多端同步契约（对应后端 /api/v1/auth/app/pair 与 sync 接口）。 */
@Serializable
data class PairCreateRequest(
    @SerialName("device_name") val deviceName: String,
    @SerialName("device_model") val deviceModel: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("device_id") val deviceId: String? = null,
)

@Serializable
data class PairCreateResponse(
    @SerialName("pair_id") val pairId: String,
    @SerialName("pair_code") val pairCode: String,
    @SerialName("expires_in") val expiresInSeconds: Long,
    @SerialName("poll_token") val pollToken: String,
)

@Serializable
data class PairPollRequest(
    @SerialName("pair_id") val pairId: String,
    @SerialName("poll_token") val pollToken: String,
)

@Serializable
data class PairUserDto(
    val openid: String = "",
    val nickname: String = "",
    val avatar: String = "",
)

@Serializable
data class PairPollResponse(
    val status: String,
    @SerialName("pair_id") val pairId: String = "",
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresInSeconds: Long? = null,
    val user: PairUserDto? = null,
)

@Serializable
data class PairingFavoriteDto(
    @SerialName("episode_id") val episodeId: Int,
    @SerialName("created_at") val createdAt: Long = 0,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("deleted_at") val deletedAt: Long? = null,
)

@Serializable
data class PairingProgressDto(
    @SerialName("episode_id") val episodeId: Int,
    @SerialName("position_ms") val positionMs: Long = 0,
    @SerialName("duration_ms") val durationMs: Long = 0,
    val completed: Boolean = false,
    @SerialName("updated_at") val updatedAt: Long = 0,
    @SerialName("listened_seconds") val listenedSeconds: Long = 0,
)

@Serializable
data class PairingSnapshotDto(
    val favorites: List<PairingFavoriteDto> = emptyList(),
    val progress: List<PairingProgressDto> = emptyList(),
)

interface PairingApi {
    @PublicEndpoint
    @POST("auth/app/pair/create")
    suspend fun create(@Body request: PairCreateRequest): ApiEnvelope<PairCreateResponse>

    @PublicEndpoint
    @POST("auth/app/pair/poll")
    suspend fun poll(@Body request: PairPollRequest): ApiEnvelope<PairPollResponse>

    @GET("auth/app/sync/snapshot")
    suspend fun snapshot(): ApiEnvelope<PairingSnapshotDto>
}