package com.morningbrief.core.player

import com.morningbrief.core.model.Episode

data class PlaybackState(
    val episode: Episode? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val queueSize: Int = 0,
    val queueIndex: Int = -1,
    val error: String? = null,
)

interface PlayerController {
    val state: kotlinx.coroutines.flow.StateFlow<PlaybackState>

    fun play(episode: Episode)

    fun playQueue(episodes: List<Episode>, startIndex: Int = 0)

    fun toggle()

    fun pause()

    fun next()

    fun previous()

    fun seekTo(positionMs: Long)

    fun setSpeed(speed: Float)

    fun release()
}
