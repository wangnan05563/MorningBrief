package com.morningbrief.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.morningbrief.core.designsystem.MorningBriefTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LegalScreenUiTest {
    @get:Rule
    val rule = createComposeRule()

    private fun capture(name: String) {
        val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/MorningBrief")
        }
        val uri = requireNotNull(
            context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values),
        )
        requireNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun waitForDocument(title: String) {
        rule.waitUntil(timeoutMillis = 10_000) {
            rule.onAllNodesWithText(title, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun privacyAndTermsShareUnifiedLegalLayout() {
        val container = (ApplicationProvider.getApplicationContext() as MorningBriefApplication).container
        var kind by mutableStateOf("privacy")
        rule.setContent {
            MorningBriefTheme {
                key(kind) {
                    LegalScreen(container = container, kind = kind, onBack = {})
                }
            }
        }

        waitForDocument("MorningBrief Android 隐私政策")
        rule.onNodeWithTag("legal-title")
            .assertTextContains("MorningBrief Android 隐私政策", substring = true)
        rule.onNodeWithTag("legal-effective-date")
            .assertTextContains("2026-11-26", substring = true)
        assertTrue(
            "隐私政策首节应加载",
            rule.onAllNodesWithText("一、我们收集什么", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(
            "编号条目应按独立段落渲染",
            rule.onAllNodesWithText("设备标识与配对凭证", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        capture("t06572-privacy-top.png")

        rule.onNodeWithTag("legal-list-privacy")
            .performScrollToNode(hasTestTag("legal-section-4"))
        assertTrue(
            "你的权利节应可滚动到达",
            rule.onAllNodesWithText("五、你的权利", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        capture("t06572-privacy-rights.png")

        rule.onNodeWithTag("legal-list-privacy")
            .performScrollToNode(hasTestTag("legal-supplement-permissions"))
        rule.onNodeWithTag("legal-supplement-permissions").assertExists()
        capture("t06572-privacy-supplements.png")

        rule.onNodeWithTag("legal-list-privacy")
            .performScrollToNode(hasTestTag("legal-supplement-ai"))
        rule.onNodeWithTag("legal-supplement-ai").assertExists()

        rule.onNodeWithTag("legal-list-privacy")
            .performScrollToNode(hasTestTag("legal-supplement-delete"))
        rule.onNodeWithTag("legal-supplement-delete").assertExists()

        rule.onNodeWithTag("legal-list-privacy")
            .performScrollToNode(hasTestTag("legal-public-url"))
        rule.onNodeWithTag("legal-public-url").assertIsDisplayed()
        capture("t06572-privacy-tail.png")

        rule.runOnIdle { kind = "terms" }
        waitForDocument("MorningBrief Android 用户协议")
        rule.onNodeWithTag("legal-title")
            .assertTextContains("MorningBrief Android 用户协议", substring = true)
        rule.onNodeWithTag("legal-effective-date")
            .assertTextContains("2026-11-26", substring = true)
        assertTrue(
            "用户协议首节应加载",
            rule.onAllNodesWithText("一、服务说明", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(
            "用户协议不应出现隐私页专属删除入口",
            rule.onAllNodesWithTag("delete-local-data").fetchSemanticsNodes().isEmpty(),
        )
        capture("t06572-terms-top.png")

        rule.onNodeWithTag("legal-list-terms")
            .performScrollToNode(hasTestTag("legal-section-5"))
        assertTrue(
            "协议变更节应可滚动到达",
            rule.onAllNodesWithText("六、协议变更与联系", substring = true).fetchSemanticsNodes().isNotEmpty(),
        )
        capture("t06572-terms-tail.png")

        rule.onNodeWithTag("legal-list-terms")
            .performScrollToNode(hasTestTag("legal-public-url"))
        rule.onNodeWithTag("legal-public-url").assertIsDisplayed()
    }
}
