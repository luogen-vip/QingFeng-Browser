package com.qingfeng.browser

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qingfeng.browser.browser.QrTools
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class QrToolsTest {
    @Test
    fun generatedQrCanBeDecodedBack() = runBlocking {
        val text = "https://example.com/qingfeng?from=qr_test"
        val bmp = QrTools.generate(text, 480)
        assertNotNull(bmp)
        assertEquals(text, QrTools.decode(bmp!!))
        bmp.recycle()
    }

    @Test
    fun emptyBitmapReturnsNullInsteadOfCrashing() = runBlocking {
        val bmp = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        assertEquals(null, QrTools.decode(bmp))
        bmp.recycle()
    }
}
