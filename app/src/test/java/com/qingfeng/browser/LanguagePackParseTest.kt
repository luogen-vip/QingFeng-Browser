package com.qingfeng.browser

import com.qingfeng.browser.core.LanguagePackStore
import com.qingfeng.browser.core.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.Charset

/** 语言包导入的纯解析测试：格式、别名键、覆盖统计和无效包拦截。 */
class LanguagePackParseTest {
    @Before fun setUp() {
        Strings.register(mapOf("设置" to "Settings", "下载" to "Download", "书签" to "Bookmarks"))
    }

    @Test fun wrapperWithFlatEntries() {
        val p = LanguagePackStore.parse(
            """{"name":"日本語","language":"ja","entries":{"设置":"設定","下载":"ダウンロード"}}""",
            "fallback",
        )
        assertEquals("日本語", p.name)
        assertEquals("ja", p.language)
        assertEquals(2, p.covered)
        assertEquals("設定", p.entries["设置"])
    }

    @Test fun englishKeysAreNormalizedBackToChinese() {
        val p = LanguagePackStore.parse("""{"Settings":"Réglages","Download":"Télécharger"}""", "fr")
        assertEquals("Réglages", p.entries["设置"])
        assertEquals("Télécharger", p.entries["下载"])
        assertEquals(2, p.covered)
    }

    @Test fun arrayFormIsAccepted() {
        val p = LanguagePackStore.parse("""[{"source":"设置","target":"..."},{"source":"书签","target":"..."}]""", "x")
        assertEquals(2, p.covered)
    }

    @Test fun gbkJsonIsDecodedAndAccepted() {
        val raw = """{"name":"测试","language":"en","entries":{"设置":"Settings","下载":"Download"}}"""
        val bytes = raw.toByteArray(Charset.forName("GB18030"))
        val p = LanguagePackStore.parse(bytes, "fallback")
        assertEquals(2, p.covered)
        assertEquals("Settings", p.entries["设置"])
        assertEquals("测试", p.name)
    }

    @Test fun localeNestedObjectIsAccepted() {
        val p = LanguagePackStore.parse(
            """{"name":"x","locales":{"zh":{"设置":"Settings"},"en":{"下载":"Download"}}}""",
            "x",
        )
        assertEquals(2, p.covered)
    }

    @Test fun unrelatedPackIsRejected() {
        val e = runCatching {
            LanguagePackStore.parse("""{"hello":"world","foo":"bar"}""", "bad")
        }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
    }
}
