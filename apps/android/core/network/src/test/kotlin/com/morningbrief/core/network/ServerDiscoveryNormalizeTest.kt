package com.morningbrief.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerDiscoveryNormalizeTest {
    private val discovery = ServerDiscovery(
        store = object : DiscoveryPreferenceStore {
            override suspend fun manualBaseUrl(): String? = null
            override suspend fun setManualBaseUrl(url: String?) = Unit
            override suspend fun lastSuccessBaseUrl(): String? = null
            override suspend fun setLastSuccessBaseUrl(url: String) = Unit
        },
        isDebugBuild = true,
    )

    @Test
    fun addsSchemePortAndApiPrefix() {
        assertEquals("http://192.168.1.65:8000/api/v1/", discovery.normalize("192.168.1.65"))
        assertEquals("http://192.168.1.65:8000/api/v1/", discovery.normalize("192.168.1.65:8000"))
        assertEquals("http://localhost:8000/api/v1/", discovery.normalize("localhost"))
    }

    @Test
    fun keepsExplicitPortAndHttpsDefaultPort() {
        assertEquals("http://10.0.2.2:9000/api/v1/", discovery.normalize("http://10.0.2.2:9000"))
        assertEquals("https://dev.example.com/api/v1/", discovery.normalize("https://dev.example.com"))
    }

    @Test
    fun convergesFullApiOrWebPathToBase() {
        assertEquals(
            "http://192.168.1.66:8000/api/v1/",
            discovery.normalize("http://192.168.1.66:8000/api/v1/episodes/today?page=1"),
        )
        assertEquals(
            "https://dev.example.com/api/v1/",
            discovery.normalize("https://dev.example.com/api/v1/episodes/today?page=1"),
        )
        assertEquals(
            "https://dev.example.com/some/page/api/v1/",
            discovery.normalize("https://dev.example.com/some/page?from=test"),
        )
        assertEquals(
            "https://desktop-g10o4nl.tailbca47.ts.net/news/api/v1/",
            discovery.normalize("https://desktop-g10o4nl.tailbca47.ts.net/news/api/v1/"),
        )
    }

    @Test
    fun bootstrapHealthUrlKeepsDeploymentPrefix() {
        assertEquals(
            "https://desktop-g10o4nl.tailbca47.ts.net/news/api/health",
            ServerDiscovery.bootstrapHealthUrl("https://desktop-g10o4nl.tailbca47.ts.net/news/api/v1/"),
        )
        assertEquals(
            "http://192.168.1.65:8000/api/health",
            ServerDiscovery.bootstrapHealthUrl("http://192.168.1.65:8000/api/v1/"),
        )
    }

    @Test
    fun rejectsMalformedInput() {
        assertNull(discovery.normalize(null))
        assertNull(discovery.normalize("   "))
        assertNull(discovery.normalize("http://"))
        assertNull(discovery.normalize("http://host:abc"))
        assertNull(discovery.normalize("ftp://example.com"))
        assertNull(discovery.normalize("not-a-host"))
    }
}
