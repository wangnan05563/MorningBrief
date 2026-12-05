package com.morningbrief.app

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.player.MediaPlaybackController
import com.morningbrief.core.player.PlayerController
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltAndroidApp
class MorningBriefApplication : Application() {
    val container: AppDataContainer by lazy { AppDataContainer(this, isDebugBuild = BuildConfig.DEBUG) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var startupMaintenanceJob: Job? = null
    private var restoreQueueJob: Job? = null

    val player: PlayerController by lazy {
        MediaPlaybackController(this, appScope, container.contentRepository, container.settingsRepository).also { restoreQueue(it) }
    }

    override fun onCreate() {
        super.onCreate()
        // T06375：崩溃栈本地保留 3 份，写入前脱敏；随后交回系统默认处理器。
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { CrashStore(this).record(throwable) }
            previousHandler?.uncaughtException(thread, throwable)
        }
        // 触发惰性初始化：进程被杀后由系统重建时恢复队列与上次进度，但保持暂停。
        player
        // 某些测试/进程重建路径下 App Startup 的 WorkManagerInitializer 可能未执行；
        // 先显式兜底初始化，避免晨间离线调度在 Application.onCreate 直接崩溃。
        if (!WorkManager.isInitialized()) {
            runCatching { WorkManager.initialize(this, Configuration.Builder().build()) }
        }
        // T06565：进程重建后按设置恢复每日 06:30 的晨间离线包调度，关闭时确保取消。
        appScope.launch {
            val enabled = withContext(Dispatchers.IO) { container.settingsRepository.current().morningOfflineEnabled }
            // 启动调度失败不应让整个进程崩溃；下次进程重建会再对账。
            runCatching { MorningOfflineScheduler.sync(this@MorningBriefApplication, enabled) }
        }
        // T06369：启动时对账下载索引，完成态但文件被系统清理的记录标为可重试。
        startupMaintenanceJob = appScope.launch {
            withContext(Dispatchers.IO) {
                container.downloadManager.reconcile()
                // T06381/AC-12：进程重建后恢复未完成的下载；暂停态不自动复活。
                container.downloadManager.resumePending()
                // 生产内容同步（契约同小程序端）：隐私同意后才访问网络；
                // 先于自动下载执行，保证订阅频道与最新节目已落库。失败静默，本地缓存兜底。
                if (container.settingsRepository.current().privacyConsent) {
                    runCatching { container.contentRepository.refreshFromRemote() }
                    // T06999：注册匿名设备账号并重放离线用户数据（隐私同意后才访问网络）。
                    runCatching { container.userDataSync?.ensureRegistered() }
                    runCatching { container.userDataSync?.flushPending() }
                }
            }
            // T06376：启动时为已订阅频道补齐最新 N 期；无网络/非 Wi-Fi 时由下载器拒绝并给出错误码。
            delay(1_500)
            withContext(Dispatchers.IO) {
                AutoDownloadCoordinator(
                    repository = container.contentRepository,
                    settingsRepository = container.settingsRepository,
                    downloadManager = container.downloadManager,
                ).run()
            }
        }
    }

    /**
     * 页面可取消，但删除本地数据本身不能被页面销毁打断。
     * 页面只负责展示结果，Application 负责保证事务执行完成。
     */
    suspend fun deleteLocalData() = runLocalDataDeletion {
        LocalDataDeletion(this@MorningBriefApplication, container, player).deleteAll()
    }

    /**
     * 测试可注入隔离的删除事务，同时复用应用级的 NonCancellable 边界与维护协程取消逻辑。
     */
    internal suspend fun runLocalDataDeletion(block: suspend () -> Unit) = withContext(NonCancellable) {
        // 删除前先停掉仍可能写回队列/下载索引的启动维护协程。
        restoreQueueJob?.cancelAndJoin()
        startupMaintenanceJob?.cancelAndJoin()
        block()
    }

    private fun restoreQueue(controller: PlayerController) {
        restoreQueueJob = appScope.launch {
            val repository = container.contentRepository
            // T07177：优先按上次的收听计划恢复（顺序/当前项/倍速），旧数据再退回队列索引。
            val plan = runCatching {
                com.morningbrief.core.player.ListeningPlan.decode(
                    container.settingsRepository.current().listeningPlanJson,
                )
            }.getOrNull()
            if (plan != null) {
                val planned = withContext(Dispatchers.IO) {
                    plan.episodeIds.mapNotNull { repository.episode(it) }
                }
                if (planned.isNotEmpty()) {
                    controller.restorePlan(plan, planned)
                    return@launch
                }
            }
            val ids = withContext(Dispatchers.IO) { repository.queueIds().first() }
            if (ids.isEmpty()) return@launch
            val episodes = withContext(Dispatchers.IO) { ids.mapNotNull { repository.episode(it) } }
            if (episodes.isEmpty()) return@launch
            val progress = withContext(Dispatchers.IO) { repository.progressOf(episodes.first().id) }
            controller.restoreQueue(episodes, progress?.positionMs ?: 0L)
        }
    }

    override fun onTerminate() {
        player.release()
        appScope.cancel()
        super.onTerminate()
    }
}
