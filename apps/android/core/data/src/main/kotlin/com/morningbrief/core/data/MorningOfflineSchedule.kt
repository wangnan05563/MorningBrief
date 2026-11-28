package com.morningbrief.core.data

import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/** 晨间离线包每天 06:30 触发的下一次延迟；跨天场景返回次日 06:30。 */
fun delayUntilNextMorningOffline(now: ZonedDateTime): Duration {
    val targetTime = LocalTime.of(6, 30)
    var next = now.with(targetTime)
    if (!next.isAfter(now)) next = next.plusDays(1)
    return Duration.between(now, next)
}

/** 当前时间是否已到今日 06:30 之后，用于报告“下一次运行”口径。 */
fun nextMorningOfflineAt(now: ZonedDateTime): ZonedDateTime {
    val targetTime = LocalTime.of(6, 30)
    val today = now.with(targetTime)
    return if (today.isAfter(now)) today else today.plusDays(1)
}
