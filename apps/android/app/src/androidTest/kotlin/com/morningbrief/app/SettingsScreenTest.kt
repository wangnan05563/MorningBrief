package com.morningbrief.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.designsystem.MorningBriefTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun allSettingsGroupsRender() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                SettingsScreen(
                    container = container,
                    guestMode = false,
                    offline = false,
                    onBack = {},
                    onPairing = {},
                    onFeedback = {},
                    onLegal = {},
                    onUpdate = {},
                    onCrashLogs = {},
                    onDownloadManager = {},
                )
            }
        }

        rule.onNodeWithText("设置").assertIsDisplayed()
        rule.onNodeWithTag("settings-account").assertIsDisplayed()
        listOf(
            "settings-group-appearance",
            "settings-group-playback",
            "settings-group-download",
            "settings-group-privacy",
            "settings-group-about",
            "settings-group-danger",
        ).forEach { tag ->
            rule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag(tag))
            rule.onNodeWithTag(tag).assertIsDisplayed()
        }
        rule.onNodeWithTag("setting-clear-cache").assertIsDisplayed()
    }

    @Test
    fun themeModeWritesThroughToDataStore() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        rule.setContent {
            MorningBriefTheme {
                SettingsScreen(
                    container = container,
                    guestMode = false,
                    offline = false,
                    onBack = {},
                    onPairing = {},
                    onFeedback = {},
                    onLegal = {},
                    onUpdate = {},
                    onCrashLogs = {},
                    onDownloadManager = {},
                )
            }
        }

        rule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag("setting-theme-dark"))
        rule.onNodeWithTag("setting-theme-dark").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { container.settingsRepository.current().themeMode == "dark" }
        }
        assertEquals("dark", runBlocking { container.settingsRepository.current().themeMode })

        rule.onNodeWithTag("setting-theme-system").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { container.settingsRepository.current().themeMode == "system" }
        }
    }
}
