package com.morningbrief.core.data

import android.content.Context
import com.morningbrief.core.data.security.EncryptedTokenStore
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.datastore.SettingsDataStore
import com.morningbrief.core.network.AuthFailureHandler
import com.morningbrief.core.network.ContentApi
import com.morningbrief.core.network.NetworkClient
import com.morningbrief.core.network.NetworkConfig
import com.morningbrief.core.network.ServerDiscovery
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 轻量手工容器，避免在骨架阶段引入 Hilt 聚合任务的构建风险。
 * 页面/服务只通过该入口取依赖，后续可平滑替换为 Hilt Module。
 *
 * 网络接入（契约同小程序端）：debug 构建在后台执行后端地址自动发现
 * （手动配置 → 上次成功 → 局域网推断 → 引导地址下发 → 公网兜底），
 * 发现完成前 API 客户端使用公网兜底地址，完成后切换到探测地址并缓存；
 * release 构建跳过发现，恒走 [com.morningbrief.core.network.ApiEnvironment.PROD_BASE_URL]。
 */
class AppDataContainer(
    context: Context,
    /** debug 构建为 true：启用地址自动发现并放行明文；release 恒为 false。 */
    isDebugBuild: Boolean = false,
) {
    // 主构造参数在成员函数里不可见，落成属性供 contentApi() 使用
    private val debugBuild: Boolean = isDebugBuild

    private val appContext = context.applicationContext
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MorningBriefDatabase by lazy { MorningBriefDatabase.build(appContext) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }
    val tokenStore: EncryptedTokenStore by lazy { EncryptedTokenStore(appContext) }

    private val discovery = ServerDiscovery(
        store = MemoryDiscoveryStore(),
        isDebugBuild = isDebugBuild,
        lanIpCandidates = { lanIpCandidates() },
    )

    /** 后台完成一轮地址发现；失败静默，[contentApi] 侧会回退公网兜底。 */
    private val discoveryJob = downloadScope.launch { runCatching { discovery.discover() } }

    @Volatile
    private var cachedApi: ContentApi? = null

    private suspend fun contentApi(): ContentApi {
        discoveryJob.join()
        cachedApi?.let { return it }
        val baseUrl = discovery.currentBaseUrl
        // 明文只放行 debug 构建 + 实际是 http 的开发地址；release 下 NetworkConfig 自行拒绝
        val insecure = debugBuild && baseUrl.startsWith("http://")
        val config = NetworkConfig(baseUrl = baseUrl, allowInsecure = insecure)
        // 关键：NetworkClient 默认 connectionSpecs 只含 MODERN_TLS，不含 CLEARTEXT，
        // http 请求会在路由选择阶段直接失败（这也是首版联调后端零请求的根因）。
        val builder = if (insecure) {
            OkHttpClient.Builder()
                .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
        } else {
            OkHttpClient.Builder()
        }
        return NetworkClient.create(
            config = config,
            tokenStore = tokenStore,
            authFailureHandler = AuthFailureHandler {},
            clientBuilder = builder,
        ).create(ContentApi::class.java).also { cachedApi = it }
    }

    val contentRepository: ContentRepository by lazy {
        ContentRepository(
            local = LocalContentRepository(database),
            remote = RetrofitRemoteContentSource { contentApi() },
            remoteEnabled = { remoteSyncEnabled },
        )
    }

    /**
     * 仪器化测试（androidTest）断言纯本地示例数据，默认关闭生产同步避免真实数据污染；
     * 需要验证同步的用例可显式置 true。
     * 注意：不能用 ActivityManager.isRunningInTestHarness()——模拟器镜像普遍置
     * ro.test_harness=1，会把正常运行的模拟器/真机误判为测试环境。
     * 仪器化运行时测试 APK 与 app 共用类加载器， runner 类可见；正常运行时不可见。
     */
    var remoteSyncEnabled: Boolean = !isRunningInstrumentedTest()
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(settingsDataStore) }
    val downloadManager: DownloadManager by lazy {
        DownloadManager(appContext, contentRepository, settingsRepository, downloadScope)
    }
}

private fun isRunningInstrumentedTest(): Boolean = try {
    Class.forName("androidx.test.runner.AndroidJUnitRunner")
    true
} catch (_: ClassNotFoundException) {
    false
}
