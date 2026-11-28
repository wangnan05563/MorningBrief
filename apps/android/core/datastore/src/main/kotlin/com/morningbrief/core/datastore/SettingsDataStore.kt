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
    val updateChannel: String = "stable",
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
    )
}
