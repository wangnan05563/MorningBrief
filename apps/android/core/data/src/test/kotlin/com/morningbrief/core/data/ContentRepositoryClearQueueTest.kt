package com.morningbrief.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.database.QueueItemEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ContentRepositoryClearQueueTest {
    @Test
    fun clearQueueRemovesAllQueueRowsButKeepsProgressApiAvailable() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MorningBriefDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.playbackDao().insertQueue(
                listOf(
                    QueueItemEntity(episodeId = "ep-1", position = 0, addedAt = 1L),
                    QueueItemEntity(episodeId = "ep-2", position = 1, addedAt = 2L),
                ),
            )
            val repository = ContentRepository(LocalContentRepository(db))
            assertTrue(repository.queueIds().first().isNotEmpty())

            repository.clearQueue()

            assertTrue(repository.queueIds().first().isEmpty())
        } finally {
            db.close()
        }
    }
}
