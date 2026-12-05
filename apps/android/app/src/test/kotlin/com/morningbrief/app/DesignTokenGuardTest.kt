package com.morningbrief.app

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T07164：设计令牌守卫。
 *
 * 页面与组件只能消费 [com.morningbrief.core.designsystem.LocalMorningBriefColors] 的语义色，
 * 原始十六进制只能出现在主题文件里。这里直接扫描所有模块的 `src/main/kotlin`，
 * 在 JVM 单测阶段拦下新写的硬编码颜色，避免只靠 Code Review 漏检。
 */
class DesignTokenGuardTest {
    @Test
    fun noRawHexColorsOutsideTheme() {
        val androidRoot = File("../..").canonicalFile
        assertTrue("找不到 Android 工程根目录: $androidRoot", androidRoot.isDirectory)
        val offenders = androidRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.invariantSeparatorsPath.contains("src/main/kotlin") }
            .filterNot { it.name == "MorningBriefTheme.kt" }
            .flatMap { file ->
                file.useLines { lines ->
                    lines.withIndex()
                        .filter { (_, line) -> RAW_COLOR.containsMatchIn(line) }
                        .map { (index, line) -> "${file.relativeTo(androidRoot)}:${index + 1}: ${line.trim()}" }
                        .toList()
                        .asSequence()
                }
            }
            .toList()

        assertTrue(
            buildString {
                appendLine("发现 ${offenders.size} 处主题外的硬编码颜色（应改用 LocalMorningBriefColors 语义色）：")
                offenders.take(20).forEach { appendLine(" - $it") }
            },
            offenders.isEmpty(),
        )
    }

    private companion object {
        val RAW_COLOR = Regex("""Color\(0x""")
    }
}
