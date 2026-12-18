package com.morningbrief.app

import android.view.FrameMetrics
import android.view.Window
import com.morningbrief.core.data.AnalyticsTracker
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * T07165：本地掉帧采样。按窗口统计帧耗时，满 240 帧或退到后台时落一条
 * `perf_frames` 埋点（p95 / 超 2 帧预算比例），不采集任何用户内容。
 *
 * 主线程只负责收集帧时长；排序、聚合和文件写入都放到 IO 协程，避免退后台
 * 或 Activity 销毁瞬间占住主线程。
 */
class FrameStatsMonitor(
    private val analytics: AnalyticsTracker,
    private val refreshRateHz: Float,
) : Window.OnFrameMetricsAvailableListener {
    // 用预分配基础类型数组收集，避免每帧装箱分配触发 GC 抖动。
    private val durationsNs = LongArray(FRAME_BATCH)
    private var sampleCount = 0
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onFrameMetricsAvailable(
        window: Window,
        frameMetrics: FrameMetrics,
        dropCountSinceLastInvocation: Int,
    ) {
        val durationNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
        if (durationNs <= 0L) return
        durationsNs[sampleCount++] = durationNs
        if (sampleCount >= FRAME_BATCH) flush()
    }

    fun flush() {
        val count = sampleCount
        if (count == 0) return
        // 在主线程只做定长数组拷贝并复位计数，换算/排序/写盘都放到 IO 协程。
        val batchNs = durationsNs.copyOf(count)
        sampleCount = 0
        ioScope.launch {
            val batchMs = List(count) { batchNs[it] / 1_000_000L }
            val payload = frameStatsPayload(batchMs, refreshRateHz) ?: return@launch
            analytics.track("perf_frames", payload)
        }
    }

    companion object {
        private const val FRAME_BATCH = 240
    }
}

/** 把一批帧时长聚合成埋点字段；空批次返回 null。抽成纯函数便于 JVM 单测。 */
internal fun frameStatsPayload(
    durationsMs: List<Long>,
    refreshRateHz: Float,
): Map<String, String>? {
    if (durationsMs.isEmpty()) return null
    val sorted = durationsMs.sorted()
    val p95 = sorted[((sorted.size - 1) * 0.95f).toInt()]
    val budgetMs = if (refreshRateHz > 1f) (1_000f / refreshRateHz) else 16.67f
    val jankFrames = durationsMs.count { it > budgetMs * 2f }
    return mapOf(
        "frames" to sorted.size.toString(),
        "jank_frames" to jankFrames.toString(),
        "p95_ms" to p95.toString(),
        "refresh_hz" to String.format(Locale.US, "%.1f", refreshRateHz),
    )
}
