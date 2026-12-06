package com.morningbrief.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T06840 门禁：edge-to-edge 适配不允许回退成「写死系统栏高度」。
 *
 * 背景：targetSdk 35 在 Android 15 上强制全屏绘制（内容延伸到状态栏/导航栏后面）。
 * 本工程此前没有任何 WindowInsets 处理、底栏又是固定高度，导致首启页顶部标题被状态栏
 * 遮挡、底部按钮被手势条压住。唯一正确的修法是系统提供的 inset 机制，所以这里把
 * 「关键文件必须使用 insets」「不许出现手算的系统栏高度」做成会红的单测——
 * 后续任何页面改回固定 dp 补偿，都会在这里先失败。
 */
class EdgeToEdgeInsetsTest {
    private fun source(name: String): String {
        val rel = "src/main/kotlin/com/morningbrief/app/$name"
        // Gradle 单测的工作目录通常是模块目录（app/），IDE 里可能是仓库根；
        // 三个候选覆盖两种入口，找不到时把尝试过的绝对路径打出来，避免「红得莫名其妙」。
        val candidates = listOf(File(rel), File("app/$rel"), File("../app/$rel"))
        val file = candidates.firstOrNull { it.isFile }
            ?: error("找不到 $name，尝试过：${candidates.joinToString { it.absolutePath }}")
        return file.readText()
    }

    @Test
    fun activityOptsIntoEdgeToEdge() {
        val src = source("MainActivity.kt")
        assertTrue(
            "MainActivity 必须显式 enableEdgeToEdge()，否则 Android 14 与 15 的布局基准不一致",
            src.contains("enableEdgeToEdge()"),
        )
    }

    @Test
    fun scaffoldReservesSystemBarsAndBottomBarReservesNavigationBars() {
        val src = source("MainScaffold.kt")
        assertTrue(
            "Scaffold 需显式按 systemBars 让位（状态栏 + 横屏/折叠屏左右刘海）",
            src.contains("contentWindowInsets = WindowInsets.systemBars") ||
                src.contains("contentWindowInsets: WindowInsets = WindowInsets.systemBars"),
        )
        assertTrue(
            "底栏需按 navigationBars 让位，而不是靠固定高度硬扛手势条",
            src.contains("windowInsetsPadding(WindowInsets.navigationBars)"),
        )
        assertTrue(
            "底栏背景要先铺到系统栏区域再让位，否则 inset 区会露出页面底色",
            src.contains(".background(colors.card)"),
        )
    }

    @Test
    fun fullScreenScreensOutsideScaffoldReserveSafeDrawing() {
        for (name in listOf("OnboardingScreen.kt", "UpdateScreen.kt")) {
            val src = source(name)
            assertTrue(
                "$name 不在 MainScaffold 的 content 内，必须自己按 safeDrawing 让位",
                src.contains("windowInsetsPadding(WindowInsets.safeDrawing)"),
            )
        }
    }

    @Test
    fun noHardcodedSystemBarHeightCompensation() {
        val suspicious = Regex("""statusBarHeight|navigationBarHeight|statusBarPadding\s*=\s*[0-9]|navigationBarPadding\s*=\s*[0-9]""")
        for (name in listOf("MainActivity.kt", "MainScaffold.kt", "OnboardingScreen.kt", "UpdateScreen.kt")) {
            assertFalse(
                "$name 里出现了手算的系统栏高度，必须改用 WindowInsets",
                suspicious.containsMatchIn(source(name)),
            )
        }
    }
}
