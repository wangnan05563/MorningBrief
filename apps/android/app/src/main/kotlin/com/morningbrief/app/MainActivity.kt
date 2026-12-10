package com.morningbrief.app

import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.morningbrief.core.designsystem.MorningBriefTheme

class MainActivity : ComponentActivity() {
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null
    private var frameStatsMonitor: FrameStatsMonitor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // T06840：显式声明 edge-to-edge。targetSdk 35 在 Android 15 上本就强制全屏绘制，
        // 主动调用让 26..34 的行为与 15 一致，避免同一套布局在两代系统上表现不同；
        // 系统栏让位统一交给 Compose 的 WindowInsets（见 MainScaffold / OnboardingScreen），
        // 不写死任何状态栏/导航栏高度。
        enableEdgeToEdge()
        // 旋转、分屏、字体变化都会重建 Activity，但进程没有重启，不能重复记冷启动。
        if (savedInstanceState == null) {
            StartupTiming.markActivityCreate()
        }
        super.onCreate(savedInstanceState)
        val app = application as MorningBriefApplication
        // T07165：掉帧采样挂在当前窗口上，退后台时收口一条 perf_frames。
        frameStatsMonitor = FrameStatsMonitor(
            analytics = app.container.analytics,
            refreshRateHz = windowManager.defaultDisplay.refreshRate,
        ).also { window.addOnFrameMetricsAvailableListener(it, Handler(Looper.getMainLooper())) }
        if (savedInstanceState == null) {
            app.container.analytics.track(
                "app_cold_start",
                mapOf("version" to BuildConfig.VERSION_NAME, "debug" to BuildConfig.DEBUG.toString()),
            )
        }
        setContent {
            val updateManager = remember { UpdateManager(this) }
            var updateInfo by remember { mutableStateOf(updateManager.manifest()) }
            // T06375：内置清单先保证快速阻断，再异步刷新远端清单；失败不影响已有门槛。
            LaunchedEffect(Unit) {
                updateInfo = updateManager.refreshManifest()
            }
            if (updateManager.shouldBlock(updateInfo)) {
                UpdateScreen(blocked = true, manager = updateManager, info = updateInfo)
                return@setContent
            }
            val settings by app.container.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
            val darkTheme = when (settings?.themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            MorningBriefTheme(
                darkTheme = darkTheme,
                dynamicColor = settings?.dynamicColor ?: true,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    MorningBriefApp(app.container, app.player)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // 绑定一个 MediaController，MediaSessionService 才会启动通知管理器并进入前台。
        val token = SessionToken(this, ComponentName(this, MorningBriefPlaybackService::class.java))
        mediaControllerFuture = MediaController.Builder(this, token).buildAsync()
    }

    override fun onStop() {
        frameStatsMonitor?.flush()
        mediaControllerFuture?.let(MediaController::releaseFuture)
        mediaControllerFuture = null
        super.onStop()
    }

    override fun onDestroy() {
        frameStatsMonitor?.let {
            it.flush()
            window.removeOnFrameMetricsAvailableListener(it)
        }
        frameStatsMonitor = null
        super.onDestroy()
    }
}
