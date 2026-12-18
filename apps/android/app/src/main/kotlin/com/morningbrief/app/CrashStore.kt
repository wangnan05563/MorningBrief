package com.morningbrief.app

import android.content.Context
import android.util.Log
import org.json.JSONArray

/**
 * T06375：本地保留最近 3 份崩溃栈，写入前按隐私政策脱敏 URL、路径、文件名、邮箱、token/openid 与长标识。
 */
class CrashStore(context: Context) {
    private val prefs = context.getSharedPreferences("crash_store", Context.MODE_PRIVATE)

    fun record(throwable: Throwable) {
        recordText(Log.getStackTraceString(throwable))
    }

    fun recordText(raw: String) {
        val current = JSONArray(prefs.getString(KEY, "[]"))
        val next = JSONArray()
        next.put(sanitize(raw).take(4000))
        for (i in 0 until minOf(current.length(), MAX - 1)) {
            next.put(current.optString(i))
        }
        prefs.edit().putString(KEY, next.toString()).commit()
    }

    fun recent(): List<String> {
        val array = JSONArray(prefs.getString(KEY, "[]"))
        return (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    /**
     * 按隐私政策口径脱敏：顺序固定为 URL → 路径 → 邮箱 → 凭据 → 长设备标识/手机号 → 文件名，
     * 先处理包含子结构的长串（URL 里可能带 token/openid 与路径），避免局部替换后残留上下文。
     */
    internal fun sanitize(raw: String): String = raw
        .replace(URL_REGEX, "<url>")
        .replace(PATH_REGEX, "<path>")
        .replace(EMAIL_REGEX, "<email>")
        .replace(TOKEN_REGEX, "$1=<redacted>")
        .replace(OPENID_REGEX, "$1=<redacted>")
        .replace(HEX_REGEX, "<redacted>")
        .replace(PHONE_REGEX, "<phone>")
        .replace(FILE_REGEX, "<file>")

    private companion object {
        const val KEY = "stacks"
        const val MAX = 3

        val URL_REGEX = Regex("(?i)\\bhttps?://[^\\s\"'<>]+")
        val PATH_REGEX = Regex("(/data|/storage|/sdcard)[^\\s:]+")
        val EMAIL_REGEX = Regex("[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}")
        val TOKEN_REGEX = Regex("(?i)(token|authorization|bearer)[=: ]+[A-Za-z0-9._-]{12,}")
        val OPENID_REGEX = Regex("(?i)(openid)[=: ]+[A-Za-z0-9_-]{12,}")
        val HEX_REGEX = Regex("\\b[0-9a-fA-F]{32,}\\b")
        val PHONE_REGEX = Regex("\\b\\d{11}\\b")
        val FILE_REGEX = Regex(
            "\\b[\\w-]+\\.(?:apk|aab|json|db|log|txt|mp3|m4a|wav|png|jpg|jpeg|webp|xml|jks|properties)\\b",
        )
    }
}
