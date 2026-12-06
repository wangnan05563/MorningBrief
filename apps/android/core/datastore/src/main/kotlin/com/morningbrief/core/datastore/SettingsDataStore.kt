package com.morningbrief.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class AppSettings(
    val privacyAccepted: Boolean = false,
    val privacyConsent: Boolean = privacyAccepted,
    val deviceId: String = "",
    val userJson: String? = null,
    val defaultSpeed: Float = 1.0f,
    val autoPlayNext: Boolean = true,
    val wifiOnlyAutoplay: Boolean = true,
    val wifiOnlyDownload: Boolean = true,
    val skipSilence: Boolean = false,
    val volumeBoost: Boolean = false,
    val pauseRewindMs: Long = 5000L,
    val autoDownloadNew: Boolean = false,
    val autoDownloadKeepCount: Int = 2,
    val themeMode: String = "system",
    val dynamicColor: Boolean = true,
    val downloadLimitBytes: Long = 2L * 1024 * 1024 * 1024,
    val preferredChannelIds: Set<String> = emptySet(),
    /** T07173：首页偏爱卡片被用户跳过/保存后不再自动出现。 */
    val preferenceCardDismissed: Boolean = false,
    /** T07181：首页模块显隐（模块 id 集合，空表示全部展示）。 */
    val homeHiddenModules: Set<String> = emptySet(),
    /** T07181：首页内容区模块顺序（空表示使用默认顺序）。 */
    val homeModuleOrder: List<String> = emptyList(),
    /** T07177：最近一次收听计划（JSON），用于进程重启后续听。 */
    val listeningPlanJson: String = "",
    val updateChannel: String = "stable",
    /**
     * 预留开关：当前没有 UI 入口，本地事件日志不受它控制（始终只写本机、不上传）；
     * 未来接入上报 drain 时，用它控制是否上传，而不是阻止本地记录。
     */
    val analyticsEnabled: Boolean = false,
    val lastSyncAt: Long = 0L,
    val introSeen: Boolean = false,
    val bindingOnboarded: Boolean = false,
    val notificationsAsked: Boolean = false,
    val morningOfflineEnabled: Boolean = false,
    val morningOfflineKeepDays: Int = 7,
    val morningOfflineLastRunAt: Long = 0L,
    val morningOfflineLastSuccess: Boolean = true,
    val morningOfflineLastResult: String = "",
    val morningOfflineEpisodeIds: Set<String> = emptySet(),
    /** T06998：设置页手动配置的服务端地址（已 normalize），空表示自动发现。 */
    val manualBaseUrl: String? = null,
    /** 最近一次探测成功的服务端地址，冷启动优先复用。 */
    val lastSuccessBaseUrl: String? = null,
    /** T06998/T07000：最近一次内容同步结果，用于设置页状态展示。 */
    val serverLastSyncAt: Long = 0L,
    val serverLastSyncSuccess: Boolean = false,
    val serverLastSyncMessage: String = "",
)

object SettingsKeys {
    val privacyAccepted = booleanPreferencesKey("privacy_accepted")
    val privacyConsent = booleanPreferencesKey("privacy_consent")
    val deviceId = stringPreferencesKey("device_id")
    val userJson = stringPreferencesKey("user_json")
    val defaultSpeed = floatPreferencesKey("default_speed")
    val autoPlayNext = booleanPreferencesKey("auto_play_next")
    val wifiOnlyAutoplay = booleanPreferencesKey("wifi_only_autoplay")
    val wifiOnlyDownload = booleanPreferencesKey("wifi_only_download")
    val skipSilence = booleanPreferencesKey("skip_silence")
    val volumeBoost = booleanPreferencesKey("volume_boost")
    val pauseRewindMs = longPreferencesKey("pause_rewind_ms")
    val autoDownloadNew = booleanPreferencesKey("auto_download_new")
    val autoDownloadKeepCount = longPreferencesKey("auto_download_keep_count")
    val themeMode = stringPreferencesKey("theme_mode")
    val dynamicColor = booleanPreferencesKey("dynamic_color")
    val downloadLimitBytes = longPreferencesKey("download_limit_bytes")
    val preferredChannelIds = stringSetPreferencesKey("preferred_channel_ids")
    val preferenceCardDismissed = booleanPreferencesKey("preference_card_dismissed")
    val homeHiddenModules = stringSetPreferencesKey("home_hidden_modules")
    val homeModuleOrder = stringPreferencesKey("home_module_order")
    val listeningPlan = stringPreferencesKey("listening_plan")
    val updateChannel = stringPreferencesKey("update_channel")
    val analyticsEnabled = booleanPreferencesKey("analytics_enabled")
    val lastSyncAt = longPreferencesKey("last_sync_at")
    val introSeen = booleanPreferencesKey("intro_seen")
    val bindingOnboarded = booleanPreferencesKey("binding_onboarded")
    val notificationsAsked = booleanPreferencesKey("notifications_asked")
    val morningOfflineEnabled = booleanPreferencesKey("morning_offline_enabled")
    val morningOfflineKeepDays = longPreferencesKey("morning_offline_keep_days")
    val morningOfflineLastRunAt = longPreferencesKey("morning_offline_last_run_at")
    val morningOfflineLastSuccess = booleanPreferencesKey("morning_offline_last_success")
    val morningOfflineLastResult = stringPreferencesKey("morning_offline_last_result")
    val morningOfflineEpisodeIds = stringSetPreferencesKey("morning_offline_episode_ids")
    val manualBaseUrl = stringPreferencesKey("manual_base_url")
    val lastSuccessBaseUrl = stringPreferencesKey("last_success_base_url")
    val serverLastSyncAt = longPreferencesKey("server_last_sync_at")
    val serverLastSyncSuccess = booleanPreferencesKey("server_last_sync_success")
    val serverLastSyncMessage = stringPreferencesKey("server_last_sync_message")
}

class SettingsDataStore(private val context: Context) {
    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map(::toSettings)

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit(block)
    }

    suspend fun ensureDeviceId(): String {
        val existing = context.settingsDataStore.data.map { it[SettingsKeys.deviceId] }.first()
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        context.settingsDataStore.edit { it[SettingsKeys.deviceId] = generated }
        return generated
    }

    suspend fun setPrivacyAccepted(value: Boolean) = update {
        it[SettingsKeys.privacyAccepted] = value
        it[SettingsKeys.privacyConsent] = value
    }

    suspend fun setThemeMode(value: String) = update { it[SettingsKeys.themeMode] = value }

    suspend fun setPreferredChannels(ids: Set<String>) = update { it[SettingsKeys.preferredChannelIds] = ids }

    suspend fun setUserJson(value: String?) = update {
        if (value == null) it.remove(SettingsKeys.userJson) else it[SettingsKeys.userJson] = value
    }

    suspend fun setManualBaseUrl(value: String?) = update {
        if (value == null) it.remove(SettingsKeys.manualBaseUrl) else it[SettingsKeys.manualBaseUrl] = value
    }

    suspend fun setLastSuccessBaseUrl(value: String) = update {
        it[SettingsKeys.lastSuccessBaseUrl] = value
    }

    suspend fun setServerSyncResult(success: Boolean, message: String, at: Long) = update {
        it[SettingsKeys.serverLastSyncAt] = at
        it[SettingsKeys.serverLastSyncSuccess] = success
        it[SettingsKeys.serverLastSyncMessage] = message
    }

    private fun toSettings(preferences: Preferences): AppSettings = AppSettings(
        privacyAccepted = preferences[SettingsKeys.privacyAccepted] ?: false,
        privacyConsent = preferences[SettingsKeys.privacyConsent]
            ?: preferences[SettingsKeys.privacyAccepted]
            ?: false,
        deviceId = preferences[SettingsKeys.deviceId].orEmpty(),
        userJson = preferences[SettingsKeys.userJson],
        defaultSpeed = preferences[SettingsKeys.defaultSpeed] ?: 1.0f,
        autoPlayNext = preferences[SettingsKeys.autoPlayNext] ?: true,
        wifiOnlyAutoplay = preferences[SettingsKeys.wifiOnlyAutoplay] ?: true,
        wifiOnlyDownload = preferences[SettingsKeys.wifiOnlyDownload] ?: true,
        skipSilence = preferences[SettingsKeys.skipSilence] ?: false,
        volumeBoost = preferences[SettingsKeys.volumeBoost] ?: false,
        pauseRewindMs = preferences[SettingsKeys.pauseRewindMs] ?: 5000L,
        autoDownloadNew = preferences[SettingsKeys.autoDownloadNew] ?: false,
        autoDownloadKeepCount = (preferences[SettingsKeys.autoDownloadKeepCount] ?: 2L).toInt(),
        themeMode = preferences[SettingsKeys.themeMode] ?: "system",
        dynamicColor = preferences[SettingsKeys.dynamicColor] ?: true,
        downloadLimitBytes = preferences[SettingsKeys.downloadLimitBytes] ?: 2L * 1024 * 1024 * 1024,
        preferredChannelIds = preferences[SettingsKeys.preferredChannelIds].orEmpty(),
        preferenceCardDismissed = preferences[SettingsKeys.preferenceCardDismissed] ?: false,
        homeHiddenModules = preferences[SettingsKeys.homeHiddenModules].orEmpty(),
        homeModuleOrder = preferences[SettingsKeys.homeModuleOrder]
            .orEmpty()
            .split(',')
            .map(String::trim)
            .filter(String::isNotBlank),
        listeningPlanJson = preferences[SettingsKeys.listeningPlan].orEmpty(),
        updateChannel = preferences[SettingsKeys.updateChannel] ?: "stable",
        analyticsEnabled = preferences[SettingsKeys.analyticsEnabled] ?: false,
        lastSyncAt = preferences[SettingsKeys.lastSyncAt] ?: 0L,
        introSeen = preferences[SettingsKeys.introSeen] ?: false,
        bindingOnboarded = preferences[SettingsKeys.bindingOnboarded] ?: false,
        notificationsAsked = preferences[SettingsKeys.notificationsAsked] ?: false,
        morningOfflineEnabled = preferences[SettingsKeys.morningOfflineEnabled] ?: false,
        morningOfflineKeepDays = (preferences[SettingsKeys.morningOfflineKeepDays] ?: 7L).toInt(),
        morningOfflineLastRunAt = preferences[SettingsKeys.morningOfflineLastRunAt] ?: 0L,
        morningOfflineLastSuccess = preferences[SettingsKeys.morningOfflineLastSuccess] ?: true,
        morningOfflineLastResult = preferences[SettingsKeys.morningOfflineLastResult].orEmpty(),
        morningOfflineEpisodeIds = preferences[SettingsKeys.morningOfflineEpisodeIds].orEmpty(),
        manualBaseUrl = preferences[SettingsKeys.manualBaseUrl]?.takeIf { it.isNotBlank() },
        lastSuccessBaseUrl = preferences[SettingsKeys.lastSuccessBaseUrl]?.takeIf { it.isNotBlank() },
        serverLastSyncAt = preferences[SettingsKeys.serverLastSyncAt] ?: 0L,
        serverLastSyncSuccess = preferences[SettingsKeys.serverLastSyncSuccess] ?: false,
        serverLastSyncMessage = preferences[SettingsKeys.serverLastSyncMessage].orEmpty(),
    )
}
