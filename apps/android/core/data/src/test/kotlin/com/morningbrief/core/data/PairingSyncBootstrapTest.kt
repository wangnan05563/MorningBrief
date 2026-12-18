package com.morningbrief.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.database.FavoriteEntity
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.database.PlayProgressEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** T06370：配对后首轮双向合并（冲突取最新 / Tombstone / 离线补传）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PairingSyncBootstrapTest {
    private lateinit var db: MorningBriefDatabase
    private lateinit var local: LocalContentRepository

    private fun createLocal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MorningBriefDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        local = LocalContentRepository(db)
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
    }

    @Test
    fun mergePicksNewestAndUploadsLocalWinnersIncludingTombstone() = runBlocking {
        createLocal()
        local.upsertFavorite(FavoriteEntity("101", createdAt = 1_000, updatedAt = 2_000, dirty = true))
        local.upsertFavorite(FavoriteEntity("102", createdAt = 1_000, updatedAt = 5_000, deletedAt = 5_000, dirty = true))
        local.upsertProgress(
            PlayProgressEntity("101", positionMs = 12_000, durationMs = 60_000, completed = false, updatedAt = 2_000, dirty = true, listenedSeconds = 12),
        )
        local.upsertProgress(
            PlayProgressEntity("103", positionMs = 5_000, durationMs = 60_000, completed = false, updatedAt = 3_000, dirty = true, listenedSeconds = 5),
        )

        val remote = FakeRemoteUserData()
        val sync = UserDataSync(remote, local, now = { 10_000 })
        val repository = ContentRepository(local = local, userDataSync = sync)

        val snapshot = RemoteSnapshot(
            favorites = listOf(
                RemoteFavorite("101", updatedAt = 1_000, createdAt = 1_000),
                RemoteFavorite("102", updatedAt = 1_000, createdAt = 1_000),
                RemoteFavorite("104", updatedAt = 4_000, createdAt = 4_000),
            ),
            progress = listOf(
                RemoteProgress("101", positionMs = 5_000, durationMs = 60_000, completed = false, updatedAt = 1_000),
                RemoteProgress("105", positionMs = 60_000, durationMs = 60_000, completed = true, updatedAt = 6_000, listenedSeconds = 60),
            ),
        )

        val summary = repository.syncBootstrap(snapshot)

        assertEquals(1, summary.favoritesApplied)
        assertEquals(1, summary.progressApplied)
        assertEquals(2, summary.favoritesPushed)
        assertEquals(2, summary.progressPushed)
        assertEquals(setOf(101 to true, 102 to false), remote.favoriteCalls.toSet())
        assertTrue(remote.progressCalls.any { it.episodeId == 101 && it.positionSeconds == 12 && !it.completed })
        assertTrue(remote.progressCalls.any { it.episodeId == 103 && it.positionSeconds == 5 })
        assertTrue(local.pendingSyncOps().isEmpty())

        val favorite104 = db.favoriteDao().find("104")
        assertEquals(4_000L, favorite104?.updatedAt)
        assertFalse(favorite104?.dirty ?: true)
        val progress105 = db.playbackDao().findProgress("105")
        assertEquals(60_000L, progress105?.positionMs)
        assertTrue(progress105?.completed == true)
        assertFalse(progress105?.dirty ?: true)
        val progress101 = db.playbackDao().findProgress("101")
        assertEquals(12_000L, progress101?.positionMs)
    }

    @Test
    fun remoteNewerFavoriteResurrectsAndSupersedesLocalTombstone() = runBlocking {
        createLocal()
        // 本地删除较旧，远端重新收藏较新：应合并为远端 active，且不再上传本地旧墓碑
        local.upsertFavorite(FavoriteEntity("202", createdAt = 1_000, updatedAt = 2_000, deletedAt = 2_000, dirty = true))
        val remote = FakeRemoteUserData()
        val sync = UserDataSync(remote, local, now = { 10_000 })
        val repository = ContentRepository(local = local, userDataSync = sync)

        val summary = repository.syncBootstrap(
            RemoteSnapshot(
                favorites = listOf(RemoteFavorite("202", updatedAt = 3_000, createdAt = 1_000, deletedAt = null)),
            ),
        )

        assertEquals(1, summary.favoritesApplied)
        assertEquals(0, summary.favoritesPushed)
        assertTrue(remote.favoriteCalls.isEmpty())
        val merged = db.favoriteDao().find("202")
        assertNull(merged?.deletedAt)
        assertEquals(3_000L, merged?.updatedAt)
    }

    @Test
    fun offlineUploadQueuesAndLaterFlushesWithoutLosingLocalWinner() = runBlocking {
        createLocal()
        local.upsertFavorite(FavoriteEntity("303", createdAt = 1_000, updatedAt = 5_000, dirty = true))
        val remote = FakeRemoteUserData(fail = true)
        val sync = UserDataSync(remote, local, now = { 10_000 })
        val repository = ContentRepository(local = local, userDataSync = sync)

        val summary = repository.syncBootstrap(RemoteSnapshot())
        assertEquals(1, summary.favoritesPushed)
        val pending = local.pendingSyncOps().filter { it.type == "favorite:303" }
        assertEquals(1, pending.size)
        assertEquals("ADD", pending.single().payload)
        assertEquals(5_000L, db.favoriteDao().find("303")?.updatedAt)

        remote.fail = false
        sync.flushPending()
        assertTrue(local.pendingSyncOps().none { it.type == "favorite:303" })
        assertEquals(listOf(303 to true), remote.favoriteCalls)
    }

    private data class RecordedProgress(
        val episodeId: Int,
        val positionSeconds: Int,
        val durationSeconds: Int,
        val completed: Boolean,
        val listenedSeconds: Int,
    )

    private class FakeRemoteUserData(var fail: Boolean = false) : RemoteUserData {
        val favoriteCalls = mutableListOf<Pair<Int, Boolean>>()
        val progressCalls = mutableListOf<RecordedProgress>()

        override suspend fun ensureRegistered() = Unit

        override suspend fun reportProgress(
            episodeId: Int,
            positionSeconds: Int,
            durationSeconds: Int,
            completed: Boolean,
            listenedSeconds: Int,
        ) {
            if (fail) error("offline")
            progressCalls += RecordedProgress(episodeId, positionSeconds, durationSeconds, completed, listenedSeconds)
        }

        override suspend fun addFavorite(episodeId: Int) {
            if (fail) error("offline")
            favoriteCalls += episodeId to true
        }

        override suspend fun removeFavorite(episodeId: Int) {
            if (fail) error("offline")
            favoriteCalls += episodeId to false
        }

        override suspend fun subscribeChannel(channelId: Int) = Unit
        override suspend fun unsubscribeChannel(channelId: Int) = Unit
    }
}