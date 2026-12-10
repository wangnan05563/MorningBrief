package com.morningbrief.core.network

/**
 * 服务端环境常量，与微信小程序端共用同一套后端契约。
 *
 * [PROD_BASE_URLS] 是发布版的公网候选入口，顺序即优先级，可由构建参数
 * `-Pmorningbrief.prodBaseUrls=<url1>,<url2>` 覆盖，无需改源码。发现层会把候选与
 * 「上次成功」一起并行竞速，第一个 `/episodes/today` 可达的地址胜出；不再依赖
 * 某一个固定机器名。debug 构建还会叠加手动配置、局域网推断与引导地址下发。
 *
 * 默认只放当前生产节点；历史节点若数据不一致不得加入候选，避免竞速命中旧库。
 */
object ApiEnvironment {
    const val API_PREFIX = "/api/v1"
    const val DEFAULT_PORT = 8000

    private const val DEFAULT_PROD_BASE_URL =
        "https://desktop-g10o4nl.tailbca47.ts.net/news/api/v1/"

    /** debug 测试链路；默认指向本机后端，可通过构建参数覆盖。 */
    const val TEST_BASE_URL = BuildConfig.TEST_BASE_URL

    /** debug 默认禁止生产候选兜底，避免测试流量写入生产库。 */
    const val ALLOW_PROD_FALLBACK_IN_DEBUG = BuildConfig.ALLOW_PROD_FALLBACK_IN_DEBUG

    /** 公网候选（Tailscale Funnel 暴露的后台），按优先级排列。 */
    val PROD_BASE_URLS: List<String> = BuildConfig.PROD_BASE_URLS
        .split(',')
        .map(String::trim)
        .filter(String::isNotEmpty)
        .ifEmpty { listOf(DEFAULT_PROD_BASE_URL) }
}
