package com.morningbrief.core.network

import kotlinx.serialization.Serializable

/**
 * 后端统一响应包装：`{code,message,data}`，`code=0` 表示成功。
 */
@Serializable
data class ApiEnvelope<T>(
    val code: Int = -1,
    val message: String = "",
    val data: T? = null,
) {
    val isSuccess: Boolean
        get() = code == 0

    fun requireData(): T {
        if (!isSuccess) {
            throw ApiException(code = code, serverMessage = message)
        }
        return data ?: throw ApiException(code = -1, serverMessage = "响应 data 为空")
    }
}

class ApiException(
    val code: Int,
    val serverMessage: String = "",
) : Exception("API error code=$code message=$serverMessage")
