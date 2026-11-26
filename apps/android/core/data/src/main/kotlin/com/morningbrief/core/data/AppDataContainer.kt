package com.morningbrief.core.data

import android.content.Context
import com.morningbrief.core.data.security.EncryptedTokenStore
import com.morningbrief.core.database.MorningBriefDatabase
import com.morningbrief.core.datastore.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 轻量手工容器，避免在骨架阶段引入 Hilt 聚合任务的构建风险。
 * 页面/服务只通过该入口取依赖，后续可平滑替换为 Hilt Module。
 */
class AppDataContainer(context: Context) {
    private val appContext = context.applicationContext
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: MorningBriefDatabase by lazy { MorningBriefDatabase.build(appContext) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }
    val tokenStore: EncryptedTokenStore by lazy { EncryptedTokenStore(appContext) }
    val contentRepository: ContentRepository by lazy { ContentRepository(LocalContentRepository(database)) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(settingsDataStore) }
    val downloadManager: DownloadManager by lazy {
        DownloadManager(appContext, contentRepository, settingsRepository, downloadScope)
    }
}
