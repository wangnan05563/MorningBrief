package com.morningbrief.app

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.morningbrief.core.designsystem.MorningBriefTheme

class MainActivity : ComponentActivity() {
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        StartupTiming.markActivityCreate()
        super.onCreate(savedInstanceState)
        val app = application as MorningBriefApplication
        setContent {
            val updateManager = androidx.compose.runtime.remember { UpdateManager(this) }
            if (updateManager.shouldBlock()) {
                UpdateScreen(blocked = true)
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
        mediaControllerFuture?.let(MediaController::releaseFuture)
        mediaControllerFuture = null
        super.onStop()
    }
}
