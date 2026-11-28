package com.morningbrief.feature.detail

import com.morningbrief.core.model.ScriptCue

/**
 * T06564：按播放位置找到当前逐句。时间轴缺口或末尾超出时保持最近一句，
 * 空时间轴返回 null，调用方据此隐藏跟随开关。
 */
fun activeScriptCueIndex(cues: List<ScriptCue>, positionMs: Long): Int? {
    if (cues.isEmpty()) return null
    if (positionMs <= cues.first().startMs) return 0
    val index = cues.indexOfLast { it.startMs <= positionMs }
    return index.coerceAtLeast(0)
}
