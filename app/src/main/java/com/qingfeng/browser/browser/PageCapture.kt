package com.qingfeng.browser.browser

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.WebView
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** 网页截图：可视区域 / 整页长截图。长截图按视口逐段 draw 后拼接，限制最大高度防止 OOM。 */
object PageCapture {
    private const val MAX_FULL_HEIGHT = 9000

    fun capture(tabId: Int, full: Boolean) {
        AppScope.launch(Dispatchers.Main) {
            val tab = Tabs.byId(tabId)
            val wv = tab?.page?.webView
            if (tab == null || wv == null || tab.showHome) {
                Toasts.show(L("当前页面无法截图"))
                return@launch
            }
            val width = wv.width
            val viewH = wv.height
            if (width <= 0 || viewH <= 0) {
                Toasts.show(L("页面还没渲染完成，请稍后再试"))
                return@launch
            }
            try {
                val bitmap = if (!full) {
                    val b = Bitmap.createBitmap(width, viewH, Bitmap.Config.ARGB_8888)
                    wv.draw(Canvas(b))
                    b
                } else {
                    fullShot(wv, width, viewH)
                }
                if (bitmap == null) {
                    Toasts.show(L("截图失败，页面内容过长或渲染异常"))
                    return@launch
                }
                val name = "青枫截图_${System.currentTimeMillis()}.png"
                val uri = withContext(Dispatchers.IO) { saveToGallery(bitmap, name) }
                bitmap.recycle()
                if (uri != null) Toasts.show(L("已保存到相册：%s").format(name))
                else Toasts.show(L("保存失败，请检查相册权限"))
            } catch (e: Exception) {
                Toasts.show(L("截图失败：%s").format(e.message ?: ""))
            }
        }
    }

    private suspend fun fullShot(wv: WebView, width: Int, viewH: Int): Bitmap? {
        val content = maxOf(wv.contentHeight, viewH).coerceAtMost(MAX_FULL_HEIGHT)
        val out = Bitmap.createBitmap(width, content, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val oldY = wv.scrollY
        var y = 0
        while (y < content) {
            wv.scrollTo(0, y)
            delay(120)
            val h = minOf(viewH, content - y)
            val tile = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
            wv.draw(Canvas(tile))
            canvas.drawBitmap(tile, 0f, y.toFloat(), null)
            tile.recycle()
            y += h
        }
        wv.scrollTo(0, oldY)
        return out
    }

    /** 当前可视区域快照，调用方负责 recycle。 */
    fun snapshot(wv: WebView): Bitmap? = try {
        val w = wv.width
        val h = wv.height
        if (w <= 0 || h <= 0) null else {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            wv.draw(Canvas(b))
            b
        }
    } catch (_: Exception) { null }

    /** 供二维码、涂鸦等复用：把 Bitmap 写入系统相册。 */
    fun saveToGallery(bitmap: Bitmap, name: String): Uri? {
        val resolver = App.ctx.contentResolver
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/青枫浏览器")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri
            } catch (_: Exception) {
                resolver.delete(uri, null, null)
                null
            }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "青枫浏览器")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, name)
            try {
                FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                MediaScannerConnection.scanFile(App.ctx, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                Uri.fromFile(file)
            } catch (_: Exception) {
                null
            }
        }
    }
}
