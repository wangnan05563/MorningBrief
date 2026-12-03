package com.morningbrief.core.data

import com.morningbrief.core.datastore.SettingsDataStore
import com.morningbrief.core.network.ApiEnvironment
import com.morningbrief.core.network.DiscoveryPreferenceStore
import java.net.Inet4Address
import java.net.NetworkInterface

/** T06998：把服务发现偏好落到 Settings DataStore，跨进程重启保留手动地址与上次成功地址。 */
class DataStoreDiscoveryStore(
    private val settings: SettingsDataStore,
) : DiscoveryPreferenceStore {
    override suspend fun manualBaseUrl(): String? = settings.current().manualBaseUrl

    override suspend fun setManualBaseUrl(url: String?) = settings.setManualBaseUrl(url)

    override suspend fun lastSuccessBaseUrl(): String? = settings.current().lastSuccessBaseUrl

    override suspend fun setLastSuccessBaseUrl(url: String) = settings.setLastSuccessBaseUrl(url)
}

/**
 * 服务发现偏好的内存实现：不持久化，冷启动重新发现。
 * 仅保留给隔离单测使用；应用容器使用 [DataStoreDiscoveryStore]。
 */
class MemoryDiscoveryStore : DiscoveryPreferenceStore {
    @Volatile
    private var manual: String? = null

    @Volatile
    private var lastSuccess: String? = null

    override suspend fun manualBaseUrl(): String? = manual

    override suspend fun setManualBaseUrl(url: String?) {
        manual = url
    }

    override suspend fun lastSuccessBaseUrl(): String? = lastSuccess

    override suspend fun setLastSuccessBaseUrl(url: String) {
        lastSuccess = url
    }
}

/**
 * 用本机 IPv4 前三段 + 常见主机号后缀推断局域网开发机候选（与小程序口径一致）。
 * 额外固定加入 `127.0.0.1`——配合 `adb reverse tcp:8000 tcp:8000`，USB 联调零配置。
 * 拿不到本机 IP 时返回 127.0.0.1 单候选。
 */
fun lanIpCandidates(): List<String> {
    val prefix = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .flatMap { nif -> nif.inetAddresses.asSequence() }
            .filterIsInstance<Inet4Address>()
            .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
            .map { it.hostAddress.orEmpty() }
            .firstOrNull { it.isNotBlank() }
    }.getOrNull()
    val base = prefix?.split('.')?.takeIf { it.size >= 3 }?.take(3)?.joinToString(".")
        ?: "127.0.0.1"
    val suffixes = listOf(1, 2, 3, 10, 100, 101, 102, 103, 104, 105, 200)
    return suffixes.map { suffix ->
        "http://$base.$suffix:${ApiEnvironment.DEFAULT_PORT}${ApiEnvironment.API_PREFIX}/"
    } + "http://127.0.0.1:${ApiEnvironment.DEFAULT_PORT}${ApiEnvironment.API_PREFIX}/"
}
