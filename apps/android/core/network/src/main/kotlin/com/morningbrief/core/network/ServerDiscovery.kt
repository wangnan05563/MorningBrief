package com.morningbrief.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 后端地址自动发现，逻辑与小程序 `utils/server-discovery.js` 对齐。
 *
 * 候选优先级（去重后并行竞速，第一个可达即采用）：
 * 1. 用户手动配置（设置项持久化）
 * 2. 上一次探测成功的地址（冷启动复用，省一次广播）
 * 3. 局域网推断：本机 IP 前三段 + 常见主机号后缀（[lanIpCandidates] 由宿主注入）
 * 4. 从公网兜底域名的 `/api/health` 拉取 `lan_ips`，用这些 IP 构建局域网候选
 *    （真机调试模式下手机拿不到电脑 IP 是最常见根因，后端健康检查正好携带）
 * 5. 公网兜底 [ApiEnvironment.PROD_BASE_URL]
 *
 * 探测复用 `GET /episodes/today`：200 视为可用，401/403 也算可达（服务在线、仅未授权，
 * 与小程序端口径一致）；内网 2s、公网 6s 单候选超时，总竞速 8s。
 *
 * 与小程序一致，**非 debug 构建（发布版）跳过全部探测**，直接使用预置兜底地址，
 * 生产环境零打扰、启动更快。
 */
class ServerDiscovery(
    private val store: DiscoveryPreferenceStore,
    private val isDebugBuild: Boolean,
    private val lanIpCandidates: suspend () -> List<String> = { emptyList() },
    private val client: OkHttpClient = OkHttpClient(),
) {
    /** 最近一次发现的结果。发现完成前为公网兜底，调用方据此构建 Retrofit。 */
    @Volatile
    var currentBaseUrl: String = ApiEnvironment.PROD_BASE_URL
        private set

    /**
     * 执行一轮发现并更新 [currentBaseUrl]。
     *
     * @return 本次采用的 baseUrl；发布版直接返回公网兜底，debug 构建返回探测结果。
     */
    suspend fun discover(): String {
        if (!isDebugBuild) {
            currentBaseUrl = ApiEnvironment.PROD_BASE_URL
            return currentBaseUrl
        }
        val candidates = LinkedHashSet<String>()
        fun add(url: String?) {
            val normalized = normalize(url) ?: return
            candidates += normalized
        }
        add(store.manualBaseUrl())
        add(store.lastSuccessBaseUrl())
        runCatching { lanIpCandidates() }.getOrDefault(emptyList()).forEach(::add)
        fetchLanIpsFromBootstrap()?.forEach { ip ->
            add("http://$ip:${ApiEnvironment.DEFAULT_PORT}${ApiEnvironment.API_PREFIX}/")
        }
        add(ApiEnvironment.PROD_BASE_URL)

        val found = raceFirstSuccess(candidates.toList())
        if (found != null) {
            runCatching { store.setLastSuccessBaseUrl(found) }
            currentBaseUrl = found
            return found
        }
        // 全部探测失败：回退「上次成功 → 公网兜底」，不再弹窗（移动端没有可挂起的对话框宿主，
        // 手动配置入口在设置页，写回 store 后下一次 discover 自然生效）。
        val fallback = store.lastSuccessBaseUrl() ?: ApiEnvironment.PROD_BASE_URL
        currentBaseUrl = fallback
        return fallback
    }

    /**
     * 规范化用户/推断出的地址：补协议与端口、补 `/api/v1` 前缀、补末尾斜杠。
     * 无法形成可用地址时返回 null。
     */
    fun normalize(input: String?): String? {
        var url = input?.trim().orEmpty()
        if (url.isEmpty()) return null
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            // 末尾带 /api/v1 的一般是完整地址；纯 IP:端口 视为开发机明文入口
            url = if (url.contains("/api/")) "https://$url" else "http://$url"
        }
        if (url.startsWith("http://") && !url.contains(":${ApiEnvironment.DEFAULT_PORT}") &&
            url.substringAfter("//").substringBefore('/').none { it == ':' }
        ) {
            url = url.replaceFirst("http://", "http://").let {
                // 纯主机名（IP 或 localhost）补默认端口
                val host = it.removePrefix("http://").substringBefore('/')
                it.replaceFirst(host, "$host:${ApiEnvironment.DEFAULT_PORT}")
            }
        }
        if (!url.contains("/api/")) {
            url = url.trimEnd('/') + ApiEnvironment.API_PREFIX
        }
        if (!url.endsWith('/')) url += '/'
        val host = url.removePrefix("https://").removePrefix("http://").substringBefore('/')
        val valid = host == "localhost" || host.startsWith("127.0.0.1") || host.matches(IP_REGEX) ||
            host.contains('.')
        return if (valid) url else null
    }

    /** 并行探测所有候选，第一个可达的立即胜出；总超时后返回 null。 */
    private suspend fun raceFirstSuccess(candidates: List<String>): String? = coroutineScope {
        if (candidates.isEmpty()) return@coroutineScope null
        val winners = Channel<String>(capacity = 1)
        val probes = candidates.map { url ->
            async(Dispatchers.IO) {
                if (probe(url)) winners.trySend(url)
            }
        }
        val result = withTimeoutOrNull(DISCOVER_TOTAL_TIMEOUT_MS) { winners.receive() }
        probes.forEach { it.cancel() }
        winners.close()
        result
    }

    /**
     * 单候选探测：内网 2s、公网 6s（Funnel 需 DNS + TLS + 转发）。
     * 401/403 视为「服务在线、仅未授权」，与小程序口径一致。
     */
    private fun probe(base: String): Boolean {
        val timeout = if (base.startsWith("https://")) PROBE_TIMEOUT_WAN_MS else PROBE_TIMEOUT_LAN_MS
        val request = Request.Builder()
            .url(base.trimEnd('/') + PROBE_PATH)
            .get()
            .build()
        return runCatching {
            client.newBuilder()
                .connectTimeout(timeout, TimeUnit.MILLISECONDS)
                .readTimeout(timeout, TimeUnit.MILLISECONDS)
                .callTimeout(timeout, TimeUnit.MILLISECONDS)
                .build()
                .newCall(request)
                .execute()
                .use { response -> response.code in ACCEPTABLE_CODES }
        }.getOrDefault(false)
    }

    /**
     * 从公网兜底域名的 `/api/health` 拉取 `data.lan_ips`，用于构建局域网候选。
     * 兜底域名不可达时返回空列表，不影响后续探测。
     */
    private suspend fun fetchLanIpsFromBootstrap(): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val healthUrl = ApiEnvironment.PROD_BASE_URL
                .replaceFirst("$ApiEnvironment.API_PREFIX/", "/api/health")
                .removeSuffix("/")
            val body = client.newCall(Request.Builder().url(healthUrl).get().build())
                .execute()
                .use { response ->
                    if (!response.isSuccessful) return@withContext emptyList()
                    response.body?.string().orEmpty()
                }
            val json = Json { ignoreUnknownKeys = true }
            val root = json.parseToJsonElement(body).jsonObject
            val data = root["data"]?.jsonObject ?: return@withContext emptyList()
            (data["lan_ips"]?.jsonArray ?: return@withContext emptyList())
                .map { it.jsonPrimitive.content }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val PROBE_PATH = "/episodes/today"
        private const val PROBE_TIMEOUT_LAN_MS = 2_000L
        private const val PROBE_TIMEOUT_WAN_MS = 6_000L
        private const val DISCOVER_TOTAL_TIMEOUT_MS = 8_000L
        private val ACCEPTABLE_CODES = setOf(200, 401, 403)
        private val IP_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}(:\d+)?$""")
    }
}
