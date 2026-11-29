package com.morningbrief.app

internal sealed interface LegalBlock {
    data class Paragraph(val text: String) : LegalBlock
    data class Ordered(val number: String, val text: String) : LegalBlock
    data class Bullet(val text: String) : LegalBlock
}

internal data class LegalSection(val heading: String, val blocks: List<LegalBlock>)

internal data class LegalDocument(
    val title: String,
    val effectiveDate: String,
    val sections: List<LegalSection>,
)

private val orderedItemPattern = Regex("""^(\d+)\.\s+(.+)$""")
private val bulletItemPattern = Regex("""^[-*]\s+(.+)$""")

internal fun parseLegalDocument(markdown: String): LegalDocument {
    var title = ""
    var effectiveDate = ""
    val sections = mutableListOf<LegalSection>()
    var heading: String? = null
    val blocks = mutableListOf<LegalBlock>()
    val paragraph = StringBuilder()
    // 列表项后面的非空行视为该条目的续行，直到空行或下一列表项；避免把一句话拆成多段。
    var continuationListIndex: Int? = null

    fun flushParagraph() {
        val text = cleanLegalText(paragraph.toString())
        if (text.isNotBlank()) blocks += LegalBlock.Paragraph(text)
        paragraph.clear()
    }

    fun flushSection() {
        flushParagraph()
        continuationListIndex = null
        heading?.takeIf { it.isNotBlank() }?.let { current ->
            sections += LegalSection(current, blocks.toList())
        }
        heading = null
        blocks.clear()
    }

    markdown.lineSequence().forEach { raw ->
        val line = raw.trim()
        val ordered = orderedItemPattern.matchEntire(line)
        val bullet = bulletItemPattern.matchEntire(line)
        when {
            line.startsWith("# ") && title.isBlank() -> {
                title = cleanLegalText(line.removePrefix("# "))
            }
            line.startsWith("## ") -> {
                flushSection()
                heading = cleanLegalText(line.removePrefix("## "))
            }
            heading == null && line.startsWith("生效日期") -> {
                effectiveDate = cleanLegalText(
                    line.removePrefix("生效日期").trim().removePrefix("：").trim(),
                )
            }
            line.isBlank() -> {
                flushParagraph()
                continuationListIndex = null
            }
            heading == null -> Unit
            ordered != null -> {
                flushParagraph()
                blocks += LegalBlock.Ordered(ordered.groupValues[1], cleanLegalText(ordered.groupValues[2]))
                continuationListIndex = blocks.lastIndex
            }
            bullet != null -> {
                flushParagraph()
                blocks += LegalBlock.Bullet(cleanLegalText(bullet.groupValues[1]))
                continuationListIndex = blocks.lastIndex
            }
            else -> {
                val listIndex = continuationListIndex
                val cleaned = cleanLegalText(line)
                if (listIndex != null && listIndex == blocks.lastIndex) {
                    blocks[listIndex] = when (val block = blocks[listIndex]) {
                        is LegalBlock.Ordered -> block.copy(text = joinLegalText(block.text, cleaned))
                        is LegalBlock.Bullet -> block.copy(text = joinLegalText(block.text, cleaned))
                        is LegalBlock.Paragraph -> block
                    }
                } else {
                    val current = paragraph.toString()
                    paragraph.clear()
                    paragraph.append(joinLegalText(current, cleaned))
                }
            }
        }
    }
    flushSection()
    return LegalDocument(title = title, effectiveDate = effectiveDate, sections = sections)
}

/**
 * 拼接被硬换行拆开的同段文本：中文/全角字符之间直接相连，英文与数字之间保留一个空格。
 */
internal fun joinLegalText(left: String, right: String): String {
    if (left.isBlank()) return right
    if (right.isBlank()) return left
    val leftChar = left.last()
    val rightChar = right.first()
    val noSpace = leftChar.isCjkOrFullWidth() || rightChar.isCjkOrFullWidth() ||
        rightChar in ",.;:!?，。；：！？、"
    return if (noSpace) left + right else "$left $right"
}

private fun Char.isCjkOrFullWidth(): Boolean =
    code in 0x3000..0x303F ||
        code in 0x4E00..0x9FFF ||
        code in 0xFF00..0xFFEF

private fun cleanLegalText(raw: String): String =
    raw.replace("`", "").replace("**", "").trim()
