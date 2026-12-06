package com.morningbrief.core.player

import com.morningbrief.core.model.Episode
import kotlinx.coroutines.flow.StateFlow

data class PlaybackState(
    val episode: Episode? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val queueSize: Int = 0,
    val queueIndex: Int = -1,
    val queue: List<Episode> = emptyList(),
    val error: String? = null,
    val errorKind: PlaybackErrorKind? = null,
    val usingOffline: Boolean = false,
    /** T07165：最近一次起播请求的 elapsedRealtime，用于计算起播耗时。 */
    val playRequestedAtMs: Long = 0L,
    /** 每次明确起播/自动连播递增；埋点据此区分同一集的不同播放会话。 */
    val playbackSessionId: Long = 0L,
)

interface PlayerController {
    val state: StateFlow<PlaybackState>

    fun play(episode: Episode)

    fun playQueue(episodes: List<Episode>, startIndex: Int = 0)

    /** 只追加到队列，不打断当前播放；队列为空时建立可播放队列但保持暂停。 */
    fun enqueue(episode: Episode)

    fun playAt(index: Int)

    fun toggle()

    fun pause()

    fun next()

    fun previous()

    fun seekTo(positionMs: Long)

    fun setSpeed(speed: Float)

    /** 失败后按当前可用来源重试：有本地文件走本地，否则重连网络。 */
    fun retry()

    /** 队列管理：拖拽排序、删除当前项、跳播与重启恢复都由这里统一维护。 */
    fun moveQueueItem(fromIndex: Int, toIndex: Int)

    fun removeQueueItem(episodeId: String)

    /**
     * 清空队列并停止播放，不向持久化层写回队列/进度。
     * 删除本地数据前必须先调用，否则播放器 ticker 会在清库后重新写回数据。
     */
    fun clearQueue()

    /** 冷启动恢复队列但不自动播放：用户主动停止过的播放器不能在后台复活。 */
    fun restoreQueue(episodes: List<Episode>, positionMs: Long = 0L)

    /**
     * T07177：按完整收听计划恢复（队列顺序 + 当前项 + 进度 + 倍速）。
     * 默认实现退化为 [restoreQueue]；具备索引能力的播放内核可覆写。
     */
    fun restorePlan(plan: ListeningPlan, episodes: List<Episode>) {
        if (episodes.isEmpty()) return
        restoreQueue(episodes, plan.positionMs)
        if (plan.speed != 1f) setSpeed(plan.speed)
    }

    fun release()
}
