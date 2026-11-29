package com.morningbrief.feature.detail

import com.morningbrief.core.model.ScriptCue

/**
 * T06564：按播放位置找到当前逐句。时间轴缺口或末尾超出时保持最近一句，
 * 第一句开始前没有高亮（片头音乐不能被算成正在读第一句）。
 */
fun activeScriptCueIndex(cues: List<ScriptCue>, positionMs: Long): Int? {
    if (cues.isEmpty()) return null
    val ordered = cues.sortedBy { it.startMs }
    if (positionMs < ordered.first().startMs) return null
    return ordered.indexOfLast { it.startMs <= positionMs }.takeIf { it >= 0 }
}
