package com.morningbrief.app

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.morningbrief.core.player.MediaPlaybackController

/**
 * T06368：把应用内唯一的 ExoPlayer 暴露为 MediaSession，交给系统媒体通知与锁屏控制。
 * 同一实例避免「通知在播、页面暂停」的双播放器问题。
 */
class MorningBriefPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as? MorningBriefApplication ?: return
        val controller = app.player as? MediaPlaybackController ?: return
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        mediaSession = MediaSession.Builder(this, controller.mediaPlayer)
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 用户只是划掉任务时，正在播放的内容继续在通知栏可控；暂停态则随服务回收。
        val playing = mediaSession?.player?.isPlaying == true
        if (!playing) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }
}
