package com.morningbrief.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.morningbrief.core.data.MorningOfflineGate
import com.morningbrief.core.data.assessMorningOfflineGate
import com.morningbrief.core.data.delayUntilNextMorningOffline
import com.morningbrief.core.data.retainMorningOfflineEpisodeIds
import com.morningbrief.core.data.selectMorningOfflineEpisodes
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

object MorningOfflineScheduler {
    const val UNIQUE_WORK_NAME = "morning-brief-morning-offline"
    const val TAG = "morning-offline-package"

    fun sync(context: Context, enabled: Boolean) {
        if (enabled) schedule(context) else cancel(context)
    }

    fun schedule(context: Context) {
        val initialDelayMs = delayUntilNextMorningOffline(ZonedDateTime.now()).toMillis().coerceAtLeast(0L)
        val request = PeriodicWorkRequestBuilder<MorningOfflineWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresCharging(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}

/**
 * T06565 晨间离线包：每天 06:30 由 WorkManager 在 Wi-Fi + 充电约束下运行，
 * 下载今日速览与继续收听前 3 条；空间不足/网络/充电不满足时按 15 分钟指数退避重试。
 */
class MorningOfflineWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MorningBriefApplication
        val container = app.container
        val settings = container.settingsRepository.current()
        val gate = assessMorningOfflineGate(
            enabled = settings.morningOfflineEnabled,
            networkAvailable = networkAvailable(),
            charging = isCharging(),
            freeBytes = app.filesDir.usableSpace,
        )
        when (gate) {
            MorningOfflineGate.Disabled -> return Result.success()
            is MorningOfflineGate.Retry -> {
                container.settingsRepository.recordMorningOfflineRun(
                    success = false,
                    message = gate.reason,
                    at = System.currentTimeMillis(),
                    episodeIds = settings.morningOfflineEpisodeIds,
                )
                return Result.retry()
            }
            MorningOfflineGate.Ready -> Unit
        }

        val episodes = container.contentRepository.episodes().first()
        val progress = container.contentRepository.progress().first()
        val queueIds = container.contentRepository.queueIds().first()
        val today = LocalDate.now().toString()
        val selection = selectMorningOfflineEpisodes(
            episodes = episodes,
            progress = progress,
            queueIds = queueIds,
            today = today,
        )

        val retainedIds = retainMorningOfflineEpisodeIds(
            ids = settings.morningOfflineEpisodeIds,
            episodes = episodes,
            keepDays = settings.morningOfflineKeepDays,
            today = today,
        )
        settings.morningOfflineEpisodeIds
            .filterNot { it in retainedIds }
            .forEach { container.downloadManager.delete(it) }

        if (selection.allEpisodes.isEmpty()) {
            container.settingsRepository.recordMorningOfflineRun(
                success = true,
                message = "今日暂无可下载的速览或续听内容",
                at = System.currentTimeMillis(),
                episodeIds = retainedIds,
            )
            return Result.success()
        }

        val recordsBefore = container.contentRepository.allDownloadRecords().associateBy { it.episodeId }
        val pending = selection.allEpisodes.filter { recordsBefore[it.id]?.state != "COMPLETED" }
        if (pending.isNotEmpty()) {
            container.downloadManager.downloadBatch(pending.map { it.id })
        }
        val recordsAfter = container.contentRepository.allDownloadRecords().associateBy { it.episodeId }
        val ready = selection.allEpisodes.filter { recordsAfter[it.id]?.state == "COMPLETED" }
        val failed = selection.allEpisodes.filterNot { recordsAfter[it.id]?.state == "COMPLETED" }
        val firstError = failed.firstNotNullOfOrNull { episode ->
            recordsAfter[episode.id]?.error?.substringAfter('|')?.takeIf { it.isNotBlank() }
        }
        val message = if (failed.isEmpty()) {
            "已准备 ${ready.size} 条离线内容"
        } else {
            "已准备 ${ready.size} 条，${failed.size} 条失败${firstError?.let { "：$it" }.orEmpty()}"
        }
        val trackedIds = retainedIds.toMutableSet().apply { addAll(ready.map { it.id }) }
        container.settingsRepository.recordMorningOfflineRun(
            success = failed.isEmpty(),
            message = message,
            at = System.currentTimeMillis(),
            episodeIds = trackedIds,
        )
        if (failed.isEmpty()) return Result.success()

        // 配额/空间/404 重试也不会成功，继续 Result.retry() 只会无意义地消耗电量。
        val permanentFailure = failed.all { episode ->
            recordsAfter[episode.id]?.error
                ?.substringBefore('|')
                ?.trim()
                .let { it == "ERR_QUOTA" || it == "ERR_SPACE" || it == "ERR_HTTP_404" }
        }
        return if (permanentFailure) Result.success() else Result.retry()
    }

    private fun networkAvailable(): Boolean {
        val manager = applicationContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun isCharging(): Boolean {
        val manager = applicationContext.getSystemService(BatteryManager::class.java)
        val status = manager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
        if (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL) {
            return true
        }
        val sticky = applicationContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        return (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }
}
