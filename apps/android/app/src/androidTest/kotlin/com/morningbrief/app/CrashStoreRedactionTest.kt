package com.morningbrief.app

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * T06375 / REQ-026：崩溃栈脱敏的运行时断言。
 * 用含路径、邮箱、token、openid、URL、长设备标识、手机号与文件名的敏感样本，
 * 在真机/模拟器运行时走 [CrashStore.sanitize]、[CrashStore.record] 与落盘后的 [CrashStore.recent]。
 */
class CrashStoreRedactionTest {
    private lateinit var context: Context
    private lateinit var store: CrashStore

    private val pathCache = "/data/user/0/com.morningbrief.app/cache/updates/MorningBrief-update.apk"
    private val pathStorage = "/storage/emulated/0/Android/data/com.morningbrief.app/files/feed.json"
    private val pathSdcard = "/sdcard/Download/morningbrief.log"
    private val email = "zhangsan@example.com"
    private val token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ1c2VyIn0.c2lnbmF0dXJl"
    private val openid = "oX9k2Lm4Np6Qr8St0Uv2Wx4Yz6Ab"
    private val hex = "ef50fb32e66958f5576fbbefed2893157b94a620f1e946e5504b66e36c3e221d"
    private val phone = "13800138000"
    private val url = "https://api.morningbrief.example/v1/episodes/42?token=abc1234567890xyz&openid=$openid"

    private val rawSensitive = listOf(
        pathCache, pathStorage, pathSdcard,
        email, token, openid, hex, phone, url,
        "api.morningbrief.example",
        "MorningBrief-update.apk", "feed_index.json", "morningbrief.log", "morningbrief.db",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = CrashStore(context)
        store.clear()
    }

    @After
    fun tearDown() {
        store.clear()
    }

    @Test
    fun sanitizeRedactsSensitiveSamplesAtRuntime() {
        val raw = buildString {
            appendLine("java.lang.IllegalStateException: sync failed")
            appendLine("\turl=$url")
            appendLine("\temail=$email token=$token openid=$openid")
            appendLine("\tphone=$phone device=$hex")
            appendLine("\tcache=$pathCache storage=$pathStorage sdcard=$pathSdcard")
            appendLine("\tfile=feed_index.json db=morningbrief.db")
        }
        val sanitized = store.sanitize(raw)

        // 原始敏感值一个都不能留下
        listOf(email, token, openid, hex, phone, url, "api.morningbrief.example").forEach { sample ->
            assertFalse("脱敏后仍残留敏感样本: $sample", sanitized.contains(sample))
        }
        listOf("/data/", "/storage/", "/sdcard/", "MorningBrief-update.apk", "feed_index.json", "morningbrief.db").forEach { sample ->
            assertFalse("脱敏后仍残留路径/文件名: $sample", sanitized.contains(sample))
        }
        // 占位符全部出现
        listOf("<url>", "<path>", "<email>", "token=<redacted>", "openid=<redacted>", "<redacted>", "<phone>", "<file>").forEach { placeholder ->
            assertTrue("缺少脱敏占位符: $placeholder in $sanitized", sanitized.contains(placeholder))
        }
        // 非敏感结构保留：异常类名与栈帧仍在
        assertTrue(sanitized.contains("java.lang.IllegalStateException"))
    }

    @Test
    fun recordThrowablePersistsOnlyRedactedStack() {
        val throwable = IllegalStateException(
            "upload failed email=$email token=$token url=$url cache=$pathCache hex=$hex phone=$phone",
        )
        store.record(throwable)

        val recent = store.recent()
        assertEquals(1, recent.size)
        val saved = recent[0]
        assertTrue(saved.contains("java.lang.IllegalStateException"))
        listOf(email, token, openid, hex, phone, "api.morningbrief.example", "/data/").forEach { sample ->
            assertFalse("落盘崩溃栈残留敏感样本: $sample", saved.contains(sample))
        }
        assertTrue(saved.contains("<email>"))
        assertTrue(saved.contains("<redacted>"))
        assertTrue(saved.contains("<url>"))

        // 落盘到 SharedPreferences 的 JSON 文本同样不含敏感样本
        val persisted = context.getSharedPreferences("crash_store", Context.MODE_PRIVATE).getString("stacks", "") ?: ""
        assertTrue(persisted.isNotBlank())
        listOf(email, token, openid, phone, "/data/", "api.morningbrief.example").forEach { sample ->
            assertFalse("crash_store.xml 残留敏感样本: $sample", persisted.contains(sample))
        }
    }

    @Test
    fun keepsAtMostThreeStacksNewestFirstAndTruncates() {
        repeat(4) { i ->
            store.recordText("crash-$i $pathCache zhangsan$i@example.com")
        }
        val recent = store.recent()
        assertEquals(3, recent.size)
        assertEquals(listOf("crash-3", "crash-2", "crash-1"), recent.map { it.substringBefore(" ") })
        assertTrue(recent.none { it.contains("@example.com") || it.contains("/data/") })

        store.recordText("x".repeat(5000))
        assertEquals(4000, store.recent()[0].length)

        store.clear()
        assertTrue(store.recent().isEmpty())
    }
}