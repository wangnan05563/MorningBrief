package com.morningbrief.core.data

import com.morningbrief.core.network.AppDeviceRegisterRequest
import com.morningbrief.core.network.AuthApi
import com.morningbrief.core.network.FavoriteRequest
import com.morningbrief.core.network.ProgressReportRequest
import com.morningbrief.core.network.TokenStore
import com.morningbrief.core.network.UserDataApi

/**
 * T06999：用户数据远端写入口。所有方法都可能抛异常，由 [UserDataSync] 决定
 * 是直接成功还是落到本地 sync_ops 待补传。
 */
interface RemoteUserData {
    suspend fun ensureRegistered()

    suspend fun reportProgress(
        episodeId: Int,
        positionSeconds: Int,
        durationSeconds: Int,
        completed: Boolean,
        listenedSeconds: Int,
    )

    suspend fun addFavorite(episodeId: Int)

    suspend fun removeFavorite(episodeId: Int)

    suspend fun subscribeChannel(channelId: Int)

    suspend fun unsubscribeChannel(channelId: Int)
}

class RetrofitUserDataRemoteSource(
    private val apiProvider: suspend () -> UserDataApi,
    private val authApiProvider: suspend () -> AuthApi,
    private val tokenStore: TokenStore,
    private val deviceIdProvider: suspend () -> String,
) : RemoteUserData {

    override suspend fun ensureRegistered() {
        val access = tokenStore.accessToken()?.trim().orEmpty()
        val refresh = tokenStore.refreshToken()?.trim().orEmpty()
        if (access.isNotEmpty() && refresh.isNotEmpty()) return
        val deviceId = deviceIdProvider().trim()
        check(deviceId.length >= 8) { "device_id 未初始化" }
        val tokens = authApiProvider().register(AppDeviceRegisterRequest(deviceId)).requireData()
        tokenStore.save(tokens)
    }

    override suspend fun reportProgress(
        episodeId: Int,
        positionSeconds: Int,
        durationSeconds: Int,
        completed: Boolean,
        listenedSeconds: Int,
    ) {
        ensureRegistered()
        apiProvider().reportProgress(
            ProgressReportRequest(
                episodeId = episodeId,
                position = positionSeconds,
                duration = durationSeconds,
                completed = completed,
                listenedSeconds = listenedSeconds,
            ),
        ).requireSuccess()
    }

    override suspend fun addFavorite(episodeId: Int) {
        ensureRegistered()
        apiProvider().addFavorite(FavoriteRequest(episodeId)).requireSuccess()
    }

    override suspend fun removeFavorite(episodeId: Int) {
        ensureRegistered()
        apiProvider().removeFavorite(episodeId).requireSuccess()
    }

    override suspend fun subscribeChannel(channelId: Int) {
        ensureRegistered()
        apiProvider().subscribeChannel(channelId).requireSuccess()
    }

    override suspend fun unsubscribeChannel(channelId: Int) {
        ensureRegistered()
        apiProvider().unsubscribeChannel(channelId).requireSuccess()
    }

    private fun <T> com.morningbrief.core.network.ApiEnvelope<T>.requireSuccess() {
        if (!isSuccess) {
            throw com.morningbrief.core.network.ApiException(code, message)
        }
    }
}
