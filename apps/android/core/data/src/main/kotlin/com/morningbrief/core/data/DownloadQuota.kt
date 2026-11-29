package com.morningbrief.core.data

/**
 * 计算当前下载还能使用的配额。
 *
 * `reservedBytes` 包含其他 QUEUED/DOWNLOADING/PAUSED 任务的预留大小，
 * `currentBytes` 是当前任务已落盘的临时文件；两者都要扣掉，避免并发任务重复占用同一份额度。
 */
fun downloadQuotaLeftBytes(
    limitBytes: Long,
    completedBytes: Long,
    reservedBytes: Long,
    currentBytes: Long,
): Long = (limitBytes - completedBytes - reservedBytes - currentBytes).coerceAtLeast(0L)
