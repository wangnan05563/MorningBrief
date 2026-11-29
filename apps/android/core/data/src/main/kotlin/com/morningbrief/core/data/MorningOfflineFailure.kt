package com.morningbrief.core.data

/** 这些错误重跑 Worker 也不会成功，继续 retry 只会无意义消耗电量。 */
private val permanentMorningOfflineErrors = setOf(
    "ERR_QUOTA",
    "ERR_SPACE",
    "ERR_HTTP_404",
)

/**
 * 失败项是否全部为永久错误。
 *
 * 空列表返回 false，调用方应只在确有失败时判断；空错误/null 表示原因未知，
 * 按可重试处理，避免把网络抖动误判成永久失败。
 */
fun hasOnlyPermanentMorningOfflineFailures(errors: List<String?>): Boolean =
    errors.isNotEmpty() && errors.all { error ->
        error?.substringBefore('|')?.trim() in permanentMorningOfflineErrors
    }
