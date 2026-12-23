package com.qingfeng.browser

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.qingfeng.browser.browser.QrTools
import org.junit.Assert.assertEquals
import org.junit.Test

class QrDecodeTest {
    private fun yuv(matrix: com.google.zxing.common.BitMatrix): ByteArray {
        val w = matrix.width
        val h = matrix.height
        val data = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) data[y * w + x] = if (matrix.get(x, y)) 0 else 255.toByte()
        return data
    }

    @Test fun qrYuvFrameDecodes() {
        val matrix = MultiFormatWriter().encode("https://qingfeng.example/qr", BarcodeFormat.QR_CODE, 240, 240)
        assertEquals("https://qingfeng.example/qr", QrTools.decodeYuv(yuv(matrix), 240, 240))
    }

    @Test fun invertedQrFrameDecodes() {
        val matrix = MultiFormatWriter().encode("inverted-code", BarcodeFormat.QR_CODE, 240, 240)
        val w = matrix.width
        val h = matrix.height
        val data = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) data[y * w + x] = if (matrix.get(x, y)) 255.toByte() else 0
        assertEquals("inverted-code", QrTools.decodeYuv(data, w, h))
    }

    @Test fun dataMatrixAndAztecDecodeToo() {
        val dm = MultiFormatWriter().encode("DM-2026", BarcodeFormat.DATA_MATRIX, 240, 240)
        assertEquals("DM-2026", QrTools.decodeYuv(yuv(dm), 240, 240))
        val aztec = MultiFormatWriter().encode("AZTEC-QF", BarcodeFormat.AZTEC, 260, 260)
        assertEquals("AZTEC-QF", QrTools.decodeYuv(yuv(aztec), 260, 260))
    }

    @Test fun code128BarcodeDecodesToo() {
        val matrix = MultiFormatWriter().encode("QF-123456", BarcodeFormat.CODE_128, 480, 120)
        assertEquals("QF-123456", QrTools.decodeYuv(yuv(matrix), 480, 120))
    }
}
