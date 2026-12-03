package com.morningbrief.core.network

/**
 * 服务端环境常量，与微信小程序端共用同一套后端契约。
 *
 * [PROD_BASE_URL] 是发布版的固定入口。debug 构建不走它，由 [ServerDiscovery] 按
 * 「手动配置 → 上次成功 → 局域网推断 → 引导地址下发 → 公网兜底」的顺序探测，
 * 逻辑与小程序 `utils/server-discovery.js` 对齐。
 */
object ApiEnvironment {
    const val API_PREFIX = "/api/v1"
    const val DEFAULT_PORT = 8000

    /** 公网兜底入口（Tailscale Funnel 暴露的后台）。
     *  T06958：win-20260220ins 为旧机器已 502，更新为当前 Funnel 节点；
     *  该域名 /api/health 携带 lan_ips，是引导地址下发（发现优先级 4）的数据源。 */
    const val PROD_BASE_URL = "https://desktop-g10o4nl.tailbca47.ts.net/news/api/v1/"
}
