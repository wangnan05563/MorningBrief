package com.morningbrief.core.data

/** 晨间离线包前置条件；网络与充电同时由 WorkManager 约束保证，这里再做一次运行期复核。 */
sealed interface MorningOfflineGate {
    data object Ready : MorningOfflineGate
    data object Disabled : MorningOfflineGate
    data class Retry(val reason: String) : MorningOfflineGate
}

const val MORNING_OFFLINE_MIN_FREE_BYTES = 500L * 1024 * 1024

fun assessMorningOfflineGate(
    enabled: Boolean,
    networkAvailable: Boolean,
    charging: Boolean,
    freeBytes: Long,
): MorningOfflineGate = when {
    !enabled -> MorningOfflineGate.Disabled
    !networkAvailable -> MorningOfflineGate.Retry("网络不可用，等待恢复后重试")
    !charging -> MorningOfflineGate.Retry("设备未充电，等待充电后重试")
    freeBytes < MORNING_OFFLINE_MIN_FREE_BYTES ->
        MorningOfflineGate.Retry("存储空间不足：剩余 ${formatGigabytes(freeBytes)}，至少需要 500MB")
    else -> MorningOfflineGate.Ready
}

private fun formatGigabytes(bytes: Long): String =
    if (bytes >= 1024L * 1024 * 1024) {
        "%.1fGB".format(bytes / (1024.0 * 1024 * 1024))
    } else {
        "${bytes / (1024L * 1024)}MB"
    }
