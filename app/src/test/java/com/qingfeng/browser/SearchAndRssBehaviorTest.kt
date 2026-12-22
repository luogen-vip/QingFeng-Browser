package com.qingfeng.browser

import com.qingfeng.browser.browser.SearchSwitch
import com.qingfeng.browser.core.SearchEngine
import com.qingfeng.browser.core.Settings
import com.qingfeng.browser.features.rss.Rss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SearchAndRssBehaviorTest {
    @Test
    fun blankNameFallsBackToDerivedRecognizableName() {
        val quark = SearchEngine("custom", "", "https://quark.sm.cn/s?q={q}")
        assertEquals("夸克搜索", quark.displayName())
        val google = SearchEngine("custom2", "", "https://www.google.com/search?q={q}")
        assertEquals("谷歌", google.displayName())
        val unknown = SearchEngine("custom3", "", "https://search.example.com/?q={q}")
        assertEquals("Search", unknown.displayName())
    }

    @Test
    fun templateGetsQueryPlaceholderAndScheme() {
        assertEquals("https://www.baidu.com?q={q}", SearchEngine.normalizeTemplate("www.baidu.com"))
        assertEquals("https://www.baidu.com/s?wd={q}", SearchEngine.normalizeTemplate("https://www.baidu.com/s?wd={q}"))
        assertEquals("https://example.com/search?q={q}", SearchEngine.normalizeTemplate("https://example.com/search"))
    }

    @Test
    fun brokenDefaultEngineFallsBackToUsableEngine() {
        val broken = SearchEngine("broken", "", "")
        val valid = SearchEngine("valid", "", "https://www.bing.com/search?q={q}")
        val s = Settings(
            searchEngines = listOf(broken, valid),
            defaultEngine = "broken",
            defaultEngineCustomized = true,
        )
        assertTrue(s.engine().url.contains("{q}"))
        assertEquals("valid", s.engine().key)
    }

    @Test
    fun searchUrlCanBeReusedWithAnotherEngine() {
        val engines = listOf(SearchEngine.BAIDU, SearchEngine.BING)
        val match = SearchSwitch.match("https://www.baidu.com/s?wd=%E9%9D%92%E6%9E%AB", engines)
        assertNotNull(match)
        assertEquals("baidu", match!!.engine.key)
        assertEquals("青枫", match.query)
        val bing = SearchSwitch.switchTo(SearchEngine.BING, match.query)
        assertTrue(bing.startsWith("https://cn.bing.com/search?q="))
        assertTrue(bing.contains("%E9%9D%92%E6%9E%AB"))
    }

    @Test
    fun rssKeepsCoverAndResolvesRelativeLinks() {
        val xml = """
            <rss version="2.0"><channel><title>demo</title>
              <item>
                <title>Article</title>
                <link>/posts/1</link>
                <description><![CDATA[<p><img src="/cover.jpg"/></p><p>summary</p>]]></description>
                <enclosure url="/enc.png" type="image/png"/>
              </item>
            </channel></rss>
        """.trimIndent()
        val items = Rss.parse(xml, "https://example.com/feed.xml")
        assertNotNull(items)
        val item = items!!.first()
        assertEquals("https://example.com/posts/1", item.link)
        assertEquals("https://example.com/cover.jpg", item.image)
    }
}
