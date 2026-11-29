package com.morningbrief.app

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.database.DownloadEntity
import com.morningbrief.core.database.EpisodeEntity
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import com.morningbrief.core.player.PlaybackState
import com.morningbrief.core.player.PlayerController
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * H1：应用级本地数据删除的整链验证。
 *
 * 用隔离的 Context 创建独立的 Room/DataStore/SharedPreferences 目录，避免测试
 * 清空真机上的现有数据；播放器用可记录调用的 fake，不启动 ExoPlayer。
 */
class DataDeletionTest {
    private lateinit var isolated: Context
    private lateinit var root: File
    private lateinit var container: AppDataContainer
    private lateinit var player: RecordingPlayer

    @Before
    fun setUp() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        root = File(base.cacheDir, "data-deletion-${UUID.randomUUID()}").apply { mkdirs() }
        isolated = IsolatedContext(base, root)
        container = AppDataContainer(isolated)
        player = RecordingPlayer()
    }

    @After
    fun tearDown() {
        container.database.close()
        root.deleteRecursively()
        LAZY_PREFERENCES.forEach { name ->
            isolated.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<MorningBriefApplication>()
            MorningOfflineScheduler.sync(
                app,
                app.container.settingsRepository.current().morningOfflineEnabled,
            )
        }
    }

    @Test
    fun deleteAllClearsLocalStateAndKeepsThemeAndConsent() = runBlocking {
        MorningOfflineScheduler.schedule(isolated)
        assertPendingMorningWorkExists()

        val episodeId = "ep-delete-test"
        container.database.episodeDao().upsert(
            EpisodeEntity(
                id = episodeId,
                channelId = "ch-delete",
                title = "删除测试",
                date = LocalDate.now().toString(),
                durationMs = 60_000L,
                audioUrl = "asset:///demo_tone.wav",
                channelType = "news",
            ),
        )
        container.contentRepository.saveProgress(
            PlayProgress(episodeId, 12_000L, 60_000L, false, 1L),
            listOf(episodeId),
        )
        container.contentRepository.toggleFavorite(episodeId)
        container.contentRepository.saveDownloadRecord(
            DownloadEntity(
                episodeId = episodeId,
                state = "COMPLETED",
                bytes = 1024L,
                totalBytes = 1024L,
                localUri = "file://${File(isolated.filesDir, "downloads/$episodeId").absolutePath}",
                updatedAt = 1L,
            ),
        )
        File(isolated.filesDir, "downloads").mkdirs()
        File(isolated.filesDir, "downloads/$episodeId.part").writeText("partial")

        container.settingsRepository.setPrivacyAccepted(true)
        container.settingsRepository.setThemeMode("dark")
        container.settingsRepository.setIntroSeen(true)
        container.settingsRepository.setUserJson("{\"nick\":\"测试\"}")
        container.settingsRepository.setMorningOfflineEnabled(true)
        container.settingsRepository.setLastSyncAt(123L)
        isolated.getSharedPreferences("feedback_local", Context.MODE_PRIVATE)
            .edit()
            .putString("draft", "保留我")
            .commit()

        val app = ApplicationProvider.getApplicationContext<MorningBriefApplication>()
        app.runLocalDataDeletion {
            LocalDataDeletion(isolated, container, player).deleteAll()
        }

        assertTrue("删除前必须停止播放器", player.cleared)
        assertNoPendingMorningWork()
        assertTrue(container.contentRepository.episodes().first().isEmpty())
        assertTrue(container.contentRepository.progress().first().isEmpty())
        assertTrue(container.contentRepository.favoriteIds().first().isEmpty())
        assertTrue(container.contentRepository.downloads().first().isEmpty())
        assertTrue(container.contentRepository.queueIds().first().isEmpty())
        assertFalse(File(isolated.filesDir, "downloads/$episodeId.part").exists())
        assertNull(
            isolated.getSharedPreferences("feedback_local", Context.MODE_PRIVATE)
                .getString("draft", null),
        )

        val settings = container.settingsRepository.current()
        assertTrue("隐私同意应保留", settings.privacyAccepted)
        assertEquals("主题应保留", "dark", settings.themeMode)
        assertTrue("引导完成标记应保留", settings.introSeen)
        assertNull("账号缓存应清空", settings.userJson)
        assertFalse("晨间离线开关应关闭", settings.morningOfflineEnabled)
        assertEquals("同步时间应清零", 0L, settings.lastSyncAt)
        assertTrue("设备 ID 应清空", settings.deviceId.isEmpty())
    }

    @Test
    fun deletionSurvivesCallerCancellation() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        val app = ApplicationProvider.getApplicationContext<MorningBriefApplication>()

        val caller = launch(Dispatchers.Default) {
            app.runLocalDataDeletion {
                started.complete(Unit)
                release.await()
                finished.complete(Unit)
            }
        }

        started.await()
        caller.cancel()
        release.complete(Unit)
        withTimeout(1_000) { finished.await() }
        caller.join()

        assertTrue("调用方应已取消", caller.isCancelled)
        assertTrue("NonCancellable 删除块应在调用方取消后仍执行完成", finished.isCompleted)
    }

    private fun assertPendingMorningWorkExists() {
        val wm = WorkManager.getInstance(isolated)
        val deadline = System.currentTimeMillis() + 3_000
        var infos = wm.getWorkInfosForUniqueWork(MorningOfflineScheduler.UNIQUE_WORK_NAME).get()
        while (infos.none { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING } &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(50)
            infos = wm.getWorkInfosForUniqueWork(MorningOfflineScheduler.UNIQUE_WORK_NAME).get()
        }
        assertTrue(
            "删除前应存在待执行的晨间任务，当前 ${infos.map { it.state }}",
            infos.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING },
        )
    }

    private fun assertNoPendingMorningWork() {
        val wm = WorkManager.getInstance(isolated)
        val deadline = System.currentTimeMillis() + 3_000
        var infos = wm.getWorkInfosForUniqueWork(MorningOfflineScheduler.UNIQUE_WORK_NAME).get()
        while (infos.any {
                it.state == WorkInfo.State.ENQUEUED ||
                    it.state == WorkInfo.State.RUNNING ||
                    it.state == WorkInfo.State.BLOCKED
            } &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(50)
            infos = wm.getWorkInfosForUniqueWork(MorningOfflineScheduler.UNIQUE_WORK_NAME).get()
        }
        assertTrue(
            "删除后晨间任务应已取消，当前 ${infos.map { it.state }}",
            infos.all {
                it.state == WorkInfo.State.CANCELLED ||
                    it.state == WorkInfo.State.FAILED ||
                    it.state == WorkInfo.State.SUCCEEDED
            },
        )
    }

    private class IsolatedContext(
        base: Context,
        private val root: File,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = root
        override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
        override fun getDatabasePath(name: String): File =
            File(root, "databases/$name").apply { parentFile?.mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences =
            super.getSharedPreferences("data-deletion-$name", mode)
    }

    private class RecordingPlayer : PlayerController {
        override val state = MutableStateFlow(PlaybackState())
        var cleared = false

        override fun play(episode: Episode) = Unit
        override fun playQueue(episodes: List<Episode>, startIndex: Int) = Unit
        override fun enqueue(episode: Episode) = Unit
        override fun playAt(index: Int) = Unit
        override fun toggle() = Unit
        override fun pause() = Unit
        override fun next() = Unit
        override fun previous() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun retry() = Unit
        override fun moveQueueItem(fromIndex: Int, toIndex: Int) = Unit
        override fun removeQueueItem(episodeId: String) = Unit
        override fun clearQueue() {
            cleared = true
        }
        override fun restoreQueue(episodes: List<Episode>, positionMs: Long) = Unit
        override fun release() = Unit
    }

    private companion object {
        val LAZY_PREFERENCES = listOf(
            "feedback_local",
            "local_comments",
            "pairing",
            "playback_state",
        )
    }
}
