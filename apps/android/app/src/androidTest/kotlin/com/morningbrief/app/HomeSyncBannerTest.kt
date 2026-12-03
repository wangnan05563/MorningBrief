package com.morningbrief.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.morningbrief.core.data.ContentSyncResult
import com.morningbrief.core.designsystem.MorningBriefTheme
import com.morningbrief.feature.home.HomeScreen
import com.morningbrief.feature.home.HomeUiState
import org.junit.Rule
import org.junit.Test

class HomeSyncBannerTest {
    @get:Rule
    val rule = createComposeRule()

    private fun render(result: ContentSyncResult) {
        rule.setContent {
            MorningBriefTheme {
                HomeScreen(
                    state = HomeUiState(loading = false, syncResult = result),
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSelectFilter = {},
                    onSearch = {},
                    onOpenEpisode = {},
                    onPlayEpisode = {},
                    onProfile = {},
                )
            }
        }
    }

    @Test
    fun offlineResultShowsConnectionFailureInsteadOfSilentEmptyState() {
        render(ContentSyncResult.OFFLINE)

        rule.onNodeWithText("无法连接服务器").assertIsDisplayed()
        rule.onNodeWithText("当前展示本地缓存；播放与收藏仍可用，下拉刷新可重试。").assertIsDisplayed()
    }

    @Test
    fun okResultKeepsStatusBannerHidden() {
        render(ContentSyncResult.OK)

        rule.onNodeWithText("无法连接服务器").assertDoesNotExist()
    }
}
