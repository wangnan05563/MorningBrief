package com.morningbrief.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.datastore.SettingsDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsRepositoryPreferenceCardTest {
    @Test
    fun savePreferredChannelsWritesChannelsAndDismissFlagTogether() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        val repository = SettingsRepository(store)
        try {
            store.update { it.clear() }

            repository.savePreferredChannels(setOf("ch-ai", "ch-news"))

            val settings = repository.current()
            assertEquals(setOf("ch-ai", "ch-news"), settings.preferredChannelIds)
            assertTrue(settings.preferenceCardDismissed)
        } finally {
            store.update { it.clear() }
        }
    }

    @Test
    fun skipPreservesExistingChannelsButDismissesCard() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        val repository = SettingsRepository(store)
        try {
            store.update { it.clear() }
            repository.setPreferredChannels(setOf("ch-existing"))

            repository.savePreferredChannels(emptySet())

            val settings = repository.current()
            assertEquals(setOf("ch-existing"), settings.preferredChannelIds)
            assertTrue(settings.preferenceCardDismissed)
        } finally {
            store.update { it.clear() }
        }
    }
}
