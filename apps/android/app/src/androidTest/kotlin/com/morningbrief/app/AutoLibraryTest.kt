package com.morningbrief.app

import android.content.ComponentName
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicReference

/**
 * T06378：验证 Android Auto 使用的 MediaBrowser 契约可用——根节点可浏览、子项为当前播放队列。
 */
@RunWith(AndroidJUnit4::class)
class AutoLibraryTest {
    @Test
    fun browseQueueRoot() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as MorningBriefApplication
        runBlocking {
            DemoContent.seedIfEmpty(app.container.contentRepository)
            val episodes = app.container.contentRepository.episodes().first().take(2)
            assertTrue("演示队列不足 2 期", episodes.size >= 2)
            onMain { app.player.playQueue(episodes, 0) }
        }
        repeat(30) {
            if (app.player.state.value.queue.size < 2) Thread.sleep(200)
        }
        assertTrue("播放队列未恢复", app.player.state.value.queue.size >= 2)

        val token = SessionToken(context, ComponentName(context, MorningBriefPlaybackService::class.java))
        val browser = onMain { MediaBrowser.Builder(context, token).buildAsync() }.get(10, TimeUnit.SECONDS)
        try {
            val root = onMain { browser.getLibraryRoot(null) }.get(10, TimeUnit.SECONDS)
            assertTrue("Auto 根节点为空", root.value != null)
            assertTrue("Auto 根节点不可浏览", root.value?.mediaMetadata?.isBrowsable == true)

            val children = onMain { browser.getChildren(root.value!!.mediaId, 0, 10, null) }
                .get(10, TimeUnit.SECONDS)
            assertEquals("Auto 队列数量不一致", 2, children.value?.size)
            assertTrue("Auto 子项不可播放", children.value!!.all { it.mediaMetadata.isPlayable == true })
        } finally {
            onMain { browser.release() }
        }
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
