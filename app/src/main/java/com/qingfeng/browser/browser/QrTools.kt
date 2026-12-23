package com.qingfeng.browser.browser

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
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

/** 二维码/条码生成与识别。生成使用 ZXing，识别支持摄像头帧、当前网页画面和相册图片。 */
object QrTools {
    private val ALL_FORMATS = listOf(
        BarcodeFormat.QR_CODE,
        BarcodeFormat.DATA_MATRIX,
        BarcodeFormat.AZTEC,
        BarcodeFormat.PDF_417,
        BarcodeFormat.CODE_39,
        BarcodeFormat.CODE_93,
        BarcodeFormat.CODE_128,
        BarcodeFormat.ITF,
        BarcodeFormat.CODABAR,
        BarcodeFormat.EAN_8,
        BarcodeFormat.EAN_13,
        BarcodeFormat.UPC_A,
        BarcodeFormat.UPC_E,
        BarcodeFormat.RSS_14,
        BarcodeFormat.RSS_EXPANDED,
    )

    private fun hints() = mapOf(
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.ALSO_INVERTED to true,
        DecodeHintType.CHARACTER_SET to "UTF-8",
        DecodeHintType.POSSIBLE_FORMATS to ALL_FORMATS,
    )

    /** DataMatrix 在整张截图里经常需要纯码模式才能识别，作为普通模式失败后的补充。 */
    private fun pureHints() = hints() + (DecodeHintType.PURE_BARCODE to true)

    private fun decodeSource(source: com.google.zxing.LuminanceSource, allowPure: Boolean = true): String? {
        val attempts = if (allowPure) listOf(hints(), pureHints()) else listOf(hints())
        for (hint in attempts) {
            try {
                val result = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), hint)
                result.text?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            } catch (_: Exception) { }
            try {
                // 反色二维码（深底白码）也要能识别。
                val result = MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source.invert())), hint)
                result.text?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
            } catch (_: Exception) { }
        }
        return null
    }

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
            decodeSource(RGBLuminanceSource(w, h, pixels))
        } catch (_: Exception) {
            null
        }
    }

    /** 摄像头 YUV 帧识别：直接取 Y 平面，不转 JPEG，避免每帧编码拖慢预览。 */
    fun decodeYuv(data: ByteArray, width: Int, height: Int, allowPure: Boolean = true): String? {
        if (data.size < width * height || width < 8 || height < 8) return null
        return try {
            // 摄像头每帧都跑纯码模式会明显耗电，纯码回退只留给相册/截图。
            decodeSource(PlanarYUVLuminanceSource(data, width, height, 0, 0, width, height, false), allowPure = allowPure)
        } catch (_: Exception) { null }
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
        Toasts.show(L("没有识别到二维码或条码，可以调整距离、光线，或换一张更清晰的图片"))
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
