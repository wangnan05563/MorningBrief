package com.morningbrief.core.data

import com.morningbrief.core.datastore.AppSettings
import com.morningbrief.core.datastore.SettingsDataStore
import com.morningbrief.core.datastore.SettingsKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SettingsRepository(private val store: SettingsDataStore) {
    val settings: Flow<AppSettings> = store.settings

    suspend fun current(): AppSettings = store.current()

    suspend fun ensureDeviceId(): String = store.ensureDeviceId()

    /**
     * 删除本地数据时清理设备/账号/频道偏好与晨间离线索引。
     * 保留主题、隐私同意与引导状态，避免删除后倒退到 onboarding。
     */
    suspend fun clearPersonalState() = store.update { preferences ->
        preferences.remove(SettingsKeys.deviceId)
        preferences.remove(SettingsKeys.userJson)
        preferences.remove(SettingsKeys.preferredChannelIds)
        preferences.remove(SettingsKeys.lastSyncAt)
        preferences.remove(SettingsKeys.bindingOnboarded)
        preferences.remove(SettingsKeys.morningOfflineEnabled)
        preferences.remove(SettingsKeys.morningOfflineKeepDays)
        preferences.remove(SettingsKeys.morningOfflineLastRunAt)
        preferences.remove(SettingsKeys.morningOfflineLastSuccess)
        preferences.remove(SettingsKeys.morningOfflineLastResult)
        preferences.remove(SettingsKeys.morningOfflineEpisodeIds)
        preferences.remove(SettingsKeys.analyticsEnabled)
    }

    suspend fun setPrivacyAccepted(value: Boolean) = store.setPrivacyAccepted(value)

    suspend fun setThemeMode(value: String) = store.setThemeMode(value)

    suspend fun setDynamicColor(value: Boolean) = store.update { it[SettingsKeys.dynamicColor] = value }

    suspend fun setPreferredChannels(ids: Set<String>) = store.setPreferredChannels(ids)

    /**
     * 保存偏好频道并关闭偏爱卡片。两个字段必须在同一次 DataStore update 中写入，
     * 避免“偏好已保存但卡片仍在”的半成功状态。
     */
    suspend fun savePreferredChannels(ids: Set<String>) = store.update { preferences ->
        if (ids.isNotEmpty()) {
            preferences[SettingsKeys.preferredChannelIds] = ids
        }
        preferences[SettingsKeys.preferenceCardDismissed] = true
    }

    suspend fun dismissPreferenceCard() = store.update {
        it[SettingsKeys.preferenceCardDismissed] = true
    }

    suspend fun setHomeHiddenModules(ids: Set<String>) = store.update {
        it[SettingsKeys.homeHiddenModules] = ids
    }

    suspend fun setHomeModuleOrder(ids: List<String>) = store.update {
        it[SettingsKeys.homeModuleOrder] = ids.joinToString(",")
    }

    /** 首页布局的两个字段一次写入，避免快速连点时后一次基于旧快照覆盖前一次。 */
    suspend fun setHomeModules(order: List<String>, hidden: Set<String>) = store.update {
        it[SettingsKeys.homeModuleOrder] = order.joinToString(",")
        it[SettingsKeys.homeHiddenModules] = hidden
    }

    suspend fun setListeningPlan(json: String) = store.update {
        if (json.isBlank()) it.remove(SettingsKeys.listeningPlan) else it[SettingsKeys.listeningPlan] = json
    }

    suspend fun setUserJson(value: String?) = store.setUserJson(value)

    suspend fun setSpeed(value: Float) = store.update { it[SettingsKeys.defaultSpeed] = value }

    suspend fun setAutoPlayNext(value: Boolean) = store.update { it[SettingsKeys.autoPlayNext] = value }

    suspend fun setWifiOnlyAutoplay(value: Boolean) = store.update { it[SettingsKeys.wifiOnlyAutoplay] = value }

    suspend fun setWifiOnlyDownload(value: Boolean) = store.update { it[SettingsKeys.wifiOnlyDownload] = value }

    suspend fun setSkipSilence(value: Boolean) = store.update { it[SettingsKeys.skipSilence] = value }

    suspend fun setVolumeBoost(value: Boolean) = store.update { it[SettingsKeys.volumeBoost] = value }

    suspend fun setPauseRewindMs(value: Long) = store.update {
        it[SettingsKeys.pauseRewindMs] = value.coerceIn(0L, 30000L)
    }

    suspend fun setAutoDownloadNew(value: Boolean) = store.update {
        it[SettingsKeys.autoDownloadNew] = value
    }

    suspend fun setAutoDownloadKeepCount(value: Int) = store.update {
        it[SettingsKeys.autoDownloadKeepCount] = value.coerceIn(1, 10).toLong()
    }

    suspend fun setDownloadLimitBytes(value: Long) = store.update {
        it[SettingsKeys.downloadLimitBytes] = value.coerceAtLeast(256L * 1024 * 1024)
    }

    suspend fun setUpdateChannel(value: String) = store.update { it[SettingsKeys.updateChannel] = value }

    suspend fun setAnalyticsEnabled(value: Boolean) = store.update { it[SettingsKeys.analyticsEnabled] = value }

    suspend fun setLastSyncAt(value: Long) = store.update { it[SettingsKeys.lastSyncAt] = value }

    suspend fun setIntroSeen(value: Boolean) = store.update { it[SettingsKeys.introSeen] = value }

    suspend fun setBindingOnboarded(value: Boolean) = store.update { it[SettingsKeys.bindingOnboarded] = value }

    suspend fun setNotificationsAsked(value: Boolean) = store.update { it[SettingsKeys.notificationsAsked] = value }

    suspend fun setManualBaseUrl(value: String?) = store.setManualBaseUrl(value)

    suspend fun setLastSuccessBaseUrl(value: String) = store.setLastSuccessBaseUrl(value)

    suspend fun recordServerSync(success: Boolean, message: String, at: Long = System.currentTimeMillis()) =
        store.setServerSyncResult(success, message, at)

    suspend fun setMorningOfflineEnabled(value: Boolean) = store.update {
        it[SettingsKeys.morningOfflineEnabled] = value
    }

    suspend fun setMorningOfflineKeepDays(value: Int) = store.update {
        it[SettingsKeys.morningOfflineKeepDays] = value.takeIf { days -> days in MORNING_OFFLINE_KEEP_DAY_OPTIONS }
            ?.toLong()
            ?: 7L
    }

    /** 记录一次晨间离线包运行结果；`episodeIds` 只保留仍在保留期内的离线包文件索引，用于后续清理。 */
    suspend fun recordMorningOfflineRun(
        success: Boolean,
        message: String,
        at: Long,
        episodeIds: Set<String>,
    ) = store.update {
        it[SettingsKeys.morningOfflineLastRunAt] = at
        it[SettingsKeys.morningOfflineLastSuccess] = success
        it[SettingsKeys.morningOfflineLastResult] = message
        it[SettingsKeys.morningOfflineEpisodeIds] = episodeIds
    }

    fun preferredChannelIds(): Flow<Set<String>> = settings.map { it.preferredChannelIds }
}

val MORNING_OFFLINE_KEEP_DAY_OPTIONS = listOf(3, 7, 14)
