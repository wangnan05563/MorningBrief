package com.morningbrief.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.morningbrief.core.designsystem.MorningBriefTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class OnboardingCarouselTest {
    @get:Rule
    val composeRule = createComposeRule()

    private var finished = 0

    private fun showOnboarding(autoAdvance: Boolean = false) {
        finished = 0
        composeRule.setContent {
            MorningBriefTheme(dynamicColor = false) {
                OnboardingScreen(
                    privacyAccepted = true,
                    onPrivacyAccepted = {},
                    onGuestContinue = {},
                    onFinish = { finished++ },
                    autoAdvanceCarousel = autoAdvance,
                )
            }
        }
    }

    @Test
    fun firstPageShowsFeatureAndIndicator() {
        showOnboarding()

        composeRule.onNodeWithText("把世界，听成十分钟").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("下一页").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("第 1 页，共 3 页").assertIsDisplayed()
    }

    @Test
    fun manualSwipeAdvancesToSecondPage() {
        showOnboarding()

        composeRule.onNodeWithTag("onboarding_carousel").performTouchInput { swipeLeft() }
        composeRule.waitUntil(3_000) {
            composeRule.onAllNodesWithText("离线也从容").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("离线也从容").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("第 2 页，共 3 页").assertIsDisplayed()
    }

    @Test
    fun lastPageStartsMain() {
        showOnboarding()
        goToLastPage()

        composeRule.onNodeWithContentDescription("开始使用").assertIsDisplayed().performClick()
        assertEquals(1, finished)
    }

    @Test
    fun lastPageSecondaryActionAlsoFinishesToHome() {
        showOnboarding()
        goToLastPage()

        composeRule.onNodeWithContentDescription("继续设置常听频道").performClick()
        // T07172：首启不再拦截绑定/偏爱/通知，两条入口都直接完成引导。
        assertEquals(1, finished)
    }

    private fun goToLastPage() {
        composeRule.onNodeWithTag("onboarding_carousel").performTouchInput { swipeLeft() }
        composeRule.waitUntil(3_000) {
            composeRule.onAllNodesWithText("离线也从容").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("onboarding_carousel").performTouchInput { swipeLeft() }
        composeRule.waitUntil(3_000) {
            composeRule.onAllNodesWithText("收藏与进度都在").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun skipFinishesOnboarding() {
        showOnboarding()

        composeRule.onNodeWithContentDescription("跳过").performClick()
        assertEquals(1, finished)
    }

    @Test
    fun autoAdvanceMovesToSecondPage() {
        showOnboarding(autoAdvance = true)

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("离线也从容").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("离线也从容").assertIsDisplayed()
    }
}
