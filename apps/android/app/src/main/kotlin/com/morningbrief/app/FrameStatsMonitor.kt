package com.morningbrief.app

import android.view.FrameMetrics
import android.view.Window
import com.morningbrief.core.data.AnalyticsTracker

/**
 * T07165：本地掉帧采样。按窗口统计帧耗时，满 240 帧或退到后台时落一条
 * `perf_frames` 埋点（p95 / 超 2 帧预算比例），不采集任何用户内容。
 */
class FrameStatsMonitor(
    private val analytics: AnalyticsTracker,
    private val refreshRateHz: Float,
) : Window.OnFrameMetricsAvailableListener {
    private val durationsMs = ArrayList<Long>(FRAME_BATCH)
    private var jankFrames = 0

    override fun onFrameMetricsAvailable(
        window: Window,
        frameMetrics: FrameMetrics,
        dropCountSinceLastInvocation: Int,
    ) {
        val durationNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
        if (durationNs <= 0L) return
        val durationMs = durationNs / 1_000_000L
        durationsMs += durationMs
        val budgetMs = if (refreshRateHz > 1f) (1_000f / refreshRateHz) else 16.67f
        if (durationMs > budgetMs * 2f) jankFrames++
        if (durationsMs.size >= FRAME_BATCH) flush()
    }

    fun flush() {
        if (durationsMs.isEmpty()) return
        val sorted = durationsMs.sorted()
        val p95 = sorted[((sorted.size - 1) * 0.95f).toInt()]
        analytics.track(
            "perf_frames",
            mapOf(
                "frames" to sorted.size.toString(),
                "jank_frames" to jankFrames.toString(),
                "p95_ms" to p95.toString(),
                "refresh_hz" to "%.1f".format(refreshRateHz),
            ),
        )
        durationsMs.clear()
        jankFrames = 0
    }

    companion object {
        private const val FRAME_BATCH = 240
    }
}
