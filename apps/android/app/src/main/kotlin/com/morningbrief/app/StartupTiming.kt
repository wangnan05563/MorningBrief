package com.morningbrief.app

import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * 首页首帧的可观测锚点。
 *
 * 只记录时间，不参与业务逻辑；Activity 在 onCreate 开始时打开活动窗口计时，
 * 首页在加载态结束后调用一次，用于区分冷启动与热启动的首屏内容耗时。
 */
object StartupTiming {
    private const val TAG = "MorningBriefStartup"
    private const val HOME_CONTENT_MARK = "home_content"

    @Volatile
    private var activityCreateStartMs: Long = 0L

    @Volatile
    private var reported: Boolean = false

    @Volatile
    private var lastMetrics: Map<String, String> = emptyMap()

    fun markActivityCreate() {
        activityCreateStartMs = SystemClock.uptimeMillis()
    }

    /** 返回本次首屏可用的性能字段；重复调用返回首次结果，避免把二次进入误算成冷启动。 */
    fun reportHomeContentReady(): Map<String, String> {
        if (reported) return lastMetrics
        reported = true
        val now = SystemClock.uptimeMillis()
        val activityMs = if (activityCreateStartMs > 0L) now - activityCreateStartMs else -1L
        val processMs = now - Process.getStartUptimeMillis()
        val metrics = mapOf(
            "activity_ms" to activityMs.toString(),
            "process_ms" to processMs.toString(),
        )
        lastMetrics = metrics
        Log.i(TAG, "$HOME_CONTENT_MARK activity_ms=$activityMs process_ms=$processMs")
        return metrics
    }
}
