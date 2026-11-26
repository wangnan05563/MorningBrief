package com.morningbrief.core.datastore

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsDataStoreTest {
    @Test
    fun defaultsAndDeviceIdArePersisted() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        val defaults = store.current()
        assertFalse(defaults.privacyAccepted)
        assertEquals(1.0f, defaults.defaultSpeed, 0.001f)
        assertEquals("system", defaults.themeMode)

        val deviceId = store.ensureDeviceId()
        assertTrue(deviceId.isNotBlank())
        assertEquals(deviceId, store.ensureDeviceId())

        store.setPrivacyAccepted(true)
        store.setThemeMode("dark")
        store.setPreferredChannels(setOf("ch-1", "ch-2"))
        val updated = store.settings.first()
        assertTrue(updated.privacyAccepted)
        assertEquals("dark", updated.themeMode)
        assertEquals(setOf("ch-1", "ch-2"), updated.preferredChannelIds)
    }
}
