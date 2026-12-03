package com.morningbrief.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.datastore.SettingsDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DataStoreDiscoveryStoreTest {
    @Test
    fun manualAndLastSuccessSurviveStoreRecreation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsDataStore(context)
        settings.update { it.clear() }
        try {
            val first = DataStoreDiscoveryStore(settings)
            assertNull(first.manualBaseUrl())
            assertNull(first.lastSuccessBaseUrl())

            first.setManualBaseUrl("http://192.168.1.65:8000/api/v1/")
            first.setLastSuccessBaseUrl("http://192.168.1.66:8000/api/v1/")
            assertEquals("http://192.168.1.65:8000/api/v1/", first.manualBaseUrl())
            assertEquals("http://192.168.1.66:8000/api/v1/", first.lastSuccessBaseUrl())

            val recreated = DataStoreDiscoveryStore(SettingsDataStore(context))
            assertEquals("http://192.168.1.65:8000/api/v1/", recreated.manualBaseUrl())
            assertEquals("http://192.168.1.66:8000/api/v1/", recreated.lastSuccessBaseUrl())

            recreated.setManualBaseUrl(null)
            assertNull(recreated.manualBaseUrl())
        } finally {
            settings.update { it.clear() }
        }
    }

    @Test
    fun serverSyncResultIsPersistedForSettingsUi() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsDataStore(context)
        settings.update { it.clear() }
        try {
            settings.setServerSyncResult(
                success = false,
                message = "手动地址同步失败",
                at = 1_700_000_000_000L,
            )
            val current = settings.current()
            assertEquals(1_700_000_000_000L, current.serverLastSyncAt)
            assertEquals(false, current.serverLastSyncSuccess)
            assertEquals("手动地址同步失败", current.serverLastSyncMessage)
        } finally {
            settings.update { it.clear() }
        }
    }
}
