package com.qingfeng.browser

import com.qingfeng.browser.browser.PageResources
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PageResourcesTest {
    private val sample = """
        {"title":"测试页","url":"https://example.com/a","text":"正文内容",
         "images":[{"url":"https://example.com/1.jpg","text":"图一","extra":"800×600"},
                   {"url":"data:image/png;base64,AA","text":"内嵌图","extra":"10×10"}],
         "links":[{"url":"https://example.com/b","text":"链接 B"}],
         "videos":[{"url":"https://example.com/a.mp4","text":"","extra":"视频"}],
         "audios":[{"url":"https://example.com/a.mp3","text":"","extra":"音频"}]}
    """.trimIndent()

    @Test
    fun parseRawJson() {
        val d = PageResources.parse(sample)
        assertNotNull(d)
        assertEquals("测试页", d!!.title)
        assertEquals(1, d.links.size)
        assertEquals(1, d.videos.size)
        assertEquals(1, d.audios.size)
        assertEquals(2, d.images.size)
        assertEquals("图一", d.images[0].text)
        assertTrue(PageResources.downloadable(d.images[0].url))
        assertFalse(PageResources.downloadable(d.images[1].url))
    }

    @Test
    fun parseJavascriptEncodedString() {
        val encoded = JSONObject.quote(sample)
        val d = PageResources.parse(encoded)
        assertNotNull(d)
        assertEquals("https://example.com/a", d!!.url)
        assertEquals("正文内容", d.text)
    }

    @Test
    fun brokenJsonDoesNotCrash() {
        assertEquals(null, PageResources.parse("not json"))
        assertEquals(null, PageResources.parse(null))
    }
}
