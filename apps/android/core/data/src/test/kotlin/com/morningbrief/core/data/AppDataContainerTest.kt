package com.morningbrief.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.datastore.SettingsDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDataContainerTest {
    @Test
    fun injectedDatabaseIsUsedByContainer() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        store.update { it.clear() }
        val db = Room.inMemoryDatabaseBuilder(context, MorningBriefDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val container = AppDataContainer(
                context = context,
                isDebugBuild = false,
                databaseOverride = db,
            )

            assertSame(db, container.database)
        } finally {
            db.close()
            store.update { it.clear() }
        }
    }
}
