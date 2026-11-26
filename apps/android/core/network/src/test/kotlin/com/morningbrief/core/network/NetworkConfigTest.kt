package com.morningbrief.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NetworkConfigTest {

    @Test
    fun `accepts https base url with trailing slash`() {
        val config = NetworkConfig("https://api.example.com/")
        assertEquals("https://api.example.com/", config.baseUrl)
        assertEquals(10_000L, config.connectTimeoutMillis)
        assertEquals(20_000L, config.readTimeoutMillis)
        assertEquals(20_000L, config.writeTimeoutMillis)
    }

    @Test
    fun `rejects cleartext base url`() {
        assertThrows(IllegalArgumentException::class.java) {
            NetworkConfig("http://api.example.com/")
        }
    }

    @Test
    fun `rejects base url without trailing slash`() {
        assertThrows(IllegalArgumentException::class.java) {
            NetworkConfig("https://api.example.com")
        }
    }

    @Test
    fun `rejects base url with query`() {
        assertThrows(IllegalArgumentException::class.java) {
            NetworkConfig("https://api.example.com/?debug=1")
        }
    }
}
