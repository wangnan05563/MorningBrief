package com.morningbrief.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.datastore.SettingsDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsRepositoryClearPersonalStateTest {
    @Test
    fun clearPersonalStateRemovesIdentityButKeepsThemePrivacyAndIntro() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        val repository = SettingsRepository(store)
        try {
            val deviceId = repository.ensureDeviceId()
            repository.setPrivacyAccepted(true)
            repository.setThemeMode("dark")
            repository.setIntroSeen(true)
            repository.setUserJson("""{"openId":"openid-1"}""")
            repository.setPreferredChannels(setOf("ch-tech"))
            repository.setLastSyncAt(1_700_000_000_000L)
            repository.setBindingOnboarded(true)
            repository.setAnalyticsEnabled(true)
            repository.setMorningOfflineEnabled(true)
            repository.setMorningOfflineKeepDays(3)

            assertTrue(deviceId.isNotBlank())
            repository.clearPersonalState()

            val settings = repository.current()
            assertEquals("", settings.deviceId)
            assertNull(settings.userJson)
            assertTrue(settings.preferredChannelIds.isEmpty())
            assertEquals(0L, settings.lastSyncAt)
            assertFalse(settings.bindingOnboarded)
            assertFalse(settings.analyticsEnabled)
            assertFalse(settings.morningOfflineEnabled)
            assertEquals(7, settings.morningOfflineKeepDays)
            assertTrue(settings.privacyAccepted)
            assertTrue(settings.privacyConsent)
            assertEquals("dark", settings.themeMode)
            assertTrue(settings.introSeen)
        } finally {
            // Robolectric 共享应用 Context 的 DataStore 文件，清理后交给后续测试默认值。
            store.update { it.clear() }
        }
    }
}
