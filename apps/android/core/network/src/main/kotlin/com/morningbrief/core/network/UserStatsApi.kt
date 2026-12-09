package com.morningbrief.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET

/** T06372：个人中心统计，字段与后端 `/api/v1/users/stats` 对齐。 */
@Serializable
data class UserStatsDto(
    @SerialName("total_listen_seconds") val totalListenSeconds: Int = 0,
    @SerialName("total_listen_episodes") val totalListenEpisodes: Int = 0,
    @SerialName("completed_episodes") val completedEpisodes: Int = 0,
    @SerialName("favorite_count") val favoriteCount: Int = 0,
)

interface UserStatsApi {
    @GET("users/stats")
    suspend fun stats(): ApiEnvelope<UserStatsDto>
}
