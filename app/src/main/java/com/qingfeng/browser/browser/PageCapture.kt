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
import android.view.PixelCopy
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.File
import java.io.FileOutputStream

/** 网页截图：可视区域 / 整页长截图。长截图按视口逐段 draw 后拼接，限制最大高度防止 OOM。 */
object PageCapture {
    // 12000px 对现在的信息流页面远远不够，用户会看到“下半有内容但还没截完”。
    // 提高到 30000px，同时按总像素预算限制，宽度越大允许的高度越低，避免 OOM。
    private const val MAX_FULL_HEIGHT = 30000
    private const val MAX_FULL_PIXELS = 80_000_000L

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
        // 先让页面自己报一次真实文档高度，避免 WebView.contentHeight 只算视口或漏掉内层滚动容器。
        val jsHeight = withContext(Dispatchers.Main) {
            evalAwait(wv, "(function(){try{var d=document.documentElement,b=document.body;" +
                "return Math.max(d?d.scrollHeight:0,d?d.offsetHeight:0,b?b.scrollHeight:0,b?b.offsetHeight:0,window.innerHeight||0)}catch(e){return 0}})()")
        }
        val reported = jsHeight?.toDoubleOrNull()?.toInt() ?: 0
        // RGB_565 每个像素 2 字节，按总像素预算算最大高度；不能用 ARGB_8888 硬扛。
        val memoryLimit = (MAX_FULL_PIXELS / (width.coerceAtLeast(1) * 2L)).toInt()
            .coerceIn(12000, MAX_FULL_HEIGHT)
        val content = maxOf(wv.contentHeight, reported, viewH).coerceAtMost(memoryLimit)
        if (content <= viewH + 8) {
            val b = Bitmap.createBitmap(width, viewH, Bitmap.Config.ARGB_8888)
            withContext(Dispatchers.Main) { wv.draw(Canvas(b)) }
            return b
        }

        // 逐屏滚动绘制。capturePicture 在部分 WebView/内核组合上会返回“整页高度”
        // 但只有当前视口有像素，下半部分全是空白；所以不再把它当主路径。
        // 长截图不需要透明通道，RGB_565 直接把内存减半，才能截更长的页面而不崩。
        val out = Bitmap.createBitmap(width, content, Bitmap.Config.RGB_565)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        val oldY = wv.scrollY
        val oldLayer = wv.layerType
        var softwareLayer = false
        return try {
            var y = 0
            while (y < content) {
                // window.scrollTo 对内层滚动容器无效，补一次“找最大可滚动元素”的兜底。
                val scrollJs = "(function(y){try{window.scrollTo(0,y);" +
                    "if(document.documentElement)document.documentElement.scrollTop=y;" +
                    "if(document.body)document.body.scrollTop=y;" +
                    "var best=null,bs=0,all=document.querySelectorAll('*');" +
                    "for(var i=0;i<all.length;i++){var e=all[i];try{var sh=e.scrollHeight,ch=e.clientHeight;" +
                    "if(sh>ch+8&&ch>window.innerHeight*0.35&&sh>bs){bs=sh;best=e}}catch(x){}}" +
                    "if(best&&Math.abs((window.scrollY||0)-y)>6){best.scrollTop=y}" +
                    "return JSON.stringify({y:window.scrollY||0,top:best?best.scrollTop:0})}catch(e){return '{}'}})($y)"
                withContext(Dispatchers.Main) {
                    wv.scrollTo(0, y)
                    evalAwait(wv, scrollJs)
                    wv.invalidate()
                }
                // 图片/懒加载/内层滚动需要时间重绘；120ms 太短会拿到上半屏的旧像素。
                delay(if (y == 0) 260 else 420)
                val h = minOf(viewH, content - y)
                var tile: Bitmap? = null
                // API 26+ 直接抓窗口里 WebView 的真实像素。它抓的是“屏幕上已经画出来的内容”，
                // 不会像 View.draw 那样在硬件加速 WebView 上只能拿到上半屏或整片空白。
                if (Build.VERSION.SDK_INT >= 26) tile = captureVisible(wv)
                // 滚动后首帧偶尔还会拿上一屏（尤其低端机/大页面）。发现明显的空屏时
                // 不直接把白块拼进长图，而是等页面真正重绘后再抓两次。
                if (tile != null && y > 0 && nearlyBlank(tile)) {
                    for (attempt in 0 until 2) {
                        tile?.recycle()
                        tile = null
                        withContext(Dispatchers.Main) {
                            wv.invalidate()
                            wv.postInvalidateOnAnimation()
                        }
                        delay(620)
                        val retry = captureVisible(wv)
                        tile = retry
                        if (retry != null && !nearlyBlank(retry)) break
                    }
                }
                if (tile == null) {
                    if (!softwareLayer) {
                        softwareLayer = true
                        withContext(Dispatchers.Main) {
                            try { wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null) } catch (_: Exception) { }
                        }
                    }
                    val b = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                    withContext(Dispatchers.Main) { wv.draw(Canvas(b)) }
                    tile = b
                }
                val src = tile ?: continue
                // 个别内核 scroll 后 draw 仍绘制滚动前的内容，下半屏会变成整片白。
                // 抽样判断“几乎纯白”后，再按滚动偏移平移画布重试一次。
                if (y > 0 && nearlyBlank(src)) {
                    val alt = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
                    withContext(Dispatchers.Main) {
                        val cc = Canvas(alt)
                        cc.translate(0f, -y.toFloat())
                        wv.draw(cc)
                    }
                    if (!nearlyBlank(alt)) {
                        src.recycle()
                        tile = alt
                    } else {
                        alt.recycle()
                    }
                }
                val finalTile = tile ?: continue
                val crop = android.graphics.Rect(0, 0, minOf(width, finalTile.width), minOf(h, finalTile.height))
                val dst = android.graphics.Rect(0, y, crop.right, y + crop.height())
                canvas.drawBitmap(finalTile, crop, dst, null)
                finalTile.recycle()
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

    /** 用 PixelCopy 抓 WebView 在窗口中真实可见的像素；失败返回 null 由调用方走软件绘制兜底。 */
    private suspend fun captureVisible(wv: WebView): Bitmap? = withContext(Dispatchers.Main) {
        val activity = com.qingfeng.browser.browser.MainActivityRef.get() ?: return@withContext null
        if (wv.width <= 0 || wv.height <= 0) return@withContext null
        val loc = IntArray(2)
        wv.getLocationInWindow(loc)
        val rect = android.graphics.Rect(
            loc[0].coerceAtLeast(0),
            loc[1].coerceAtLeast(0),
            (loc[0] + wv.width).coerceAtMost(activity.window.decorView.width),
            (loc[1] + wv.height).coerceAtMost(activity.window.decorView.height),
        )
        if (rect.width() <= 0 || rect.height() <= 0) return@withContext null
        val bitmap = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
        suspendCancellableCoroutine { cont ->
            try {
                PixelCopy.request(
                    activity.window,
                    rect,
                    bitmap,
                    { result ->
                        if (result == PixelCopy.SUCCESS) cont.resume(bitmap)
                        else {
                            bitmap.recycle()
                            cont.resume(null)
                        }
                    },
                    Handler(Looper.getMainLooper()),
                )
            } catch (_: Exception) {
                bitmap.recycle()
                cont.resume(null)
            }
        }
    }

    /** 抽样判断 tile 是否几乎全白；用于长截图下半屏空白时换一种绘制方式重试。 */
    private fun nearlyBlank(b: Bitmap): Boolean {
        var light = 0
        var total = 0
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val p = b.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val bl = p and 0xFF
                if (r > 246 && g > 246 && bl > 246) light++
                total++
                x += 24
            }
            y += 24
        }
        return total > 0 && light.toFloat() / total > 0.985f
    }

    /** 在主线程等待 evaluateJavascript 结果；用于长截图逐屏滚动时确认页面真的滚动了。 */
    private suspend fun evalAwait(wv: WebView, js: String): String? =
        kotlin.coroutines.suspendCoroutine<String?> { c ->
            try {
                wv.evaluateJavascript(js) { r -> c.resume(r) }
            } catch (_: Exception) {
                c.resume(null)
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
