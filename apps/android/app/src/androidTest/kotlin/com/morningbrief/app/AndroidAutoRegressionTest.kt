package com.morningbrief.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T06566：Android Auto 回归。
 * 只验证 MediaBrowserService 对外契约、播放控制与媒体通知，不修改服务实现。
 */
@RunWith(AndroidJUnit4::class)
class AndroidAutoRegressionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as MorningBriefApplication

    @Test
    fun browserContractAndPlaybackControlsRemainStable() {
        seedQueueAndPlay()
        assertLegacyBrowserServiceDeclared()

        val token = SessionToken(context, ComponentName(context, MorningBriefPlaybackService::class.java))
        val browser = onMain { MediaBrowser.Builder(context, token).buildAsync() }.get(10, TimeUnit.SECONDS)
        try {
            val root = onMain { browser.getLibraryRoot(null) }.get(10, TimeUnit.SECONDS)
            assertEquals("morningbrief_root", root.value?.mediaId)
            assertTrue("Auto 根节点不可浏览", root.value?.mediaMetadata?.isBrowsable == true)

            val children = onMain { browser.getChildren("morningbrief_root", 0, 10, null) }
                .get(10, TimeUnit.SECONDS)
            assertEquals("Auto 队列数量不一致", 2, children.value?.size)
            assertTrue("Auto 子项不可播放", children.value!!.all { it.mediaMetadata.isPlayable == true })
        } finally {
            onMain { browser.release() }
        }

        val controller = onMain { MediaController.Builder(context, token).buildAsync() }
            .get(10, TimeUnit.SECONDS)
        try {
            val commands = onMain { controller.availableCommands }
            assertTrue("缺少播放/暂停命令", commands.contains(Player.COMMAND_PLAY_PAUSE))
            // 首条播放项没有“上一首”，下一首可用；切到第二条后“上一首”才出现。
            assertTrue("首条缺少下一首命令", commands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))

            onMain { controller.pause() }
            waitUntil("暂停命令未生效") { onMain { !controller.playWhenReady } }
            onMain { controller.play() }
            waitUntil("播放命令未生效") { onMain { controller.playWhenReady } }

            val before = onMain { controller.currentMediaItemIndex }
            onMain { controller.seekToNextMediaItem() }
            waitUntil("下一首命令未切换队列") { onMain { controller.currentMediaItemIndex != before } }
            waitUntil("切换后未出现上一首命令") {
                onMain { controller.availableCommands.contains(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) }
            }
        } finally {
            onMain { controller.pause() }
            onMain { controller.release() }
        }
    }

    @Test
    fun mediaNotificationExposesTransportActions() {
        grantNotificationPermission()
        seedQueueAndPlay()

        val token = SessionToken(context, ComponentName(context, MorningBriefPlaybackService::class.java))
        val controller = onMain { MediaController.Builder(context, token).buildAsync() }
            .get(10, TimeUnit.SECONDS)
        try {
            onMain { controller.play() }
            val notification = awaitTransportNotification(8_000)
            assertNotNull("播放中没有媒体通知", notification)
            assertEquals(Notification.CATEGORY_TRANSPORT, notification!!.category)
            assertTrue("媒体通知没有播放控制 action", !notification.actions.isNullOrEmpty())
            assertNotNull("媒体通知缺少点击入口", notification.contentIntent)
        } finally {
            onMain { controller.pause() }
            onMain { controller.release() }
        }
    }

    private fun seedQueueAndPlay() {
        runBlocking {
            DemoContent.seedIfEmpty(app.container.contentRepository)
            val episodes = app.container.contentRepository.episodes().first().take(2)
            assertTrue("演示队列不足 2 期", episodes.size >= 2)
            onMain { app.player.playQueue(episodes, 0) }
        }
        waitUntil("播放队列未建立") { app.player.state.value.queue.size >= 2 }
    }

    private fun assertLegacyBrowserServiceDeclared() {
        val flags = PackageManager.GET_RESOLVED_FILTER
        listOf(
            "androidx.media3.session.MediaSessionService",
            "android.media.browse.MediaBrowserService",
        ).forEach { action ->
            val services = context.packageManager.queryIntentServices(Intent(action), flags)
            assertTrue(
                "缺少 $action 服务声明",
                services.any { it.serviceInfo.packageName == context.packageName && it.serviceInfo.name.endsWith("MorningBriefPlaybackService") },
            )
        }
    }

    private fun grantNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                InstrumentationRegistry.getInstrumentation().uiAutomation
                    .grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun awaitTransportNotification(timeoutMs: Long): Notification? {
        val manager = context.getSystemService(NotificationManager::class.java)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val hit = manager.activeNotifications.firstOrNull { it.packageName == context.packageName }?.notification
            if (hit != null) return hit
            Thread.sleep(200)
        }
        return null
    }

    private fun waitUntil(message: String, timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(100)
        }
        assertTrue(message, false)
    }

    private fun <T> onMain(block: () -> T): T {
        val result = AtomicReference<T>()
        val failure = AtomicReference<Throwable>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try {
                result.set(block())
            } catch (error: Throwable) {
                failure.set(error)
            }
        }
        failure.get()?.let { throw it }
        return result.get()
    }
}
