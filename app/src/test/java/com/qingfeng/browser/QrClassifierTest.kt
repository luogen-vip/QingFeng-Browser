package com.qingfeng.browser

import com.qingfeng.browser.browser.QrClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrClassifierTest {
    @Test fun webAddressKeepsUrlAndOffersBrowser() {
        val p = QrClassifier.classify("https://example.com/path?q=1")
        assertEquals("https://example.com/path?q=1", p.webUrl)
        assertNull(p.scheme)
        assertFalse(p.isBinary)
    }

    @Test fun wechatSchemeIsClassifiedButNotRewritten() {
        val raw = "weixin://dl/business/?t=abc123"
        val p = QrClassifier.classify(raw)
        assertEquals(raw, p.scheme)
        assertNull(p.webUrl)
        assertTrue(p.kind.contains("微信"))
    }

    @Test fun alipayUrlIsRecognisedAsAlipay() {
        val p = QrClassifier.classify("https://qr.alipay.com/abc123")
        assertEquals("https://qr.alipay.com/abc123", p.webUrl)
        assertTrue(p.kind.contains("支付宝"))
    }

    @Test fun wifiCredentialsAreShownWithoutConnecting() {
        val p = QrClassifier.classify("WIFI:S:MyHome;T:WPA;P:pass123;;")
        assertTrue(p.raw.contains("MyHome"))
        assertTrue(p.detail.contains("MyHome"))
        assertTrue(p.detail.contains("pass123"))
        assertNull(p.webUrl)
    }

    @Test fun binaryCodeIsNotServedAsPlainText() {
        val p = QrClassifier.classify("\u0000\u0001\u0002abc")
        assertTrue(p.isBinary)
        assertFalse(p.displayText.contains('\u0000'))
    }

    @Test fun unknownSchemeIsNotHandedToTheSystem() {
        val p = QrClassifier.classify("javascript:alert(1)")
        assertNull(p.scheme)
        assertTrue(p.kind.contains("其他应用链接"))
    }

    @Test fun otpauthTokenIsCopyOnly() {
        val p = QrClassifier.classify("otpauth://totp/Example:alice?secret=ABC&issuer=Example")
        assertNull(p.scheme)
        assertTrue(p.kind.contains("双重验证"))
    }

    @Test fun ordinaryTextIsCopyOnly() {
        val p = QrClassifier.classify("这是一个普通二维码")
        assertEquals("这是一个普通二维码", p.raw)
        assertNull(p.webUrl)
        assertNull(p.scheme)
        assertFalse(p.isBinary)
    }
}
