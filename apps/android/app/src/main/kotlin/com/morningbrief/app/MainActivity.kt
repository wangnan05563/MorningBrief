package com.morningbrief.app

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Box
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.morningbrief.core.designsystem.MorningBriefTheme

class MainActivity : ComponentActivity() {
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MorningBriefApplication
        setContent {
            MorningBriefTheme {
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
