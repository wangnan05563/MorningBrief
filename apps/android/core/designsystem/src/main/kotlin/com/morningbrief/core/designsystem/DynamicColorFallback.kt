package com.morningbrief.core.designsystem

import android.util.Log
import androidx.compose.material3.ColorScheme

/** T06555：动态取色失败时保留可查询的诊断事件，最近 5 条。 */
object ThemeDiagnostics {
    private const val TAG = "MorningBriefTheme"
    private const val MAX_EVENTS = 5
    private val events = ArrayDeque<String>()

    @Synchronized
    fun recordDynamicColorFallback(cause: Throwable) {
        val event = "event=dynamic_color_fallback type=${cause.javaClass.simpleName} " +
            "message=${cause.message?.replace('\n', ' ')?.take(160).orEmpty()}"
        Log.w(TAG, event, cause)
        if (events.size >= MAX_EVENTS) events.removeFirst()
        events.addLast(event)
    }

    @Synchronized
    fun recent(): List<String> = events.toList()

    @Synchronized
    fun clear() = events.clear()
}

/**
 * 解析最终配色：动态色仅替换普通控件主色，品牌页面底、卡片与 Hero 始终使用 [DarkColors]/[LightColors]。
 * 系统不支持或取色抛异常时回退品牌色，并回调一次诊断事件。
 */
internal fun resolveDynamicColorScheme(
    darkTheme: Boolean,
    dynamicColor: Boolean,
    sdkInt: Int,
    dynamicScheme: () -> ColorScheme,
    onFailure: (Throwable) -> Unit = {},
): ColorScheme {
    val base = if (darkTheme) DarkColors else LightColors
    if (!dynamicColor || sdkInt < 31) return base
    return try {
        val dynamic = dynamicScheme()
        base.copy(
            primary = dynamic.primary,
            onPrimary = dynamic.onPrimary,
            primaryContainer = dynamic.primaryContainer,
            onPrimaryContainer = dynamic.onPrimaryContainer,
            secondary = dynamic.secondary,
            onSecondary = dynamic.onSecondary,
        )
    } catch (error: Exception) {
        onFailure(error)
        base
    }
}
