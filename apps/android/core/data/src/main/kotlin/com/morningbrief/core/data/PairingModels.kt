package com.morningbrief.core.data

/** T06370：配对会话领域模型（由后端创建，120 秒有效）。 */
data class PairSessionInfo(
    val pairId: String,
    val pairCode: String,
    val pollToken: String,
    val expiresInSeconds: Long,
)

/** T06370：轮询结果；status 为 pending/confirmed/expired/used。 */
data class PairingPollResult(
    val status: String,
    val nickname: String? = null,
    val avatar: String? = null,
)