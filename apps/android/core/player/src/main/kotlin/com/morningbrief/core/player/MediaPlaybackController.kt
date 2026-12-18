package com.morningbrief.core.player

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.PlayProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 单例播放内核：Media3 ExoPlayer + 队列。T06367 在其上加全屏 UI / 队列持久化，
 * T06368 再把它接到 MediaSessionService 与媒体通知。
 */
class MediaPlaybackController(
    context: Context,
    private val scope: CoroutineScope,
    private val repository: ContentRepository? = null,
    private val settingsRepository: com.morningbrief.core.data.SettingsRepository? = null,
) : PlayerController {
    private val volumeBoostProcessor = VolumeBoostAudioProcessor()
    private val player = ExoPlayer.Builder(
        context,
        VolumeBoostRenderersFactory(context, volumeBoostProcessor),
    ).build()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val activePrefs = context.getSharedPreferences("playback_state", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()
    private var settingsSnapshot = com.morningbrief.core.datastore.AppSettings()
    private var failure: PlaybackFailure? = null
    private var failurePosition: Long = 0L

    /** MediaSessionService 需要共享同一个 ExoPlayer，保证通知/锁屏与页面状态同源。 */
    val mediaPlayer: Player get() = player

    private var queue: List<Episode> = emptyList()
    private var index: Int = -1
    private var ticker: Job? = null
    private var localUris: Map<String, String> = emptyMap()
    private var playRequestedAt = 0L
    private var playbackSessionId = 0L

    private fun markPlayRequested() {
        playRequestedAt = SystemClock.elapsedRealtime()
        playbackSessionId += 1
    }

    init {
        settingsRepository?.let { repository ->
            scope.launch {
                repository.settings.collect { snapshot ->
                    settingsSnapshot = snapshot
                    applyEnhancements(snapshot)
                }
            }
        }
        // 语音内容 + 媒体用途：自动处理音频焦点，锁屏/车机按键共享同一播放实例。
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build(),
            true,
        )
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // 只把「正在播」和「用户已暂停/停止」落盘；音频焦点瞬时丢失时
                // playWhenReady 仍为 true，不能误判成用户停止，否则重建后不会续播。
                if (isPlaying) {
                    activePrefs.edit().putBoolean(KEY_ACTIVE, true).apply()
                } else if (!player.playWhenReady) {
                    activePrefs.edit().putBoolean(KEY_ACTIVE, false).apply()
                }
                publish()
                persist()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                publish()
                if (playbackState == Player.STATE_ENDED) {
                    if (index >= queue.lastIndex) activePrefs.edit().putBoolean(KEY_ACTIVE, false).apply()
                    persist()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // ExoPlayer 自动连播时不会回调 next()，必须在这里同步队列索引。
                val mediaId = mediaItem?.mediaId
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    // T06373：队列中有下一集时进入下一集不会触发 STATE_ENDED，
                    // 必须在索引切换前把上一集按完播落库/上报，否则课程完成度会少算一章。
                    val previous = queue.getOrNull(index)
                    if (previous != null && previous.id != mediaId) {
                        persistCompleted(previous)
                    }
                    // 只有自动连播算新起播；playQueue/playAt 的 setMediaItems 也会触发过渡，
                    // 但它们已经显式 markPlayRequested，不能在这里重复计数。
                    markPlayRequested()
                }
                val matched = queue.indexOfFirst { it.id == mediaId }
                if (matched >= 0) index = matched
                publish()
                persist()
            }

            override fun onPlayerError(error: PlaybackException) {
                val episode = queue.getOrNull(index)
                failurePosition = player.currentPosition.coerceAtLeast(0L)
                val localUri = episode?.let { localUris[it.id] }
                if (episode != null && localUri != null) {
                    // 有本地文件时先自动切本地，避免弱网下直接报错（AC-03）。
                    failure = null
                    player.replaceMediaItem(index, toMediaItem(episode))
                    player.seekTo(index, failurePosition)
                    player.prepare()
                    player.playWhenReady = true
                    publish()
                    return
                }
                failure = PlaybackErrorClassifier.classify(error.errorCodeName, networkAvailable())
                publish()
                stopTicker()
            }
        })
    }

    override fun play(episode: Episode) {
        resetFailure()
        markPlayRequested()
        val current = queue.getOrNull(index)
        if (current?.id == episode.id && player.mediaItemCount > 0) {
            if (player.playbackState == Player.STATE_ENDED || player.currentPosition >= player.duration.coerceAtLeast(1L)) {
                player.seekTo(0L)
            }
            player.play()
            startTicker()
            persist()
            refreshLocalUris()
            return
        }
        val repo = repository
        if (repo != null && queue.none { it.id == episode.id }) {
            // 从频道卡片起播/切换到另一频道时，按同频道节目重建队列，避免「队列 1/1」。
            scope.launch {
                val episodes = withContext(Dispatchers.IO) {
                    repo.episodes().first()
                        .filter { it.channelId == episode.channelId }
                        .sortedWith(compareByDescending<Episode> { it.date }.thenBy { it.title })
                }
                localUris = withContext(Dispatchers.IO) { loadLocalUris() }
                val targetIndex = episodes.indexOfFirst { it.id == episode.id }.coerceAtLeast(0)
                playQueue(episodes.ifEmpty { listOf(episode) }, targetIndex)
            }
            return
        }
        playQueue(listOf(episode), 0)
    }

    override fun playQueue(episodes: List<Episode>, startIndex: Int) {
        if (episodes.isEmpty()) return
        resetFailure()
        markPlayRequested()
        queue = episodes
        index = startIndex.coerceIn(0, episodes.lastIndex)
        player.setMediaItems(episodes.map(::toMediaItem), index, 0L)
        player.prepare()
        player.playWhenReady = true
        startTicker()
        publish()
        persist()
        refreshLocalUris()
    }

    override fun enqueue(episode: Episode) {
        resetFailure()
        if (queue.any { it.id == episode.id }) return
        val wasEmpty = queue.isEmpty()
        queue = queue + episode
        player.addMediaItem(toMediaItem(episode))
        if (wasEmpty) {
            index = 0
            player.prepare()
            player.playWhenReady = false
        }
        publish()
        persist()
        refreshLocalUris()
    }

    override fun playAt(index: Int) {
        if (queue.isEmpty()) return
        resetFailure()
        markPlayRequested()
        val target = index.coerceIn(0, queue.lastIndex)
        this.index = target
        player.seekToDefaultPosition(target)
        player.play()
        startTicker()
        publish()
        persist()
        refreshLocalUris()
    }

    override fun toggle() {
        if (player.isPlaying) {
            pause()
            return
        }
        markPlayRequested()
        if (player.playbackState == Player.STATE_ENDED || player.currentPosition >= player.duration.coerceAtLeast(1L)) {
            player.seekTo(0L)
        }
        player.play()
        startTicker()
        publish()
        persist()
    }

    override fun pause() {
        if (player.isPlaying && settingsSnapshot.pauseRewindMs > 0L) {
            player.seekTo((player.currentPosition - settingsSnapshot.pauseRewindMs).coerceAtLeast(0L))
        }
        player.pause()
        publish()
        persist()
    }

    // T06377：音量增强改为解码后 PCM 线性增益（AudioProcessor），Player.volume 保持规范 0..1。
    @androidx.annotation.OptIn(UnstableApi::class)
    private fun applyEnhancements(settings: com.morningbrief.core.datastore.AppSettings) {
        volumeBoostProcessor.updateGain(
            if (settings.volumeBoost) VolumeBoostAudioProcessor.BOOST_GAIN else 1f,
        )
        player.volume = 1f
        player.setSkipSilenceEnabled(settings.skipSilence)
    }

    override fun next() {
        if (queue.isEmpty()) return
        resetFailure()
        markPlayRequested()
        index = (index + 1) % queue.size
        player.seekToDefaultPosition(index)
        player.play()
        startTicker()
        publish()
        persist()
        refreshLocalUris()
    }

    override fun previous() {
        if (queue.isEmpty()) return
        resetFailure()
        markPlayRequested()
        index = if (index > 0) index - 1 else queue.lastIndex
        player.seekToDefaultPosition(index)
        player.play()
        startTicker()
        publish()
        persist()
        refreshLocalUris()
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs.coerceAtLeast(0L))
        publish()
        persist()
    }

    override fun setSpeed(speed: Float) {
        val normalized = speed.coerceIn(0.5f, 3.0f)
        player.setPlaybackSpeed(normalized)
        _state.update { it.copy(speed = normalized) }
    }

    override fun retry() {
        val episode = queue.getOrNull(index) ?: return
        resetFailure()
        markPlayRequested()
        player.replaceMediaItem(index, toMediaItem(episode))
        player.seekTo(index, failurePosition.coerceAtLeast(0L))
        player.prepare()
        player.playWhenReady = true
        startTicker()
        publish()
        persist()
        refreshLocalUris()
    }

    override fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (queue.size < 2) return
        if (fromIndex !in queue.indices || toIndex !in queue.indices) return
        val currentId = queue.getOrNull(index)?.id
        val position = player.currentPosition
        val wasPlaying = player.playWhenReady
        val mutable = queue.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        queue = mutable
        index = currentId?.let { id -> queue.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        player.setMediaItems(queue.map(::toMediaItem), index, position)
        player.prepare()
        player.playWhenReady = wasPlaying
        publish()
        persist()
    }

    override fun removeQueueItem(episodeId: String) {
        val removedIndex = queue.indexOfFirst { it.id == episodeId }
        if (removedIndex < 0) return
        val removedCurrent = removedIndex == index
        val position = player.currentPosition
        val wasPlaying = player.playWhenReady
        queue = queue.filterNot { it.id == episodeId }
        if (queue.isEmpty()) {
            index = -1
            player.stop()
            player.clearMediaItems()
            stopTicker()
            publish()
            persist()
            return
        }
        index = when {
            removedCurrent -> removedIndex.coerceAtMost(queue.lastIndex)
            removedIndex < index -> index - 1
            else -> index
        }.coerceIn(0, queue.lastIndex)
        player.setMediaItems(queue.map(::toMediaItem), index, if (removedCurrent) 0L else position)
        player.prepare()
        if (removedCurrent) {
            // 删除正在播放的条目后按产品约定自动播放下一条；即使删除前是暂停也主动起播。
            player.play()
        } else {
            // 删除其他条目只重建播放列表，保留原来的播放/暂停状态。
            player.playWhenReady = wasPlaying
        }
        startTicker()
        publish()
        persist()
    }

    override fun clearQueue() {
        stopTicker()
        queue = emptyList()
        index = -1
        failure = null
        failurePosition = 0L
        player.stop()
        player.clearMediaItems()
        activePrefs.edit().remove(KEY_ACTIVE).apply()
        publish()
        clearPersistedQueue()
    }

    /** 清空队列后同步移除旧计划与 Room 队列，避免下次启动按旧 plan 恢复。 */
    private fun clearPersistedQueue() {
        val repo = repository
        val settings = settingsRepository
        if (repo == null && settings == null) return
        scope.launch(Dispatchers.IO) {
            clearPersistedPlaybackState(
                clearQueue = { repo?.clearQueue() ?: Unit },
                clearPlan = { settings?.setListeningPlan("") ?: Unit },
            )
        }
    }

    override fun restoreQueue(episodes: List<Episode>, positionMs: Long) {
        if (episodes.isEmpty() || queue.isNotEmpty()) return
        scope.launch {
            localUris = withContext(Dispatchers.IO) { loadLocalUris() }
            if (queue.isNotEmpty()) return@launch
            queue = episodes
            index = 0
            player.setMediaItems(episodes.map(::toMediaItem), 0, positionMs.coerceAtLeast(0L))
            player.prepare()
            // 进程被系统回收时若上一次是「正在播」，恢复队列后继续播；用户主动暂停则保持暂停。
            val resume = activePrefs.getBoolean(KEY_ACTIVE, false)
            player.playWhenReady = resume
            if (resume) {
                markPlayRequested()
                startTicker()
            }
            publish()
        }
    }

    override fun restorePlan(plan: ListeningPlan, episodes: List<Episode>) {
        if (episodes.isEmpty() || queue.isNotEmpty()) return
        val normalized = plan.normalized()
        val ordered = normalized.episodeIds.mapNotNull { id -> episodes.firstOrNull { it.id == id } }
            .ifEmpty { episodes }
        val currentId = normalized.episodeIds.getOrNull(normalized.currentIndex)
        val startIndex = ordered.indexOfFirst { it.id == currentId }
            .takeIf { it >= 0 } ?: 0
        scope.launch {
            localUris = withContext(Dispatchers.IO) { loadLocalUris() }
            if (queue.isNotEmpty()) return@launch
            // 计划可能落后于最后一次进度落库（例如进程被杀前只更新了 Room）；
            // updatedAt 更新的一方优先，避免恢复旧位置。
            val savedProgress = currentId?.let { id ->
                runCatching { repository?.progressOf(id) }.getOrNull()
            }
            val restoredPosition = normalized.resolvedPositionMs(savedProgress)
            queue = ordered
            index = startIndex
            player.setMediaItems(ordered.map(::toMediaItem), startIndex, restoredPosition)
            player.setPlaybackSpeed(normalized.speed)
            _state.update { it.copy(speed = normalized.speed) }
            player.prepare()
            val resume = activePrefs.getBoolean(KEY_ACTIVE, false)
            player.playWhenReady = resume
            if (resume) {
                markPlayRequested()
                startTicker()
            }
            publish()
        }
    }

    override fun release() {
        stopTicker()
        player.release()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch(Dispatchers.Main.immediate) {
            var lastPersistAt = 0L
            while (isActive) {
                publish()
                // 进程可能被系统直接 kill，不能只依赖播放/暂停事件；播放中每 5 秒落一次进度。
                if (player.isPlaying) {
                    val now = System.currentTimeMillis()
                    if (now - lastPersistAt >= 5_000L) {
                        lastPersistAt = now
                        persist()
                    }
                }
                delay(if (player.isPlaying) 250L else 1_500L)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun resetFailure() {
        failure = null
        failurePosition = 0L
    }

    private fun networkAvailable(): Boolean {
        val caps = connectivity?.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * 下载状态可能在播放器启动后才变化；异步刷新本地映射，
     * 若当前节目已有本地文件则无缝切到本地源（保持进度）。
     */
    private fun refreshLocalUris() {
        scope.launch {
            val refreshed = withContext(Dispatchers.IO) { loadLocalUris() }
            localUris = refreshed
            val current = queue.getOrNull(index) ?: return@launch
            val localUri = refreshed[current.id] ?: return@launch
            val currentItemUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
            if (currentItemUri == localUri) return@launch
            val position = player.currentPosition.coerceAtLeast(0L)
            val wasPlaying = player.playWhenReady
            player.replaceMediaItem(index, toMediaItem(current))
            player.seekTo(index, position)
            player.prepare()
            player.playWhenReady = wasPlaying
            publish()
        }
    }

    private fun publish() {
        val episode = queue.getOrNull(index)
        val duration = player.duration.takeIf { it > 0 } ?: episode?.durationMs ?: 0L
        // 缓冲或切歌的瞬间 isPlaying 会短暂为 false；此时 playWhenReady 仍为 true，
        // 界面不应闪成「已暂停」。只有用户暂停、被音频焦点抑制或播放结束才算暂停。
        val playing = player.playWhenReady &&
            player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
            player.playbackState != Player.STATE_IDLE &&
            player.playbackState != Player.STATE_ENDED
        _state.update {
            PlaybackState(
                episode = episode,
                isPlaying = playing,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                speed = player.playbackParameters.speed,
                queueSize = queue.size,
                queueIndex = index,
                queue = queue,
                error = failure?.message,
                errorKind = failure?.kind,
                usingOffline = episode?.let { localUris.containsKey(it.id) } == true,
                playRequestedAtMs = playRequestedAt,
                playbackSessionId = playbackSessionId,
            )
        }
        if (!player.isPlaying && player.playbackState == Player.STATE_IDLE) stopTicker()
    }

    private fun persist() {
        if (queue.isEmpty()) {
            // 删除最后一项/清空队列时，必须把旧的 ListeningPlan 和 Room 队列一起清掉；
            // 否则下次冷启动会按旧计划把队列恢复回来。即使 repository 尚未注入，
            // 只要 settingsRepository 可用，也要清理计划。
            clearPersistedQueue()
            return
        }
        val repo = repository ?: return
        val current = queue.getOrNull(index) ?: return
        val position = player.currentPosition.coerceAtLeast(0L)
        val duration = player.duration.takeIf { it > 0 } ?: current.durationMs
        val progress = PlayProgress(
            episodeId = current.id,
            positionMs = position,
            durationMs = duration,
            completed = duration > 0 && position >= duration - 2_000L,
            updatedAt = System.currentTimeMillis(),
        )
        val ids = queue.map { it.id }
        val settings = settingsRepository
        val plan = ListeningPlan(
            episodeIds = ids,
            currentIndex = index,
            positionMs = position,
            speed = player.playbackParameters.speed,
            updatedAt = progress.updatedAt,
        )
        scope.launch(Dispatchers.IO) {
            runCatching { repo.saveProgress(progress, ids) }
            if (settings != null) runCatching { settings.setListeningPlan(plan.encode()) }
        }
    }

    /** T06373：队列内自动切到下一集时不会回调 STATE_ENDED，切走前按完播落库并上报。 */
    private fun persistCompleted(episode: Episode) {
        val repo = repository ?: return
        val duration = episode.durationMs.coerceAtLeast(0L)
        val progress = PlayProgress(
            episodeId = episode.id,
            positionMs = duration,
            durationMs = duration,
            completed = true,
            updatedAt = System.currentTimeMillis(),
        )
        val ids = queue.map { it.id }
        scope.launch(Dispatchers.IO) {
            runCatching { repo.saveProgress(progress, ids) }
        }
    }

    private suspend fun loadLocalUris(): Map<String, String> {
        val repo = repository ?: return emptyMap()
        return repo.downloads().first()
            .filter { it.state == "COMPLETED" && !it.localUri.isNullOrBlank() }
            .associate { it.episodeId to it.localUri!! }
    }

    private fun toMediaItem(episode: Episode): MediaItem {
        val artwork = episode.coverUrl?.takeIf { it.startsWith("http") }?.let { android.net.Uri.parse(it) }
        // 已下载内容优先本地文件：断网/弱网时 AC-03 自动播本地版本。
        val playbackUri = localUris[episode.id]
            ?: episode.hlsUrl?.takeIf { it.isNotBlank() }
            ?: episode.audioUrl
        return MediaItem.Builder()
            .setMediaId(episode.id)
            .setUri(playbackUri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(episode.title)
                    .setArtist(episode.channelId)
                    .setArtworkUri(artwork)
                    .build(),
            )
            .build()
    }

    private companion object {
        const val KEY_ACTIVE = "active"
    }
}

/**
 * 队列清空的两个持久化副作用彼此独立：任意一个失败都不能阻止另一个执行，
 * 否则会出现“计划清了但 Room 队列还在”或反之的半清理状态。
 */
internal suspend fun clearPersistedPlaybackState(
    clearQueue: suspend () -> Unit,
    clearPlan: suspend () -> Unit,
) {
    runCatching { clearQueue() }
    runCatching { clearPlan() }
}
