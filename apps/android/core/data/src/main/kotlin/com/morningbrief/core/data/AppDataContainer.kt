package com.morningbrief.core.data

import android.content.Context
import com.morningbrief.core.data.security.EncryptedTokenStore
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.datastore.SettingsDataStore
import com.morningbrief.core.network.ApiException
import com.morningbrief.core.network.AppDeviceRegisterRequest
import com.morningbrief.core.network.AuthApi
import com.morningbrief.core.network.AuthFailureHandler
import com.morningbrief.core.network.CommentApi
import com.morningbrief.core.network.CommentCreateRequest
import com.morningbrief.core.network.CommentDto
import com.morningbrief.core.network.CommentLikeResult
import com.morningbrief.core.network.CommentListDto
import com.morningbrief.core.network.ContentApi
import com.morningbrief.core.network.FeedbackApi
import com.morningbrief.core.network.FeedbackAttachmentRequest
import com.morningbrief.core.network.FeedbackCreateRequest
import com.morningbrief.core.network.PairCreateRequest
import com.morningbrief.core.network.PairPollRequest
import com.morningbrief.core.network.PairingApi
import com.morningbrief.core.network.NetworkClient
import com.morningbrief.core.network.TokenPair
import com.morningbrief.core.network.NetworkConfig
import com.morningbrief.core.network.ServerDiscovery
import com.morningbrief.core.network.UserDataApi
import com.morningbrief.core.network.UserStatsApi
import com.morningbrief.core.network.UserStatsDto
import okhttp3.ConnectionSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ManualServerUpdate(
    val normalizedBaseUrl: String?,
    val effectiveBaseUrl: String,
)

/**
 * 轻量手工容器，避免在骨架阶段引入 Hilt 聚合任务的构建风险。
 * 页面/服务只通过该入口取依赖，后续可平滑替换为 Hilt Module。
 *
 * 网络接入（契约同小程序端）：debug 构建在后台执行后端地址自动发现
 * （手动配置 → 上次成功 → 局域网推断 → 引导地址下发 → 公网候选），
 * 发现完成前 API 客户端使用第一个公网候选地址，完成后切换到探测地址并缓存；
 * release 构建不做局域网推断，仅在上次成功地址与公网候选之间竞速，避免单节点迁移后失联。
 */
class AppDataContainer(
    context: Context,
    /** debug 构建为 true：启用地址自动发现并放行明文；release 恒为 false。 */
    isDebugBuild: Boolean = false,
    /** 测试注入隔离数据库；生产路径保持 null，仍使用 filesDir 下的正式库。 */
    private val databaseOverride: MorningBriefDatabase? = null,
) {
    // 主构造参数在成员函数里不可见，落成属性供 contentApi() 使用
    private val debugBuild: Boolean = isDebugBuild

    private val appContext = context.applicationContext
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MorningBriefDatabase by lazy {
        databaseOverride ?: MorningBriefDatabase.build(appContext)
    }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }
    val tokenStore: EncryptedTokenStore by lazy { EncryptedTokenStore(appContext) }

    /** T07165：本地优先埋点，文件落盘，不阻塞主线程之外的启动流程。 */
    val analytics: AnalyticsTracker by lazy { AnalyticsTracker(appContext) }

    private val discoveryStore = DataStoreDiscoveryStore(settingsDataStore)
    private val discoveryMutex = Mutex()

    /**
     * T07174：隐私同意的进程内缓存，供非挂起的 remoteEnabled 网关判断。
     * 默认 false（失败关闭）；设置流一到就同步，撤回同意后所有远端请求立即停。
     */
    @Volatile
    private var privacyConsentGranted: Boolean = false

    /** 首轮地址发现只跑一次；隐私同意前绝不发起探测。 */
    private val discoveryReady = kotlinx.coroutines.CompletableDeferred<Unit>()
    @Volatile
    private var discoveryStarted = false

    private fun launchDiscoveryOnce() {
        if (discoveryStarted) return
        discoveryStarted = true
        downloadScope.launch {
            runCatching { discovery.discover() }
            discoveryReady.complete(Unit)
        }
    }

    // 供设置页展示与手动改址；release 构建内部仍跳过发现直连公网兜底。
    // 注意：必须先初始化 discovery，再启动 privacyObserver；否则 DataStore 首帧
    // 触发 launchDiscoveryOnce 时可能访问到尚未赋值的字段。
    val discovery = ServerDiscovery(
        store = discoveryStore,
        isDebugBuild = isDebugBuild,
        lanIpCandidates = { lanIpCandidates() },
    )

    private val privacyObserver = downloadScope.launch {
        settingsDataStore.settings.collect { settings ->
            privacyConsentGranted = settings.privacyConsent
            if (settings.privacyConsent) launchDiscoveryOnce()
        }
    }

    /** 后台完成一轮地址发现；失败静默，[contentApi] 侧会回退公网兜底。 */
    private suspend fun awaitDiscovery() {
        if (privacyConsentGranted) {
            launchDiscoveryOnce()
            runCatching { kotlinx.coroutines.withTimeoutOrNull(9_000L) { discoveryReady.await() } }
        }
    }

    val currentServerBaseUrl: String get() = discovery.currentBaseUrl

    /**
     * T06998：保存手动服务器地址并立即重新发现。
     * 空字符串表示清除手动配置，回到自动发现；格式非法返回 null。
     */
    suspend fun updateManualServerUrl(raw: String?): ManualServerUpdate? {
        val trimmed = raw?.trim().orEmpty()
        val normalized = if (trimmed.isEmpty()) null else discovery.normalize(trimmed) ?: return null
        privacyConsentGranted = runCatching { settingsDataStore.current().privacyConsent }
            .getOrDefault(privacyConsentGranted)
        if (!privacyConsentGranted) {
            // T07174：未同意隐私政策时只落盘地址，不做任何地址探测/内容同步。
            return discoveryMutex.withLock {
                discoveryStore.setManualBaseUrl(normalized)
                ManualServerUpdate(normalizedBaseUrl = normalized, effectiveBaseUrl = normalized ?: discovery.currentBaseUrl)
            }
        }
        awaitDiscovery()
        return discoveryMutex.withLock {
            discoveryStore.setManualBaseUrl(normalized)
            val effective = runCatching { discovery.discover() }.getOrDefault(discovery.currentBaseUrl)
            // 地址变化后必须丢弃旧 Retrofit 实例，否则仍会向旧 host 发请求。
            cachedApi = null
            cachedNetworkClient = null
            runCatching {
                val syncResult = runCatching { contentRepository.refreshFromRemote() }
                    .getOrDefault(ContentSyncResult.ERROR)
                val syncOk = syncResult == ContentSyncResult.OK || syncResult == ContentSyncResult.PARTIAL
                val manualActive = effective == normalized
                settingsRepository.recordServerSync(
                    success = syncOk,
                    message = when {
                        syncResult == ContentSyncResult.OFFLINE -> "无法连接服务器"
                        syncResult == ContentSyncResult.ERROR -> "服务器返回异常"
                        syncResult == ContentSyncResult.PARTIAL -> "手动地址可达，部分内容同步失败"
                        manualActive -> "手动地址同步完成"
                        else -> "手动地址不可达，已回退自动发现"
                    },
                )
            }
            ManualServerUpdate(normalizedBaseUrl = normalized, effectiveBaseUrl = effective)
        }
    }

    @Volatile
    private var cachedApi: ContentApi? = null

    @Volatile
    private var cachedNetworkClient: NetworkClient? = null

    private suspend fun networkClient(): NetworkClient {
        awaitDiscovery()
        cachedNetworkClient?.let { return it }
        val baseUrl = discovery.currentBaseUrl
        // 明文只放行 debug 构建 + 实际是 http 的开发地址；release 下 NetworkConfig 自行拒绝
        val insecure = debugBuild && baseUrl.startsWith("http://")
        val config = NetworkConfig(baseUrl = baseUrl, allowInsecure = insecure)
        // 关键：明文地址必须显式传 CLEARTEXT 连接规格。NetworkClient.create 末尾统一
        // 调用 connectionSpecs()，clientBuilder 里预置的会被覆盖（T06958 联调修复）。
        val specs = if (insecure) {
            listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT)
        } else {
            listOf(ConnectionSpec.MODERN_TLS)
        }
        return NetworkClient.create(
            config = config,
            tokenStore = tokenStore,
            authFailureHandler = AuthFailureHandler {},
            connectionSpecs = specs,
        ).also { cachedNetworkClient = it }
    }

    private suspend fun contentApi(): ContentApi {
        cachedApi?.let { return it }
        return networkClient().create(ContentApi::class.java).also { cachedApi = it }
    }

    private suspend fun userDataApi(): UserDataApi = networkClient().create(UserDataApi::class.java)

    private suspend fun authApi(): AuthApi = networkClient().create(AuthApi::class.java)

    val localContentRepository: LocalContentRepository by lazy { LocalContentRepository(database) }

    val userDataSync: UserDataSync? by lazy {
        if (!remoteSyncEnabled) {
            null
        } else {
            UserDataSync(
                remote = RetrofitUserDataRemoteSource(
                    apiProvider = { userDataApi() },
                    authApiProvider = { authApi() },
                    tokenStore = tokenStore,
                    deviceIdProvider = { settingsDataStore.ensureDeviceId() },
                ),
                local = localContentRepository,
            )
        }
    }

    /**
     * T06372：读取后端个人统计。未同意隐私、纯本地模式或网络失败时返回 null，
     * 调用方保留本机统计作为离线兜底，不把失败伪装成 0。
     */
    suspend fun fetchUserStats(): UserStatsDto? {
        if (!remoteSyncEnabled || !privacyConsentGranted) return null
        return runCatching {
            ensureUserToken()
            networkClient().create(UserStatsApi::class.java).stats().requireData()
        }.getOrNull()
    }

    /** 匿名设备注册换 token；已有 token 时直接复用。 */
    private suspend fun ensureUserToken() {
        if (tokenStore.accessToken()?.trim().isNullOrEmpty()) {
            val deviceId = settingsDataStore.ensureDeviceId().trim()
            tokenStore.save(authApi().register(AppDeviceRegisterRequest(deviceId)).requireData())
        }
    }

    private fun Throwable.userMessage(): String =
        (this as? ApiException)?.serverMessage?.takeIf { it.isNotBlank() }
            ?: message?.takeIf { it.isNotBlank() }
            ?: "网络请求失败"

    // ---- T06370：配对码登录与多端同步（真实后端 /api/v1/auth/app/pair/*） ----

    suspend fun createPairingSession(
        deviceName: String,
        deviceModel: String,
        appVersion: String,
    ): Result<PairSessionInfo> {
        if (!remoteSyncEnabled || !privacyConsentGranted) {
            return Result.failure(IllegalStateException("未连接服务端，请稍后重试"))
        }
        return runCatching {
            val response = networkClient().create(PairingApi::class.java)
                .create(
                    PairCreateRequest(
                        deviceName = deviceName.ifBlank { "Android" },
                        deviceModel = deviceModel.ifBlank { "Android" },
                        appVersion = appVersion.ifBlank { "unknown" },
                        deviceId = settingsDataStore.ensureDeviceId(),
                    ),
                )
                .requireData()
            PairSessionInfo(
                pairId = response.pairId,
                pairCode = response.pairCode,
                pollToken = response.pollToken,
                expiresInSeconds = response.expiresInSeconds,
            )
        }.recoverCatching { throw IllegalArgumentException(it.userMessage()) }
    }

    /** 轮询配对会话；确认后由服务端下发 token，这里同步写入 [tokenStore]。 */
    suspend fun pollPairingSession(pairId: String, pollToken: String): Result<PairingPollResult> {
        if (!remoteSyncEnabled || !privacyConsentGranted) {
            return Result.failure(IllegalStateException("未连接服务端，请稍后重试"))
        }
        return runCatching {
            val response = networkClient().create(PairingApi::class.java)
                .poll(PairPollRequest(pairId = pairId, pollToken = pollToken))
                .requireData()
            if (response.status == "confirmed") {
                val access = response.accessToken.orEmpty().trim()
                val refresh = response.refreshToken.orEmpty().trim()
                if (access.isEmpty() || refresh.isEmpty()) {
                    throw IllegalStateException("配对响应缺少令牌")
                }
                tokenStore.save(TokenPair(access, refresh, response.expiresInSeconds))
            }
            PairingPollResult(
                status = response.status,
                nickname = response.user?.nickname,
                avatar = response.user?.avatar,
            )
        }.recoverCatching { throw IllegalArgumentException(it.userMessage()) }
    }

    /** 拉取当前账号快照并转为本地合并模型，供 [ContentRepository.syncBootstrap] 使用。 */
    suspend fun fetchPairingSnapshot(): Result<RemoteSnapshot> {
        if (!remoteSyncEnabled || !privacyConsentGranted) {
            return Result.failure(IllegalStateException("未连接服务端，请稍后重试"))
        }
        return runCatching {
            val dto = networkClient().create(PairingApi::class.java).snapshot().requireData()
            RemoteSnapshot(
                favorites = dto.favorites.map { item ->
                    RemoteFavorite(
                        episodeId = item.episodeId.toString(),
                        updatedAt = item.updatedAt,
                        createdAt = item.createdAt.takeIf { it > 0L } ?: item.updatedAt,
                        deletedAt = item.deletedAt,
                    )
                },
                progress = dto.progress.map { item ->
                    RemoteProgress(
                        episodeId = item.episodeId.toString(),
                        positionMs = item.positionMs,
                        durationMs = item.durationMs,
                        completed = item.completed,
                        updatedAt = item.updatedAt,
                        listenedSeconds = item.listenedSeconds,
                    )
                },
            )
        }.recoverCatching { throw IllegalArgumentException(it.userMessage()) }
    }

    // ---- T06374：评论与反馈真实后端通道（离线/未同意隐私时由调用方走本地兜底） ----

    suspend fun loadComments(episodeId: Int, page: Int = 1, size: Int = 50): CommentListDto? {
        if (!remoteSyncEnabled || !privacyConsentGranted) return null
        return runCatching {
            ensureUserToken()
            networkClient().create(CommentApi::class.java).list(episodeId, page, size).requireData()
        }.getOrNull()
    }

    suspend fun addComment(episodeId: Int, content: String): Result<CommentDto> {
        if (!remoteSyncEnabled || !privacyConsentGranted) {
            return Result.failure(IllegalStateException("未连接服务端，请稍后重试"))
        }
        return runCatching {
            ensureUserToken()
            val result = networkClient().create(CommentApi::class.java)
                .create(CommentCreateRequest(episodeId = episodeId, content = content))
                .requireData()
            CommentDto(
                id = result.id,
                episodeId = result.episodeId,
                userName = result.userName,
                content = result.content,
                likeCount = result.likeCount,
                liked = false,
                mine = true,
                createdAt = result.createdAt,
            )
        }.recoverCatching { throw IllegalArgumentException(it.userMessage()) }
    }

    suspend fun likeComment(commentId: Int, liked: Boolean): Result<CommentLikeResult> {
        if (!remoteSyncEnabled || !privacyConsentGranted) {
            return Result.failure(IllegalStateException("未连接服务端，请稍后重试"))
        }
        return runCatching {
            ensureUserToken()
            val api = networkClient().create(CommentApi::class.java)
            if (liked) api.like(commentId).requireData() else api.unlike(commentId).requireData()
        }.recoverCatching { throw IllegalArgumentException(it.userMessage()) }
    }

    suspend fun deleteComment(commentId: Int): Result<Boolean> {
        if (!remoteSyncEnabled || !privacyConsentGranted) {
            return Result.failure(IllegalStateException("未连接服务端，请稍后重试"))
        }
        return runCatching {
            ensureUserToken()
            networkClient().create(CommentApi::class.java)
                .delete(commentId).requireData().deleted
        }.recoverCatching { throw IllegalArgumentException(it.userMessage()) }
    }

    suspend fun submitFeedback(
        category: String,
        content: String,
        contact: String?,
        attachments: List<FeedbackAttachmentRequest> = emptyList(),
    ): Result<String> {
        if (!remoteSyncEnabled || !privacyConsentGranted) {
            return Result.failure(IllegalStateException("未连接服务端，请稍后重试"))
        }
        return runCatching {
            ensureUserToken()
            networkClient().create(FeedbackApi::class.java)
                .submit(
                    FeedbackCreateRequest(
                        category = category,
                        content = content,
                        contact = contact,
                        attachments = attachments,
                    ),
                )
                .requireData()
                .feedbackId
        }.recoverCatching { throw IllegalArgumentException(it.userMessage()) }
    }

    val contentRepository: ContentRepository by lazy {
        ContentRepository(
            local = localContentRepository,
            remote = RetrofitRemoteContentSource(
                apiProvider = { contentApi() },
                baseUrlProvider = { discovery.currentBaseUrl },
            ),
            remoteEnabled = { remoteSyncEnabled && privacyConsentGranted },
            userDataSync = userDataSync,
        )
    }

    /**
     * 仪器化测试（androidTest）断言纯本地示例数据，默认关闭生产同步避免真实数据污染；
     * 需要验证同步的用例可显式置 true。
     * 不能用 Class.forName("androidx.test.runner.AndroidJUnitRunner") 判定：debug 构建的
     * ui-test-manifest 会把 Runner 类打进 APK，正常启动也会误判为测试进程而永久关闭远端同步。
     * 改用框架运行时状态——只有真正存在 Instrumentation 时才算仪器化测试。
     */
    var remoteSyncEnabled: Boolean = !isRunningInstrumentedTest()
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(settingsDataStore) }
    val downloadManager: DownloadManager by lazy {
        DownloadManager(appContext, contentRepository, settingsRepository, downloadScope)
    }
}

private fun isRunningInstrumentedTest(): Boolean = try {
    val registry = Class.forName("android.app.InstrumentationRegistry")
    registry.getMethod("getInstrumentation").invoke(null)
    true
} catch (_: Throwable) {
    // 类不存在（低版本系统）或当前进程没有 Instrumentation，均按正常用户进程处理。
    false
}
