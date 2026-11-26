package com.morningbrief.core.data.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.morningbrief.core.network.TokenPair
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EncryptedTokenStoreTest {
    @Test
    fun tokenRoundTripAndRawFileHasNoPlaintext() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = EncryptedTokenStore(context)
        val accessValue = "access-" + UUID.randomUUID()
        val refreshValue = "refresh-" + UUID.randomUUID()
        store.save(TokenPair(accessToken = accessValue, refreshToken = refreshValue, expiresInSeconds = 3600))

        assertEquals(accessValue, store.accessToken())
        assertEquals(refreshValue, store.refreshToken())
        assertTrue(store.expiresAt() > System.currentTimeMillis())

        val prefsFile = File(context.applicationInfo.dataDir, "shared_prefs/${EncryptedTokenStore.FILE_NAME}.xml")
        assertTrue("EncryptedSharedPreferences 文件应存在", prefsFile.exists())
        val raw = prefsFile.readText()
        assertFalse("access token 不得以明文落盘", raw.contains(accessValue))
        assertFalse("refresh token 不得以明文落盘", raw.contains(refreshValue))

        store.clear()
        assertEquals(null, store.accessToken())
    }
}
