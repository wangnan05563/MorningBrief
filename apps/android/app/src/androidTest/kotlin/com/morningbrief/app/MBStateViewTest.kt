package com.morningbrief.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.morningbrief.core.designsystem.MBContentState
import com.morningbrief.core.designsystem.MBStateView
import com.morningbrief.core.designsystem.MorningBriefTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** T07171：统一状态组件的 UI 自动化，逐态断言标签、文案与操作。 */
class MBStateViewTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun everyStateRendersItsOwnTagAndTitle() {
        composeRule.setContent {
            MorningBriefTheme(dynamicColor = false) {
                androidx.compose.foundation.layout.Column {
                    MBContentState.entries.forEach { state ->
                        MBStateView(state = state, title = state.defaultTitle)
                    }
                }
            }
        }
        MBContentState.entries.forEach { state ->
            composeRule.onNodeWithTag("state-view-${state.name.lowercase()}").assertExists()
            composeRule.onNodeWithText(state.defaultTitle).assertExists()
        }
    }

    @Test
    fun actionAndSecondaryCallbacksAreWired() {
        var primary = 0
        var secondary = 0
        composeRule.setContent {
            MorningBriefTheme(dynamicColor = false) {
                MBStateView(
                    state = MBContentState.Error,
                    title = "加载失败",
                    body = "网络不稳定",
                    actionLabel = "重试",
                    onAction = { primary++ },
                    secondaryLabel = "稍后再说",
                    onSecondary = { secondary++ },
                )
            }
        }

        composeRule.onNodeWithTag("state-action").performClick()
        composeRule.onNodeWithTag("state-secondary").performClick()
        assertEquals(1, primary)
        assertEquals(1, secondary)
    }
}
