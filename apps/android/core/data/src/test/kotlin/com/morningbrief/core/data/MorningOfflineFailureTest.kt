package com.morningbrief.core.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningOfflineFailureTest {
    @Test
    fun permanentErrorsOnlyDoNotNeedRetry() {
        assertTrue(
            hasOnlyPermanentMorningOfflineFailures(
                listOf(
                    "ERR_QUOTA|已超过下载配额",
                    "ERR_SPACE|存储空间不足",
                    "ERR_HTTP_404|资源不存在",
                ),
            ),
        )
    }

    @Test
    fun anyTransientErrorStillRetries() {
        assertFalse(
            hasOnlyPermanentMorningOfflineFailures(
                listOf("ERR_QUOTA|已超过下载配额", "ERR_NETWORK_OFFLINE|网络不可用"),
            ),
        )
    }

    @Test
    fun unknownOrMissingErrorsAreRetryable() {
        assertFalse(hasOnlyPermanentMorningOfflineFailures(listOf("ERR_QUOTA|配额不足", null)))
        assertFalse(hasOnlyPermanentMorningOfflineFailures(listOf("")))
    }

    @Test
    fun emptyFailureListIsNotPermanent() {
        assertFalse(hasOnlyPermanentMorningOfflineFailures(emptyList()))
    }
}
