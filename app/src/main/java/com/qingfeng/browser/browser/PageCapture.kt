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
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** 网页截图：可视区域 / 整页长截图。长截图按视口逐段 draw 后拼接，限制最大高度防止 OOM。 */
object PageCapture {
    private const val MAX_FULL_HEIGHT = 10000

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
                // 除了写相册，再留一份缓存文件给应用内预览：截图完成后可以直接查看/分享，
                // 不用先去系统相册里翻。相册写入失败也不影响应用内预览。
                val previewFile = withContext(Dispatchers.IO) { savePreview(bitmap, name) }
                val uri = withContext(Dispatchers.IO) { saveToGallery(bitmap, name) }
                bitmap.recycle()
                when {
                    previewFile != null -> {
                        Toasts.show(L("截图已保存，可直接查看或分享"))
                        Router.push("preview", mapOf(
                            "path" to previewFile.absolutePath,
                            "name" to name,
                            "mime" to "image/png",
                        ))
                    }
                    uri != null -> Toasts.show(L("已保存到相册：%s").format(name))
                    else -> Toasts.show(L("保存失败，请检查相册权限"))
                }
            } catch (e: Exception) {
                Toasts.show(L("截图失败：%s").format(e.message ?: ""))
            }
        }
    }

    /** 视频全屏层截取到的一帧，直接写相册并打开应用内预览。 */
    fun publish(bitmap: Bitmap) {
        AppScope.launch(Dispatchers.Main) {
            try {
                val name = "青枫视频截图_${System.currentTimeMillis()}.png"
                val previewFile = withContext(Dispatchers.IO) { savePreview(bitmap, name) }
                val uri = withContext(Dispatchers.IO) { saveToGallery(bitmap, name) }
                if (!bitmap.isRecycled) bitmap.recycle()
                when {
                    previewFile != null -> {
                        Toasts.show(L("视频画面已截取，可直接查看或分享"))
                        Router.push("preview", mapOf(
                            "path" to previewFile.absolutePath,
                            "name" to name,
                            "mime" to "image/png",
                        ))
                    }
                    uri != null -> Toasts.show(L("视频画面已保存到相册"))
                    else -> Toasts.show(L("截图保存失败，请检查相册权限"))
                }
            } catch (e: Exception) {
                Toasts.show(L("视频截图失败：%s").format(e.message ?: ""))
            }
        }
    }

    private suspend fun fullShot(wv: WebView, width: Int, viewH: Int): Bitmap? {
        // 先试 WebView 自己保存的整页 Picture：它在软件层下能拿到整篇文档，
        // 比逐屏 draw 更不容易出现“下面是空白”的拼接问题。
        val picture = withContext(Dispatchers.Main) {
            val oldLayer = wv.layerType
            try {
                wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                wv.capturePicture()
            } catch (_: Exception) {
                null
            } finally {
                try { wv.setLayerType(oldLayer, null) } catch (_: Exception) { }
            }
        }
        if (picture != null && picture.width > 0 && picture.height > viewH + 8) {
            val content = picture.height.coerceAtMost(MAX_FULL_HEIGHT)
            val out = Bitmap.createBitmap(width, content, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(android.graphics.Color.WHITE)
            val scale = width.toFloat() / picture.width.toFloat()
            canvas.save()
            canvas.scale(scale, 1f)
            canvas.drawPicture(picture)
            canvas.restore()
            return out
        }

        // 回退：逐屏滚动绘制。必须临时切软件层，硬件加速层直接 draw 到 Bitmap 时
        // 只有当前视口会真正落像素，滚到下面的内容就会变成白色空白。
        val content = maxOf(wv.contentHeight, viewH).coerceAtMost(MAX_FULL_HEIGHT)
        val out = Bitmap.createBitmap(width, content, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val oldY = wv.scrollY
        val oldLayer = wv.layerType
        return try {
            withContext(Dispatchers.Main) {
                wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
            }
            var y = 0
            while (y < content) {
                withContext(Dispatchers.Main) {
                    wv.scrollTo(0, y)
                    wv.invalidate()
                }
                delay(120)
                val h = minOf(viewH, content - y)
                val tile = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                withContext(Dispatchers.Main) { wv.draw(Canvas(tile)) }
                canvas.drawBitmap(tile, 0f, y.toFloat(), null)
                tile.recycle()
                y += h
            }
            out
        } catch (_: Exception) {
            out.recycle()
            null
        } finally {
            withContext(Dispatchers.Main) {
                try { wv.scrollTo(0, oldY) } catch (_: Exception) { }
                try { wv.setLayerType(oldLayer, null) } catch (_: Exception) { }
            }
        }
    }

    /** 截图预览用的缓存文件；不写相册也能在应用内直接查看和分享。 */
    private fun savePreview(bitmap: Bitmap, name: String): File? = try {
        val dir = File(Files.cacheDir(App.ctx), "screenshots").apply { mkdirs() }
        val file = File(dir, name)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        file
    } catch (_: Exception) { null }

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
