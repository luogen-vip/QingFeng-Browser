package com.qingfeng.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qingfeng.browser.core.IcoProxy
import com.qingfeng.browser.features.preview.fileBadge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class IcoSupportTest {
    @Test fun detectsIcoAndCurLinksWithQuery() {
        assertTrue(IcoProxy.isIcoUrl("https://www.toutiao.com/favicon.ico"))
        assertTrue(IcoProxy.isIcoUrl("https://example.com/a/b/icon.ICO?x=1"))
        assertTrue(IcoProxy.isIcoUrl("https://example.com/cursor.cur"))
        assertFalse(IcoProxy.isIcoUrl("https://example.com/favicon.png"))
        assertFalse(IcoProxy.isIcoUrl("https://example.com/ico"))
    }

    @Test fun apkUsesAndroidIconInsteadOfApkText() {
        assertNull(fileBadge("淘宝.apk"))
        assertEquals("PDF", fileBadge("报告.pdf"))
        assertEquals("DOCX", fileBadge("文档.docx"))
        assertEquals("XAPK", fileBadge("游戏.xapk"))
    }
}
