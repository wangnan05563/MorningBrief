package com.morningbrief.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** T06374：评论后端 DTO 与接口，字段与 `/api/v1/comments` 对齐。 */
@Serializable
data class CommentDto(
    val id: Int,
    @SerialName("episode_id") val episodeId: Int,
    @SerialName("user_name") val userName: String = "匿名听众",
    @SerialName("user_avatar") val userAvatar: String = "",
    val content: String,
    @SerialName("like_count") val likeCount: Int = 0,
    val liked: Boolean = false,
    val mine: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class CommentListDto(
    val total: Int = 0,
    val list: List<CommentDto> = emptyList(),
)

@Serializable
data class CommentCreateRequest(
    @SerialName("episode_id") val episodeId: Int,
    val content: String,
)

@Serializable
data class CommentCreateResult(
    val id: Int,
    @SerialName("episode_id") val episodeId: Int,
    @SerialName("user_name") val userName: String = "匿名听众",
    val content: String,
    @SerialName("like_count") val likeCount: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
)

@Serializable
data class CommentLikeResult(
    val liked: Boolean,
    @SerialName("like_count") val likeCount: Int,
)

@Serializable
data class CommentDeleteResult(
    val deleted: Boolean,
    @SerialName("comment_id") val commentId: Int,
)

interface CommentApi {
    @GET("comments")
    suspend fun list(
        @Query("episode_id") episodeId: Int,
        @Query("page") page: Int = 1,
        @Query("size") size: Int = 50,
    ): ApiEnvelope<CommentListDto>

    @POST("comments")
    suspend fun create(@Body body: CommentCreateRequest): ApiEnvelope<CommentCreateResult>

    @POST("comments/{id}/like")
    suspend fun like(@Path("id") id: Int): ApiEnvelope<CommentLikeResult>

    @DELETE("comments/{id}/like")
    suspend fun unlike(@Path("id") id: Int): ApiEnvelope<CommentLikeResult>

    @DELETE("comments/{id}")
    suspend fun delete(@Path("id") id: Int): ApiEnvelope<CommentDeleteResult>
}

/** T06375 / REQ-026 P1：反馈附件（截图/崩溃日志），base64 内联随反馈 JSON 提交。 */
@Serializable
data class FeedbackAttachmentRequest(
    val name: String,
    val mime: String,
    @SerialName("content_base64") val contentBase64: String,
)

/** T06374：反馈提交 DTO 与接口。 */
@Serializable
data class FeedbackCreateRequest(
    val category: String,
    val content: String,
    val contact: String? = null,
    val attachments: List<FeedbackAttachmentRequest> = emptyList(),
)

@Serializable
data class FeedbackCreateResult(
    val success: Boolean,
    @SerialName("feedback_id") val feedbackId: String,
)

interface FeedbackApi {
    @POST("feedbacks")
    suspend fun submit(@Body body: FeedbackCreateRequest): ApiEnvelope<FeedbackCreateResult>
}
