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
import org.junit.Rule
import org.junit.Test

class MorningOfflineSettingsTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun toggleKeepDaysAndFailureReasonWriteThrough() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        runBlocking { container.settingsRepository.setMorningOfflineEnabled(false) }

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

        rule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag("setting-morning-offline-toggle"))
        rule.onNodeWithTag("setting-morning-offline-toggle").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { container.settingsRepository.current().morningOfflineEnabled }
        }
        rule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag("setting-morning-offline-keep"))
        rule.onNodeWithTag("setting-morning-offline-keep").assertIsDisplayed()

        rule.onNodeWithTag("setting-morning-offline-days-14").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { container.settingsRepository.current().morningOfflineKeepDays == 14 }
        }

        runBlocking {
            container.settingsRepository.recordMorningOfflineRun(
                success = false,
                message = "存储空间不足：剩余 300MB，至少需要 500MB",
                at = 1_795_873_200_000L,
                episodeIds = emptySet(),
            )
        }
        rule.onNodeWithTag("settings-list").performScrollToNode(hasTestTag("setting-morning-offline-result"))
        rule.onNodeWithTag("setting-morning-offline-result").assertIsDisplayed()
        rule.onNodeWithText("存储空间不足：剩余 300MB，至少需要 500MB", substring = true).assertIsDisplayed()
        rule.onNodeWithText("失败").assertIsDisplayed()

        runBlocking {
            container.settingsRepository.setMorningOfflineEnabled(false)
            container.settingsRepository.setMorningOfflineKeepDays(7)
        }
    }
}
