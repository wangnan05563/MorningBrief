package com.morningbrief.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegalDocumentParserTest {
    @Test
    fun listContinuationLinesAreMergedIntoSameItem() {
        val doc = parseLegalDocument(
            """
            # 隐私政策
            生效日期：2026-11-26

            ## 一、我们如何处理信息
            1. 本政策适用于
            MorningBrief 的所有功能。
            2. 我们不会出售你的个人信息。

            ## 二、你的权利
            - 你可以随时
            删除本地数据。
            """.trimIndent(),
        )

        assertEquals("隐私政策", doc.title)
        assertEquals("2026-11-26", doc.effectiveDate)
        val section = doc.sections.first()
        val ordered = section.blocks.filterIsInstance<LegalBlock.Ordered>()
        assertEquals("本政策适用于MorningBrief 的所有功能。", ordered[0].text)
        assertEquals("我们不会出售你的个人信息。", ordered[1].text)
        val bullet = doc.sections[1].blocks.filterIsInstance<LegalBlock.Bullet>().single()
        assertEquals("你可以随时删除本地数据。", bullet.text)
    }

    @Test
    fun chineseHardWrapDoesNotInsertSpaces() {
        val doc = parseLegalDocument(
            """
            # 用户协议
            ## 一、服务说明
            MorningBrief 仅在本地
            处理你的收听记录。
            """.trimIndent(),
        )

        val paragraph = doc.sections.single().blocks.filterIsInstance<LegalBlock.Paragraph>().single()
        assertEquals("MorningBrief 仅在本地处理你的收听记录。", paragraph.text)
    }

    @Test
    fun englishWrapKeepsWordBoundaryButNotBeforePunctuation() {
        assertEquals("features. Next", joinLegalText("features.", "Next"))
        assertEquals("privacy policy", joinLegalText("privacy", "policy"))
        assertEquals("版本 1.0。", joinLegalText("版本 1.0", "。"))
        assertTrue(joinLegalText("中文", "继续").startsWith("中文继续"))
    }
}
