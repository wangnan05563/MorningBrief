package com.morningbrief.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.morningbrief.core.datastore.SettingsDataStore
import com.morningbrief.core.datastore.SettingsKeys
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun resetOnboardingState() {
        // 同一测试进程里 DataStore 是单例，只删文件不会清掉内存缓存，必须显式写回默认值。
        runBlocking {
            SettingsDataStore(context).update { prefs ->
                prefs[SettingsKeys.privacyAccepted] = false
                prefs[SettingsKeys.privacyConsent] = false
                prefs[SettingsKeys.introSeen] = false
                prefs[SettingsKeys.bindingOnboarded] = false
                prefs[SettingsKeys.notificationsAsked] = false
                prefs.remove(SettingsKeys.preferredChannelIds)
            }
        }
    }

    @Test
    fun firstLaunchPrivacyDeclineEntersGuestAndDoesNotRepeatAfterRecreate() {
        ActivityScenario.launch(MainActivity::class.java).use {
            // ActivityScenario.launch 返回时首帧不一定已经 attach；先等语义树出现，避免整包回归偶发空树。
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("隐私政策与数据说明").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("隐私政策与数据说明").assertIsDisplayed()
            composeRule.onNodeWithText("暂不同意，仅使用本地功能").performScrollTo().performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("游客模式 · 仅本地内容").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("游客模式 · 仅本地内容").assertIsDisplayed()
        }

        val settings = runBlocking { SettingsDataStore(context).current() }
        assertTrue(settings.introSeen)
        assertTrue(settings.bindingOnboarded)
        assertFalse(settings.privacyConsent)

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("游客模式 · 仅本地内容").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("游客模式 · 仅本地内容").assertIsDisplayed()
            composeRule.onNodeWithText("隐私政策与数据说明").assertDoesNotExist()
        }
    }
}
