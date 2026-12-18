package com.morningbrief.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** T06375 / REQ-026 P1：反馈附件客户端辅助函数单测（魔数识别与文件名清洗）。 */
class FeedbackAttachmentHelperTest {
    @Test
    fun detectImageMimeRecognizesPngJpegWebp() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val webp = "RIFF\u0000\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.US_ASCII)

        assertEquals("image/png", detectImageMime(png))
        assertEquals("image/jpeg", detectImageMime(jpeg))
        assertEquals("image/webp", detectImageMime(webp))
    }

    @Test
    fun detectImageMimeRejectsUnknownOrTruncatedBytes() {
        assertNull(detectImageMime(byteArrayOf()))
        assertNull(detectImageMime("GIF89a".toByteArray()))
        assertNull(detectImageMime("RIFF\u0000\u0000\u0000\u0000WAVE".toByteArray(Charsets.US_ASCII)))
        // 长度不足 12 的 RIFF 头不能被误判为 WebP
        assertNull(detectImageMime("RIFFWEBP".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun buildAttachmentNameStripsPathsAndSanitizes() {
        assertEquals("shot.png", buildAttachmentName("content://media/picker/1/shot", ".png"))
        assertEquals("截图_1.png", buildAttachmentName("截图 1?.jpg", ".png"))
        assertEquals("screenshot.webp", buildAttachmentName("///", ".webp"))
        assertEquals("screenshot.jpg", buildAttachmentName(null, ".jpg"))
    }

    @Test
    fun buildAttachmentNameTruncatesLongStem() {
        val name = buildAttachmentName("a".repeat(200) + ".png", ".png")
        assertEquals(60 + ".png".length, name.length)
        assertEquals(".png", name.takeLast(4))
    }
}