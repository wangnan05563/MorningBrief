package com.morningbrief.core.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.morningbrief.core.model.Episode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 单例播放内核：Media3 ExoPlayer + 队列。T06367/T06368 会在其上加全屏 UI 与 MediaSession。
 * 所有方法必须在主线程调用。
 */
class MediaPlaybackController(
    context: Context,
    private val scope: CoroutineScope,
) : PlayerController {
    private val player = ExoPlayer.Builder(context).build()
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var queue: List<Episode> = emptyList()
    private var index: Int = -1
    private var ticker: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = publish()

            override fun onPlaybackStateChanged(playbackState: Int) = publish()

            override fun onPlayerError(error: PlaybackException) {
                _state.update { it.copy(error = error.errorCodeName, isPlaying = false) }
                stopTicker()
            }
        })
    }

    override fun play(episode: Episode) {
        val current = queue.getOrNull(index)
        if (current?.id == episode.id && player.mediaItemCount > 0) {
            player.play()
            startTicker()
            return
        }
        playQueue(listOf(episode), 0)
    }

    override fun playQueue(episodes: List<Episode>, startIndex: Int) {
        if (episodes.isEmpty()) return
        queue = episodes
        index = startIndex.coerceIn(0, episodes.lastIndex)
        player.setMediaItems(episodes.map(::toMediaItem), index, 0L)
        player.prepare()
        player.playWhenReady = true
        startTicker()
        publish()
    }

    override fun toggle() {
        if (player.isPlaying) player.pause() else player.play()
        startTicker()
        publish()
    }

    override fun pause() {
        player.pause()
        publish()
    }

    override fun next() {
        if (queue.isEmpty()) return
        index = (index + 1) % queue.size
        player.seekToDefaultPosition(index)
        player.play()
        startTicker()
        publish()
    }

    override fun previous() {
        if (queue.isEmpty()) return
        index = if (index > 0) index - 1 else queue.lastIndex
        player.seekToDefaultPosition(index)
        player.play()
        startTicker()
        publish()
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
        publish()
    }

    override fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed.coerceIn(0.5f, 3.0f))
        _state.update { it.copy(speed = speed) }
    }

    override fun release() {
        stopTicker()
        player.release()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch(Dispatchers.Main.immediate) {
            while (isActive) {
                publish()
                delay(if (player.isPlaying) 500L else 1_500L)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun publish() {
        val episode = queue.getOrNull(index)
        val duration = player.duration.takeIf { it > 0 } ?: episode?.durationMs ?: 0L
        _state.update {
            PlaybackState(
                episode = episode,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                speed = player.playbackParameters.speed,
                queueSize = queue.size,
                queueIndex = index,
                error = null,
            )
        }
        if (!player.isPlaying && player.playbackState == Player.STATE_IDLE) stopTicker()
    }

    private fun toMediaItem(episode: Episode): MediaItem {
        val artwork = episode.coverUrl?.takeIf { it.startsWith("http") }?.let { android.net.Uri.parse(it) }
        return MediaItem.Builder()
            .setMediaId(episode.id)
            .setUri(episode.hlsUrl?.takeIf { it.isNotBlank() } ?: episode.audioUrl)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(episode.title)
                    .setArtist(episode.channelId)
                    .setArtworkUri(artwork)
                    .build(),
            )
            .build()
    }
}
