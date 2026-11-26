package com.morningbrief.app

import android.content.Context
import org.json.JSONArray
import java.io.PrintWriter
import java.io.StringWriter

/**
 * T06375：本地保留最近 3 份崩溃栈，写入前脱敏路径、邮箱、长 token。
 */
class CrashStore(context: Context) {
    private val prefs = context.getSharedPreferences("crash_store", Context.MODE_PRIVATE)

    fun record(throwable: Throwable) {
        val writer = StringWriter()
        throwable.printStackTrace(PrintWriter(writer))
        recordText(writer.toString())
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

    internal fun sanitize(raw: String): String = raw
        .replace(Regex("(/data|/storage|/sdcard)[^\\s:]+"), "<path>")
        .replace(Regex("[\\w.+-]+@[\\w.-]+\\.[A-Za-z]{2,}"), "<email>")
        .replace(Regex("(?i)(token|authorization|bearer)[=: ]+[A-Za-z0-9._-]{12,}"), "$1=<redacted>")
        .replace(Regex("\\b[0-9a-fA-F]{32,}\\b"), "<redacted>")
        .replace(Regex("\\b\\d{11}\\b"), "<phone>")

    private companion object {
        const val KEY = "stacks"
        const val MAX = 3
    }
}
