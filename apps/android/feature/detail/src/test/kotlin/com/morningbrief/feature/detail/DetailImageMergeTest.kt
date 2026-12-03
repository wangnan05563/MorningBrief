package com.morningbrief.feature.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** T07011：安卓端轮播/插图取图口径必须与小程序 parseImages 一致。 */
class DetailImageMergeTest {

    @Test
    fun `extracts markdown then html images in text order`() {
        val text = "开头 ![](https://a.example/1.jpg) 中间 <img src=\"https://b.example/2.png\"/> 结尾"
        assertEquals(
            listOf("https://a.example/1.jpg", "https://b.example/2.png"),
            extractImageUrls(text),
        )
    }

    @Test
    fun `merge dedupes script images before payload and segment covers`() {
        val merged = mergeCarouselImages(
            script = listOf("![x](https://a.example/1.jpg) 正文"),
            payloadImages = listOf("https://a.example/1.jpg", "https://b.example/2.png"),
            segmentCovers = listOf("https://b.example/2.png", null, "https://c.example/3.jpg"),
        )
        assertEquals(
            listOf("https://a.example/1.jpg", "https://b.example/2.png", "https://c.example/3.jpg"),
            merged,
        )
    }

    @Test
    fun `merge keeps cover-only episodes working`() {
        assertTrue(mergeCarouselImages(emptyList(), emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun `strip image markup leaves readable text`() {
        assertEquals(
            "开头  中间  结尾",
            stripImageMarkup("开头 ![](https://a.example/1.jpg) 中间 <img src='https://b.example/2.png'> 结尾"),
        )
    }
}
