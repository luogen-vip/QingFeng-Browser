package com.qingfeng.browser.browser

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

/** 二维码生成与识别。生成使用 ZXing，识别支持当前网页画面和相册图片。 */
object QrTools {
    fun generate(text: String, size: Int = 720): Bitmap? = try {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val row = y * size
            for (x in 0 until size) pixels[row + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
        }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    } catch (_: Exception) { null }

    suspend fun decode(bitmap: Bitmap): String? = withContext(Dispatchers.Default) {
        try {
            val w = bitmap.width
            val h = bitmap.height
            if (w < 8 || h < 8) return@withContext null
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            val binary = BinaryBitmap(HybridBinarizer(source))
            val hints = mapOf(
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            )
            val result = try {
                MultiFormatReader().decode(binary, hints)
            } catch (_: Exception) {
                // 反色二维码（深底白码）也要能识别。
                val inverted = BinaryBitmap(HybridBinarizer(source.invert()))
                MultiFormatReader().decode(inverted, hints)
            }
            result.text?.trim()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** 截取当前网页可视区域并识别二维码。 */
    suspend fun scanTab(tabId: Int): String? {
        val wv = withContext(Dispatchers.Main) {
            Tabs.byId(tabId)?.page?.webView
        } ?: return null
        val shot = withContext(Dispatchers.Main) { PageCapture.snapshot(wv) } ?: return null
        val text = decode(shot)
        shot.recycle()
        return text
    }

    suspend fun decodeUri(open: () -> InputStream?): String? = withContext(Dispatchers.IO) {
        var bmp: Bitmap? = null
        try {
            bmp = open()?.use { com.qingfeng.browser.core.ImageDecode.decode(it.readBytes()) }
            if (bmp == null) null else decode(bmp)
        } catch (_: Exception) {
            null
        } finally {
            bmp?.recycle()
        }
    }

    /** 从相册识别；失败时给出明确提示，不静默失败。 */
    fun scanGallery(onPick: () -> Unit) {
        onPick()
    }

    fun toastNoQr() {
        Toasts.show(L("当前画面没有识别到二维码，可以把二维码移到屏幕中间再试"))
    }

    /** 保存生成的二维码图片到相册。 */
    fun save(bitmap: Bitmap) {
        AppScope.launch(Dispatchers.IO) {
            val name = "青枫二维码_${System.currentTimeMillis()}.png"
            val uri = PageCapture.saveToGallery(bitmap, name)
            withContext(Dispatchers.Main) {
                Toasts.show(if (uri != null) L("已保存到相册：%s").format(name) else L("保存失败，请检查相册权限"))
            }
        }
    }
}
