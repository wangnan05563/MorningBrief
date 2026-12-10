package com.morningbrief.core.network

import android.util.Log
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
 * 1. 用户手动配置（设置项持久化，仅 debug）
 * 2. 上一次探测成功的地址（冷启动复用，省一次广播）
 * 3. 测试链路（仅 debug，默认 http://127.0.0.1:8000/api/v1/，可构建参数覆盖）
 * 4. 局域网推断：本机 IP 前三段 + 常见主机号后缀（[lanIpCandidates] 由宿主注入）
 * 5. 从公网候选的 `/api/health` 拉取 `lan_ips`，用这些 IP 构建局域网候选
 *    （仅在显式允许 debug 生产兜底时执行，避免测试流量触达生产）
 * 6. 公网候选 [ApiEnvironment.PROD_BASE_URLS]（release 必选；debug 需显式开启兜底）
 *
 * 探测复用 `GET /episodes/today`：200 视为可用，401/403 也算可达（服务在线、仅未授权，
 * 与小程序端口径一致）；内网 2s、公网 6s 单候选超时，总竞速 8s。
 *
 * debug 默认只做测试链路与局域网发现，不把生产候选当隐式兜底；release 仅在上次成功
 * 地址与公网候选之间竞速，任一候选健康即采用，避免某个 Funnel 节点迁移后整包失联。
 */
class ServerDiscovery(
    private val store: DiscoveryPreferenceStore,
    private val isDebugBuild: Boolean,
    private val lanIpCandidates: suspend () -> List<String> = { emptyList() },
    private val client: OkHttpClient = OkHttpClient(),
    private val prodBaseUrls: List<String> = ApiEnvironment.PROD_BASE_URLS,
    private val allowProdFallbackInDebug: Boolean = ApiEnvironment.ALLOW_PROD_FALLBACK_IN_DEBUG,
    private val testBaseUrl: String = ApiEnvironment.TEST_BASE_URL,
) {
    /** 最近一次发现的结果。发现完成前 debug 用测试链路，不与生产端点混用。 */
    @Volatile
    var currentBaseUrl: String = initialBaseUrl()
        private set

    private fun initialBaseUrl(): String =
        if (isDebugBuild && !allowProdFallbackInDebug) testBaseUrl
        else ApiEnvironment.PROD_BASE_URLS.first()

    /**
     * 执行一轮发现并更新 [currentBaseUrl]。
     *
     * @return 本次采用的 baseUrl；release 构建返回候选竞速结果，debug 构建返回完整探测结果。
     */
    suspend fun discover(): String {
        val prodCandidates = prodBaseUrls.mapNotNull(::normalize)
            .ifEmpty { ApiEnvironment.PROD_BASE_URLS.mapNotNull(::normalize) }
        val firstProd = prodCandidates.firstOrNull() ?: ApiEnvironment.PROD_BASE_URLS.first()

        if (!isDebugBuild) {
            // release 不做局域网推断，但必须在候选间竞速：单节点迁移后仍能自动切换。
            val candidates = LinkedHashSet<String>()
            fun add(url: String?) {
                val normalized = normalize(url) ?: return
                candidates += normalized
            }
            add(store.lastSuccessBaseUrl())
            prodCandidates.forEach(::add)
            Log.i(TAG, "release candidates=${candidates.toList()}")
            val found = raceFirstSuccess(candidates.toList())
            Log.i(TAG, "release winner=$found")
            if (found != null) {
                runCatching { store.setLastSuccessBaseUrl(found) }
            }
            currentBaseUrl = found ?: firstProd
            return currentBaseUrl
        }

        // 手动配置是用户明确指定的入口，必须先独占探测：不能让更快的公网兜底抢赢，
        // 否则设置页显示保存成功、实际请求却仍走旧地址。
        val manual = normalize(store.manualBaseUrl())
        Log.i(TAG, "discover start manual=$manual lastSuccess=${store.lastSuccessBaseUrl()}")
        if (manual != null && probe(manual)) {
            runCatching { store.setLastSuccessBaseUrl(manual) }
            currentBaseUrl = manual
            return manual
        }

        val candidates = LinkedHashSet<String>()
        fun add(url: String?) {
            val normalized = normalize(url) ?: return
            candidates += normalized
        }
        add(store.lastSuccessBaseUrl())
        // T07010：debug 默认只走测试链路与局域网，不再静默把生产候选放进竞速。
        add(testBaseUrl)
        runCatching { lanIpCandidates() }.getOrDefault(emptyList()).forEach(::add)
        val bootstrapIps = if (allowProdFallbackInDebug) {
            fetchLanIpsFromBootstrap(prodCandidates)
        } else {
            emptyList()
        }
        Log.i(TAG, "bootstrap lan_ips=$bootstrapIps allowProdFallback=$allowProdFallbackInDebug")
        bootstrapIps.forEach { ip ->
            add("http://$ip:${ApiEnvironment.DEFAULT_PORT}${ApiEnvironment.API_PREFIX}/")
        }
        if (allowProdFallbackInDebug) {
            prodCandidates.forEach(::add)
        }

        Log.i(TAG, "candidates=${candidates.toList()}")
        val found = raceFirstSuccess(candidates.toList())
        Log.i(TAG, "winner=$found")
        if (found != null) {
            runCatching { store.setLastSuccessBaseUrl(found) }
            currentBaseUrl = found
            return found
        }
        // 全部探测失败：debug 回退测试链路，避免把测试请求悄悄打向生产库；
        // 显式允许生产兜底或 release 构建时才回退生产候选。
        val fallback = store.lastSuccessBaseUrl()
            ?: if (allowProdFallbackInDebug) firstProd else testBaseUrl
        currentBaseUrl = fallback
        return fallback
    }

    /**
     * 规范化用户/推断出的地址：补协议与端口、补 `/api/v1` 前缀、补末尾斜杠。
     * 允许输入完整接口路径（如 `/api/v1/episodes/today`）或任意网页路径，统一收敛到 API base；
     * 无法形成可用地址时返回 null。
     */
    fun normalize(input: String?): String? {
        val raw = input?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val withScheme = when {
            raw.startsWith("http://", ignoreCase = true) -> raw
            raw.startsWith("https://", ignoreCase = true) -> raw
            raw.contains("://") -> return null
            else -> "http://$raw"
        }
        val scheme = withScheme.substringBefore("://").lowercase()
        if (scheme != "http" && scheme != "https") return null
        val rest = withScheme.substringAfter("://")
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isBlank()) return null
        val host = authority.substringBefore(':').lowercase()
        val portText = authority.substringAfter(':', "").takeIf { authority.contains(':') }
        val port = portText?.toIntOrNull()
        if (portText != null && (port == null || port !in 1..65535)) return null
        val validHost = host == "localhost" || host.startsWith("127.0.0.1") || host.matches(IP_REGEX) ||
            host.contains('.')
        if (!validHost) return null
        val effectivePort = when {
            port != null -> ":$port"
            scheme == "http" -> ":${ApiEnvironment.DEFAULT_PORT}"
            else -> ""
        }
        // 保留 /api/v1 之前的部署前缀（如 Tailscale Funnel 的 /news），否则探测会 404；
        // 若输入的是完整接口路径（/api/v1/episodes/today），前缀取空并收敛到 API base。
        val rawPath = rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        val apiIndex = rawPath.indexOf(ApiEnvironment.API_PREFIX.removePrefix("/"))
        val prefix = when {
            apiIndex >= 0 -> rawPath.substring(0, apiIndex).trim('/').let { if (it.isEmpty()) "" else "/$it" }
            rawPath.isBlank() -> ""
            else -> rawPath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
        }
        return "$scheme://$host$effectivePort$prefix${ApiEnvironment.API_PREFIX}/"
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
    private suspend fun probe(base: String): Boolean = withContext(Dispatchers.IO) {
        val timeout = if (base.startsWith("https://")) PROBE_TIMEOUT_WAN_MS else PROBE_TIMEOUT_LAN_MS
        val request = Request.Builder()
            .url(base.trimEnd('/') + PROBE_PATH)
            .get()
            .build()
        runCatching {
            val ok = client.newBuilder()
                .connectTimeout(timeout, TimeUnit.MILLISECONDS)
                .readTimeout(timeout, TimeUnit.MILLISECONDS)
                .callTimeout(timeout, TimeUnit.MILLISECONDS)
                .build()
                .newCall(request)
                .execute()
                .use { response -> response.code in ACCEPTABLE_CODES }
            Log.i(TAG, "probe $base -> $ok")
            ok
        }.onFailure { Log.w(TAG, "probe $base failed: ${it.message}") }.getOrDefault(false)
    }

    /**
     * 从公网候选的 `/api/health` 拉取 `data.lan_ips`，用于构建局域网候选。
     * 多个候选并行请求，第一个成功响应即采用（`lan_ips` 为空也算成功）；
     * 全部失败时返回空列表，不影响后续探测。
     */
    private suspend fun fetchLanIpsFromBootstrap(bootstrapCandidates: List<String>): List<String> =
        coroutineScope {
            if (bootstrapCandidates.isEmpty()) return@coroutineScope emptyList()
            val winners = Channel<List<String>>(capacity = 1)
            val probes = bootstrapCandidates.map { base ->
                async(Dispatchers.IO) {
                    val lanIps = fetchLanIpsFromCandidate(base)
                    if (lanIps != null) winners.trySend(lanIps)
                }
            }
            val result = withTimeoutOrNull(BOOTSTRAP_TIMEOUT_MS) { winners.receive() }
                ?: emptyList()
            probes.forEach { it.cancel() }
            winners.close()
            result
        }

    /** 单个候选的健康检查；请求失败或响应非 2xx 时返回 null。 */
    private suspend fun fetchLanIpsFromCandidate(base: String): List<String>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val healthUrl = bootstrapHealthUrl(base)
                Log.i(TAG, "bootstrap healthUrl=$healthUrl")
                val body = client.newBuilder()
                    .callTimeout(BOOTSTRAP_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .build()
                    .newCall(Request.Builder().url(healthUrl).get().build())
                    .execute()
                    .use { response ->
                        Log.i(TAG, "bootstrap health code=${response.code} base=$base")
                        if (!response.isSuccessful) return@runCatching null
                        response.body?.string().orEmpty()
                    }
                Log.i(TAG, "bootstrap body=$body")
                val json = Json { ignoreUnknownKeys = true }
                val root = json.parseToJsonElement(body).jsonObject
                val data = root["data"]?.jsonObject ?: return@runCatching emptyList()
                (data["lan_ips"]?.jsonArray ?: return@runCatching emptyList())
                    .map { it.jsonPrimitive.content }
            }.onFailure { Log.w(TAG, "bootstrap failed base=$base", it) }.getOrNull()
        }

    companion object {
        private const val TAG = "ServerDiscovery"
        private const val PROBE_PATH = "/episodes/today"
        private const val PROBE_TIMEOUT_LAN_MS = 2_000L
        private const val PROBE_TIMEOUT_WAN_MS = 6_000L
        private const val BOOTSTRAP_TIMEOUT_MS = 4_000L
        private const val DISCOVER_TOTAL_TIMEOUT_MS = 8_000L
        private val ACCEPTABLE_CODES = setOf(200, 401, 403)
        private val IP_REGEX = Regex("""^\d{1,3}(\.\d{1,3}){3}(:\d+)?$""")

        /**
         * 把 API base 转成同部署前缀下的健康检查地址（T06997：漏了 `${...}` 模板花括号，
         * `$ApiEnvironment.API_PREFIX/` 会被当成对象引用 + 字面量，导致实际请求到 /api/v1 并 404）。
         */
        internal fun bootstrapHealthUrl(baseUrl: String = ApiEnvironment.PROD_BASE_URLS.first()): String =
            baseUrl.replaceFirst("${ApiEnvironment.API_PREFIX}/", "/api/health").removeSuffix("/")
    }
}
