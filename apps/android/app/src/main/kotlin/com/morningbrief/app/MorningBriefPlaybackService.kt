package com.morningbrief.app

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.morningbrief.core.player.MediaPlaybackController

/**
 * T06368：把应用内唯一的 ExoPlayer 暴露为 MediaSession，交给系统媒体通知与锁屏控制。
 * T06378：升级为 MediaLibrarySession，向 Android Auto 暴露扁平的当前播放队列，车机可直接选节目。
 * 同一实例避免「通知在播、页面暂停」的双播放器问题。
 */
class MorningBriefPlaybackService : MediaLibraryService() {
    private var librarySession: MediaLibrarySession? = null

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
        librarySession = MediaLibrarySession.Builder(this, controller.mediaPlayer, LibraryCallback())
            .setSessionActivity(sessionActivity)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = librarySession

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // 进程被系统回收后重建服务；是否续播由 PlayerController 的持久化 active 标记决定。
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 用户只是划掉任务时，正在播放的内容继续在通知栏可控；暂停态则随服务回收。
        val playing = librarySession?.player?.isPlaying == true
        if (!playing) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        librarySession?.release()
        librarySession = null
        super.onDestroy()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): com.google.common.util.concurrent.ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(rootItem(), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): com.google.common.util.concurrent.ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            if (parentId != ROOT_ID) {
                return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params))
            }
            val player = session.player
            val children = (0 until player.mediaItemCount).map { index ->
                browsableItem(player.getMediaItemAt(index))
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(children), params))
        }

    }

    private fun browsableItem(item: MediaItem): MediaItem = item.buildUpon()
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.mediaMetadata.title)
                .setArtist(item.mediaMetadata.artist)
                .setArtworkUri(item.mediaMetadata.artworkUri)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .build(),
        )
        .build()

    private fun rootItem(): MediaItem = MediaItem.Builder()
        .setMediaId(ROOT_ID)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle("播放队列")
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .build(),
        )
        .build()

    private companion object {
        const val ROOT_ID = "morningbrief_root"
    }
}
