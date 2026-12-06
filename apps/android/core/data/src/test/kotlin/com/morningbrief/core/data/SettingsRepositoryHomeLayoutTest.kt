package com.morningbrief.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.datastore.SettingsDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SettingsRepositoryHomeLayoutTest {
    @Test
    fun setHomeModulesWritesOrderAndHiddenInOneUpdate() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        val repository = SettingsRepository(store)
        try {
            store.update { it.clear() }

            repository.setHomeModules(
                order = listOf("hero", "briefs", "morning"),
                hidden = setOf("briefs"),
            )

            val settings = repository.current()
            assertEquals(listOf("hero", "briefs", "morning"), settings.homeModuleOrder)
            assertEquals(setOf("briefs"), settings.homeHiddenModules)
        } finally {
            store.update { it.clear() }
        }
    }
}
