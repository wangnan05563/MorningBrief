package com.morningbrief.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.database.PlayProgressEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UserDataSyncTest {
    private lateinit var db: MorningBriefDatabase
    private lateinit var local: LocalContentRepository

    private fun createLocal(): LocalContentRepository {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, MorningBriefDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        local = LocalContentRepository(db)
        return local
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
    }

    private fun progress(
        episodeId: String = "42",
        positionMs: Long = 12_000,
        completed: Boolean = false,
        listenedSeconds: Long = 12,
    ) = PlayProgressEntity(
        episodeId = episodeId,
        positionMs = positionMs,
        durationMs = 480_000,
        completed = completed,
        updatedAt = 1_000,
        listenedSeconds = listenedSeconds,
    )

    @Test
    fun throttlesProgressButReportsCompletedImmediately() = kotlinx.coroutines.runBlocking {
        createLocal()
        var now = 1_700_000_000_000L
        val remote = FakeRemoteUserData()
        val sync = UserDataSync(remote, local, now = { now })

        sync.onProgressSaved(progress())
        assertEquals(1, remote.progressCalls)

        now += 9_000L
        sync.onProgressSaved(progress(positionMs = 20_000))
        assertEquals(1, remote.progressCalls)

        now += 15_000L
        sync.onProgressSaved(progress(positionMs = 30_000))
        assertEquals(2, remote.progressCalls)

        now += 100L
        sync.onProgressSaved(progress(positionMs = 480_000, completed = true, listenedSeconds = 480))
        assertEquals(3, remote.progressCalls)
        assertEquals(true, remote.lastCompleted)
    }

    @Test
    fun reportProgressNowBypassesThrottleForPairingBootstrap() = kotlinx.coroutines.runBlocking {
        createLocal()
        val remote = FakeRemoteUserData()
        val sync = UserDataSync(remote, local, now = { 1_700_000_000_000L })

        sync.onProgressSaved(progress(positionMs = 10_000))
        assertEquals(1, remote.progressCalls)
        // 未到 15s 节流窗口，普通写入会被跳过
        sync.onProgressSaved(progress(positionMs = 11_000))
        assertEquals(1, remote.progressCalls)
        // 配对后首轮同步必须立即上传本地较新的进度
        sync.reportProgressNow(progress(positionMs = 12_000))
        assertEquals(2, remote.progressCalls)
    }

    @Test
    fun failedProgressIsQueuedAndFlushedAfterRecovery() = kotlinx.coroutines.runBlocking {
        createLocal()
        val remote = FakeRemoteUserData(fail = true)
        val sync = UserDataSync(remote, local, now = { 1_700_000_000_000L })

        sync.onProgressSaved(progress())
        assertEquals(1, local.pendingSyncOps().count { it.type == "progress:42" })

        remote.fail = false
        sync.flushPending()
        assertTrue(local.pendingSyncOps().none { it.type == "progress:42" })
    }

    @Test
    fun failedFavoriteKeepsLatestIntentAndFlushes() = kotlinx.coroutines.runBlocking {
        createLocal()
        val remote = FakeRemoteUserData(fail = true)
        val sync = UserDataSync(remote, local, now = { 1_000L })

        sync.onFavoriteChanged("42", true)
        sync.onFavoriteChanged("42", false)
        val ops = local.pendingSyncOps().filter { it.type == "favorite:42" }
        assertEquals(1, ops.size)
        assertEquals("REMOVE", ops.single().payload)

        remote.fail = false
        sync.flushPending()
        assertTrue(local.pendingSyncOps().none { it.type == "favorite:42" })
        assertEquals(false, remote.lastFavorite)
    }

    @Test
    fun failedChannelSubscriptionKeepsLatestIntentAndFlushes() = kotlinx.coroutines.runBlocking {
        createLocal()
        val remote = FakeRemoteUserData(fail = true)
        val sync = UserDataSync(remote, local, now = { 1_000L })

        sync.onChannelSubscribedChanged("7", true)
        sync.onChannelSubscribedChanged("7", false)
        val ops = local.pendingSyncOps().filter { it.type == "subscribe:7" }
        assertEquals(1, ops.size)
        assertEquals("REMOVE", ops.single().payload)

        remote.fail = false
        sync.flushPending()
        assertTrue(local.pendingSyncOps().none { it.type == "subscribe:7" })
        assertEquals(1, remote.subscribeCalls)
        assertEquals(7, remote.lastChannelId)
        assertEquals(false, remote.lastSubscribed)
    }

    @Test
    fun ignoresNonNumericChannelIds() = kotlinx.coroutines.runBlocking {
        createLocal()
        val remote = FakeRemoteUserData()
        val sync = UserDataSync(remote, local)

        sync.onChannelSubscribedChanged("ch-books", true)
        assertEquals(0, remote.subscribeCalls)
        assertTrue(local.pendingSyncOps().isEmpty())
    }

    @Test
    fun ignoresNonNumericEpisodeIds() = kotlinx.coroutines.runBlocking {
        createLocal()
        val remote = FakeRemoteUserData()
        val sync = UserDataSync(remote, local)

        sync.onProgressSaved(progress(episodeId = "ep-favorite"))
        sync.onFavoriteChanged("ep-favorite", true)
        assertEquals(0, remote.progressCalls)
        assertEquals(0, remote.favoriteCalls)
        assertTrue(local.pendingSyncOps().isEmpty())
    }

    private class FakeRemoteUserData(var fail: Boolean = false) : RemoteUserData {
        var progressCalls = 0
        var favoriteCalls = 0
        var subscribeCalls = 0
        var lastCompleted: Boolean? = null
        var lastFavorite: Boolean? = null
        var lastChannelId: Int? = null
        var lastSubscribed: Boolean? = null

        override suspend fun ensureRegistered() = Unit

        override suspend fun reportProgress(
            episodeId: Int,
            positionSeconds: Int,
            durationSeconds: Int,
            completed: Boolean,
            listenedSeconds: Int,
        ) {
            if (fail) error("offline")
            progressCalls += 1
            lastCompleted = completed
        }

        override suspend fun addFavorite(episodeId: Int) {
            if (fail) error("offline")
            favoriteCalls += 1
            lastFavorite = true
        }

        override suspend fun removeFavorite(episodeId: Int) {
            if (fail) error("offline")
            favoriteCalls += 1
            lastFavorite = false
        }

        override suspend fun subscribeChannel(channelId: Int) {
            if (fail) error("offline")
            subscribeCalls += 1
            lastChannelId = channelId
            lastSubscribed = true
        }

        override suspend fun unsubscribeChannel(channelId: Int) {
            if (fail) error("offline")
            subscribeCalls += 1
            lastChannelId = channelId
            lastSubscribed = false
        }
    }
}
