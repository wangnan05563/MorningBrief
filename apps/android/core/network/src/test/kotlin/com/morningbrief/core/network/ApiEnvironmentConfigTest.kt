package com.morningbrief.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T09272：生产后端地址配置守卫。
 *
 * 安卓端唯一的生产入口是 Tailscale Funnel 暴露的 `/news/` 部署前缀：
 * 根地址 `https://desktop-g10o4nl.tailbca47.ts.net/news/`，接口在其下拼 `/api/v1/`。
 * 任何改动如果把 `/news/` 部署前缀丢掉（Funnel 剥离前缀后才命中后端路由）或换回已下线的
 * 历史节点，这里的断言会先失败，避免打包后整包失联。
 */
class ApiEnvironmentConfigTest {
    private val expectedRoot = "https://desktop-g10o4nl.tailbca47.ts.net/news/"
    private val expectedApiBase = "https://desktop-g10o4nl.tailbca47.ts.net/news/api/v1/"

    private val discovery = ServerDiscovery(
        store = object : DiscoveryPreferenceStore {
            override suspend fun manualBaseUrl(): String? = null
            override suspend fun setManualBaseUrl(url: String?) = Unit
            override suspend fun lastSuccessBaseUrl(): String? = null
            override suspend fun setLastSuccessBaseUrl(url: String) = Unit
        },
        isDebugBuild = false,
    )

    @Test
    fun prodBaseUrlIsDesktopG10O4NlNewsDeployment() {
        assertEquals(listOf(expectedApiBase), ApiEnvironment.PROD_BASE_URLS)
    }

    @Test
    fun prodBaseUrlKeepsNewsPrefixAndApiVersion() {
        val baseUrl = ApiEnvironment.PROD_BASE_URLS.first()
        assertTrue("必须以部署根地址开头：$expectedRoot", baseUrl.startsWith(expectedRoot))
        assertEquals("$expectedRoot${ApiEnvironment.API_PREFIX.removePrefix("/")}/", baseUrl)
    }

    @Test
    fun normalizeKeepsNewsDeploymentPrefix() {
        // 用户/运维只填根地址时，自动发现也必须落在 /news/api/v1/，不能把 /news 吞掉。
        assertEquals(expectedApiBase, discovery.normalize(expectedRoot))
        assertEquals(expectedApiBase, discovery.normalize(expectedRoot.removeSuffix("/")))
        assertEquals(
            "https://desktop-g10o4nl.tailbca47.ts.net/news/api/health",
            ServerDiscovery.bootstrapHealthUrl(ApiEnvironment.PROD_BASE_URLS.first()),
        )
    }
}