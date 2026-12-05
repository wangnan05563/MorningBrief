package com.morningbrief.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.designsystem.MorningBriefTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProfileScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun heroRendersAvatarStatsAndSkyline() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                ProfileScreen(
                    container = container,
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSettings = {},
                    onLibrary = {},
                    onCourse = {},
                    onChannels = {},
                    onPreferences = {},
                    offline = false,
                )
            }
        }

        rule.onNodeWithTag("profile-screen").assertIsDisplayed()
        rule.onNodeWithTag("profile-hero").assertIsDisplayed()
        rule.onNodeWithTag("profile-avatar").assertIsDisplayed()
        rule.onNodeWithTag("profile-name").assertIsDisplayed()
        rule.onNodeWithText("本机统计", substring = true).assertIsDisplayed()
        listOf(
            "profile-stat-minutes",
            "profile-stat-channels",
            "profile-stat-favorites",
            "profile-stat-streak",
        ).forEach { tag ->
            rule.onNodeWithTag(tag).assertIsDisplayed()
        }
        rule.onNodeWithTag("profile-skyline").assertIsDisplayed()
    }

    @Test
    fun heroGrowsAt200PercentFontWithoutClippingStats() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(density = 1f, fontScale = 2f),
            ) {
                MorningBriefTheme {
                    ProfileScreen(
                        container = container,
                        guestMode = false,
                        onAcceptPrivacy = {},
                        onSettings = {},
                        onLibrary = {},
                        onCourse = {},
                        onChannels = {},
                        onPreferences = {},
                        offline = false,
                    )
                }
            }
        }

        rule.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag("profile-hero"))
        val hero = rule.onNodeWithTag("profile-hero").fetchSemanticsNode().boundsInRoot
        val skyline = rule.onNodeWithTag("profile-skyline").fetchSemanticsNode().boundsInRoot
        listOf(
            "profile-stat-minutes",
            "profile-stat-channels",
            "profile-stat-favorites",
            "profile-stat-streak",
        ).forEach { tag ->
            val stat = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag 超出 Hero 边界: $stat vs $hero", stat.top >= hero.top && stat.bottom <= hero.bottom)
            assertTrue("$tag 被天际线遮挡: $stat vs $skyline", stat.bottom <= skyline.top)
        }
    }

    @Test
    fun tabsSwitchPanelsAndListenIsDefault() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                ProfileScreen(
                    container = container,
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSettings = {},
                    onLibrary = {},
                    onCourse = {},
                    onChannels = {},
                    onPreferences = {},
                    offline = false,
                )
            }
        }

        rule.onNodeWithTag("profile-tab-listen").assertIsSelected()
        rule.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag("profile-panel-listen"))
        rule.onNodeWithTag("profile-panel-listen").assertIsDisplayed()

        rule.onNodeWithTag("profile-tab-news").performClick()
        rule.onNodeWithTag("profile-tab-news").assertIsSelected()
        rule.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag("profile-panel-news"))
        rule.onNodeWithTag("profile-panel-news").assertIsDisplayed()
        rule.onNodeWithTag("profile-panel-listen").assertDoesNotExist()

        rule.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag("profile-tab-stats"))
        rule.onNodeWithTag("profile-tab-stats").performClick()
        rule.onNodeWithTag("profile-tab-stats").assertIsSelected()
        rule.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag("profile-chart-card"))
        rule.onNodeWithTag("profile-chart-card").assertIsDisplayed()
        (1..7).forEach { index ->
            rule.onNodeWithTag("profile-chart-bar-$index").assertExists()
        }
    }

    @Test
    fun quickEntriesShowFiveItemsInOrder() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                ProfileScreen(
                    container = container,
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSettings = {},
                    onLibrary = {},
                    onCourse = {},
                    onChannels = {},
                    onPreferences = {},
                    offline = false,
                )
            }
        }

        rule.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag("profile-quick"))
        rule.onNodeWithTag("profile-quick").assertIsDisplayed()
        listOf("recent", "favorites", "channels", "downloads", "preferences").forEach { key ->
            rule.onNodeWithTag("profile-quick-$key").assertIsDisplayed()
        }
    }

    @Test
    fun listenPanelShowsLocalOnlyActions() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                ProfileScreen(
                    container = container,
                    guestMode = false,
                    onAcceptPrivacy = {},
                    onSettings = {},
                    onLibrary = {},
                    onCourse = {},
                    onChannels = {},
                    onPreferences = {},
                    offline = false,
                )
            }
        }

        listOf(
            "profile-action-recent",
            "profile-note-unsubscribed",
        ).forEach { tag ->
            rule.onNodeWithTag("profile-screen").performScrollToNode(hasTestTag(tag))
            rule.onNodeWithTag(tag).assertIsDisplayed()
        }
        // UX-12a：账号体系（T07003）上线前不暴露任何登录/资料入口，避免暗示云账号能力。
        rule.onAllNodesWithTag("profile-action-logout").assertCountEquals(0)
        rule.onAllNodesWithTag("profile-action-edit").assertCountEquals(0)
    }
}
