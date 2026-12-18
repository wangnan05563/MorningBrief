package com.morningbrief.core.data

import com.morningbrief.core.network.ApiEnvelope
import com.morningbrief.core.network.ChannelListDto
import com.morningbrief.core.network.ContentApi
import com.morningbrief.core.network.EpisodeDto
import com.morningbrief.core.network.HistoryDto
import com.morningbrief.core.network.ScriptDto
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteContentSourceTest {
    @Test
    fun episodeReturnsNullWhenApiProviderFails() = runTest {
        val source = RetrofitRemoteContentSource(
            apiProvider = { throw IOException("address discovery failed") },
        )

        assertNull(source.episode("42"))
    }

    @Test
    fun episodeReturnsNullWhenBaseUrlProviderFails() = runTest {
        val source = RetrofitRemoteContentSource(
            apiProvider = { UnusedContentApi },
            baseUrlProvider = { throw IOException("base url unavailable") },
        )

        assertNull(source.episode("42"))
    }

    @Test
    fun episodeMapsCommentCountFromDto() = runTest {
        val source = RetrofitRemoteContentSource(
            apiProvider = {
                object : ContentApi {
                    override suspend fun channels(): ApiEnvelope<ChannelListDto> = error("unused")
                    override suspend fun today(): ApiEnvelope<List<EpisodeDto>> = error("unused")
                    override suspend fun history(page: Int, size: Int): ApiEnvelope<HistoryDto> = error("unused")
                    override suspend fun episode(id: Int): ApiEnvelope<EpisodeDto> =
                        ApiEnvelope(code = 0, data = EpisodeDto(id = id, title = "测试节目", commentCount = 2))
                    override suspend fun script(id: Int): ApiEnvelope<ScriptDto> = error("unused")
                }
            },
        )

        val episode = source.episode("42")

        assertEquals(2, episode?.commentCount)
    }

    private object UnusedContentApi : ContentApi {
        override suspend fun channels(): ApiEnvelope<ChannelListDto> = error("unused")
        override suspend fun today(): ApiEnvelope<List<EpisodeDto>> = error("unused")
        override suspend fun history(page: Int, size: Int): ApiEnvelope<HistoryDto> = error("unused")
        override suspend fun episode(id: Int): ApiEnvelope<EpisodeDto> = error("unused")
        override suspend fun script(id: Int): ApiEnvelope<ScriptDto> = error("unused")
    }
}
