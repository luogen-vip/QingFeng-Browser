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
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import java.io.File
import java.io.FileOutputStream

/** 网页截图：可视区域 / 整页长截图。长截图按视口逐段 draw 后拼接，限制最大高度防止 OOM。 */
object PageCapture {
    // 12000px 对现在的信息流页面远远不够，用户会看到“下半有内容但还没截完”。
    // 提高到 30000px，同时按总像素预算限制，宽度越大允许的高度越低，避免 OOM。
    private const val MAX_FULL_HEIGHT = 60000
    // RGB_565 每像素 2 字节；160MB 预算约为 720px 宽 11 万像素高、1080px 宽 7.4 万像素高。
    // 超过预算时仍会裁断，避免直接 OOM；普通信息流页面足够截完整。
    private const val MAX_FULL_BYTES = 160_000_000L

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
                    // GeckoView 是 WebView 的子 View，父 WebView.onDraw 被刻意空实现，
                    // 直接 wv.draw 只会得到空白。可见区域必须抓窗口中真实像素。
                    if (wv is GeckoWebView) {
                        captureVisible(wv) ?: run {
                            val b = Bitmap.createBitmap(width, viewH, Bitmap.Config.ARGB_8888)
                            wv.draw(Canvas(b))
                            b
                        }
                    } else {
                        val b = Bitmap.createBitmap(width, viewH, Bitmap.Config.ARGB_8888)
                        wv.draw(Canvas(b))
                        b
                    }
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
        // WebView 的 width/height 是物理像素，而 evaluateJavascript 里的 scrollHeight、
        // window.innerHeight 是 CSS 像素。旧实现把两者直接相加/步进，density=2.75 的
        // 手机上每屏只截到约 1/3，长截图中间会大段丢失。这里统一换算成 CSS 坐标，
        // 输出位图仍用物理像素，保证清晰度但不跳屏。
        val metrics = captureMetrics(wv)
        val cssW = metrics?.optDouble("w", 0.0) ?: 0.0
        val innerH = metrics?.optDouble("h", 0.0) ?: 0.0
        val pxPerCss = if (cssW > 1.0) (width.toDouble() / cssW).coerceIn(0.25, 4.0) else 1.0
        val cssViewH = if (innerH > 1.0) innerH else (viewH / pxPerCss).coerceAtLeast(1.0)
        val maxOutPx = (MAX_FULL_BYTES / (width.coerceAtLeast(1) * 2L)).toInt()
            .coerceIn(12000, MAX_FULL_HEIGHT)
        val maxCss = (maxOutPx / pxPerCss).toInt().coerceAtLeast(12000)
        val reported = evalHeight(wv)
        val startScroll = scrollSnapshot(wv)
        var contentCss = maxOf(reported.toDouble(), cssViewH).coerceAtMost(maxCss.toDouble())
        if (contentCss <= cssViewH + 8) {
            if (wv is GeckoWebView) {
                captureVisible(wv)?.let { return it }
            }
            val b = Bitmap.createBitmap(width, viewH, Bitmap.Config.ARGB_8888)
            withContext(Dispatchers.Main) { wv.draw(Canvas(b)) }
            return b
        }

        var outH = ((contentCss + cssViewH * 2) * pxPerCss).toInt()
            .coerceAtMost(maxOutPx)
            .coerceAtLeast((viewH * 2).coerceAtMost(maxOutPx))
        var out = Bitmap.createBitmap(width, outH, Bitmap.Config.RGB_565)
        var canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.WHITE)
        val oldLayer = wv.layerType
        var softwareLayer = false
        var reachedBottomProbe = 0
        return try {
            var cssY = 0.0
            var drawnPx = 0
            while (cssY < contentCss && outH > 0) {
                val scrollState = scrollTo(wv, cssY)
                delay(if (cssY == 0.0) 260 else 400)
                // 页面到最底部后 scrollTo 会被钳制；用真实滚动位置拼图，否则最后一屏
                // 会按“请求的位置”画，和实际内容错位，表现为底部重复/缺一截。
                val actualCss = (scrollState?.optDouble("top", cssY) ?: cssY).coerceAtLeast(0.0)
                val cssPart = minOf(cssViewH, contentCss - actualCss).coerceAtLeast(1.0)
                val pxPart = (cssPart * pxPerCss).roundToInt().coerceAtLeast(1)
                val dstY = (actualCss * pxPerCss).roundToInt()
                var tile: Bitmap? = null
                if (Build.VERSION.SDK_INT >= 26) tile = captureVisible(wv)
                if (tile != null && cssY > 0 && nearlyBlank(tile)) {
                    for (attempt in 0 until 2) {
                        tile?.recycle()
                        tile = null
                        withContext(Dispatchers.Main) {
                            wv.invalidate()
                            wv.postInvalidateOnAnimation()
                        }
                        delay(560)
                        val retry = captureVisible(wv)
                        tile = retry
                        if (retry != null && !nearlyBlank(retry)) break
                    }
                }
                if (tile != null && cssY > 0 && nearlyBlank(tile)) {
                    tile.recycle()
                    tile = null
                }
                if (tile == null) {
                    if (!softwareLayer) {
                        softwareLayer = true
                        withContext(Dispatchers.Main) {
                            try { wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null) } catch (_: Exception) { }
                        }
                    }
                    val fallback = if (wv is GeckoWebView) captureVisible(wv) else null
                    val b = fallback ?: Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                    if (fallback == null) withContext(Dispatchers.Main) { wv.draw(Canvas(b)) }
                    tile = b
                }
                val finalTile = tile ?: break
                // 动态长页面：先扩容，再拼接，避免底部懒加载内容被截掉。
                val needed = dstY + minOf(pxPart, finalTile.height)
                if (needed > out.height) {
                    val biggerH = minOf(maxOutPx, maxOf(needed + viewH, (out.height * 1.5f).toInt()))
                    if (biggerH <= out.height) {
                        finalTile.recycle()
                        break
                    }
                    val bigger = Bitmap.createBitmap(width, biggerH, Bitmap.Config.RGB_565)
                    Canvas(bigger).drawBitmap(out, 0f, 0f, null)
                    out.recycle()
                    out = bigger
                    outH = biggerH
                    canvas = Canvas(out)
                    canvas.drawColor(android.graphics.Color.WHITE)
                }
                val cropH = minOf(pxPart, finalTile.height, out.height - dstY)
                if (cropH <= 0) {
                    finalTile.recycle()
                    break
                }
                val crop = android.graphics.Rect(0, 0, minOf(width, finalTile.width), cropH)
                val dst = android.graphics.Rect(0, dstY, crop.right, dstY + cropH)
                canvas.drawBitmap(finalTile, crop, dst, null)
                finalTile.recycle()
                drawnPx = dstY + cropH
                cssY += cssPart
                if (cssY >= contentCss - 4) {
                    // 到页尾后再探测一次真实高度；无限信息流/懒加载会在这里继续追加。
                    val nextCss = evalHeight(wv)
                    if (nextCss > contentCss + 8 && contentCss < maxCss) {
                        contentCss = minOf(maxCss.toDouble(), nextCss + cssViewH)
                        reachedBottomProbe = 0
                        continue
                    }
                    reachedBottomProbe++
                    if (reachedBottomProbe >= 2) {
                        val atBottom = (scrollState?.optDouble("top", 0.0) ?: 0.0).toInt()
                        val maxTop = (scrollState?.optDouble("max", 0.0) ?: 0.0).toInt()
                        if (atBottom >= maxTop - 2 || drawnPx >= maxOutPx - 2) break
                    }
                }
            }
            val actualH = drawnPx.coerceIn(1, out.height)
            if (actualH < out.height) {
                val cropped = Bitmap.createBitmap(out, 0, 0, width, actualH)
                out.recycle()
                out = cropped
            }
            out
        } catch (_: Exception) {
            out.recycle()
            null
        } catch (_: OutOfMemoryError) {
            out.recycle()
            null
        } finally {
            val startWin = startScroll?.optDouble("win", 0.0) ?: 0.0
            val startInner = startScroll?.optDouble("inner", 0.0) ?: 0.0
            withContext(Dispatchers.Main) {
                try {
                    wv.evaluateJavascript("(function(){try{window.scrollTo(0,$startWin);" +
                        "var t=window.__qfScrollTarget;if(t)t.scrollTop=$startInner;}catch(e){}})()", null)
                } catch (_: Exception) { }
                try { wv.setLayerType(oldLayer, null) } catch (_: Exception) { }
            }
        }
    }

    private suspend fun captureMetrics(wv: WebView): JSONObject? {
        val js = "(function(){try{return JSON.stringify({w:window.innerWidth||0,h:window.innerHeight||0});}catch(e){return '{}'}})()"
        return runCatching {
            val raw = withContext(Dispatchers.Main) { evalAwait(wv, js) } ?: return null
            val v = JSONTokener(raw).nextValue()
            when (v) {
                is JSONObject -> v
                is String -> JSONObject(v)
                else -> null
            }
        }.getOrNull()
    }

    private suspend fun scrollSnapshot(wv: WebView): JSONObject? {
        val js = "(function(){var t=window.__qfCapTarget;return JSON.stringify({" +
            "win:window.scrollY||0,inner:t?t.scrollTop:0});})()"
        return runCatching {
            val raw = withContext(Dispatchers.Main) { evalAwait(wv, js) } ?: return runCatching { null }.getOrNull()
            (JSONTokener(raw).nextValue() as? String)?.let { JSONObject(it) }
        }.getOrNull()
    }

    private suspend fun evalHeight(wv: WebView): Int {
        val js = "(function(){try{var d=document.documentElement,b=document.body;" +
            "var m=Math.max(d?d.scrollHeight:0,d?d.offsetHeight:0,b?b.scrollHeight:0,b?b.offsetHeight:0,window.innerHeight||0);" +
            "var t=window.__qfCapTarget;" +
            "if((typeof window.__qfCapDone==='undefined')||(t&&(!t.isConnected||t.scrollHeight<=t.clientHeight+8))){" +
            "var bs=0,all=document.querySelectorAll('*');t=null;" +
            "for(var i=0;i<all.length;i++){var e=all[i];try{var sh=e.scrollHeight,ch=e.clientHeight;" +
            "if(sh>ch+8&&ch>window.innerHeight*0.25&&sh>bs){bs=sh;t=e}}catch(x){}}window.__qfCapTarget=t;window.__qfCapDone=1;}" +
            "if(t&&t.scrollHeight>m)m=t.scrollHeight;return m;}catch(e){return 0}})()"
        return decodeInt(withContext(Dispatchers.Main) { evalAwait(wv, js) }) ?: 0
    }

    /** 滚动到 y，并返回窗口/内层容器真实滚动位置与最大滚动量。 */
    private suspend fun scrollTo(wv: WebView, y: Double): JSONObject? {
        val js = "(function(y){try{" +
            "window.scrollTo(0,y);" +
            "if(document.documentElement)document.documentElement.scrollTop=y;" +
            "if(document.body)document.body.scrollTop=y;" +
            "var best=window.__qfCapTarget;" +
            "if((typeof window.__qfCapDone==='undefined')||(best&&(!best.isConnected||best.scrollHeight<=best.clientHeight+8))){" +
            "var bs=0,all=document.querySelectorAll('*');best=null;" +
            "for(var i=0;i<all.length;i++){var e=all[i];try{var sh=e.scrollHeight,ch=e.clientHeight;" +
            "if(sh>ch+8&&ch>window.innerHeight*0.25&&sh>bs){bs=sh;best=e}}catch(x){}}" +
            "window.__qfCapTarget=best;window.__qfCapDone=1;}" +
            "if(best)best.scrollTop=y;" +
            "var top=best?best.scrollTop:(window.scrollY||0);" +
            "var max=best?Math.max(0,best.scrollHeight-best.clientHeight):Math.max(0,(document.documentElement?document.documentElement.scrollHeight:0)-(window.innerHeight||0));" +
            "return JSON.stringify({y:window.scrollY||0,top:top,max:max});}catch(e){return '{}'}})($y)"
        val raw = withContext(Dispatchers.Main) {
            evalAwait(wv, js)
        } ?: return null
        return runCatching {
            val v = JSONTokener(raw).nextValue()
            when (v) {
                is JSONObject -> v
                is String -> JSONObject(v)
                else -> null
            }
        }.getOrNull()
    }

    private fun decodeInt(raw: String?): Int? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            when (val v = JSONTokener(raw).nextValue()) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            }
        }.getOrNull()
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
        var first = Int.MIN_VALUE
        var same = true
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val p = b.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val bl = p and 0xFF
                if (r > 246 && g > 246 && bl > 246) light++
                if (first == Int.MIN_VALUE) first = p else if (p != first) same = false
                total++
                x += 24
            }
            y += 24
        }
        // 全白、全黑、全透明或整屏同色都视为“没画出来”；深色页面空白也能被识别。
        return total > 0 && (light.toFloat() / total > 0.985f || same)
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
        if (w <= 0 || h <= 0) null else if (wv is GeckoWebView) {
            // 没有窗口 Activity 时无法 PixelCopy；返回 null 让调用方走 snapshotStable。
            null
        } else {
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            wv.draw(Canvas(b))
            b
        }
    } catch (_: Exception) { null }

    /**
     * 标签预览用：抓“当前屏幕可见区域”，不把整页画进一张高图。
     *
     * 旧实现按 contentHeight 建一张很高的 Bitmap 再 draw。WebView 的硬件层只会把
     * 当前可视区画到这张高图里，页面一滚动，Bitmap 顶部就空出来；越往下滚空白越大，
     * 最后整张全白。这里直接建一张和 WebView 可视区一样大的 Bitmap，画出来的就是
     * 用户当前看到的这一屏，不做任何 scrollTo，所以预览位置与实际页面完全一致。
     * 先切软件层并等一帧，避免硬件层还没刷新时 draw 到空帧。
     * 只在主线程调用。
     */
    suspend fun snapshotStable(wv: WebView): Bitmap? {
        val w = wv.width
        val h = wv.height
        if (w <= 0 || h <= 0) return null
        if (wv is GeckoWebView) {
            captureVisible(wv)?.let { return it }
        }
        var oldLayer = -1
        return try {
            oldLayer = wv.layerType
            wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
            wv.invalidate()
            delay(60)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(b)
            canvas.drawColor(android.graphics.Color.WHITE)
            wv.draw(canvas)
            if (!nearlyBlank(b)) b else { b.recycle(); null }
        } catch (_: Exception) {
            null
        } finally {
            if (oldLayer >= 0) {
                try { wv.setLayerType(oldLayer, null) } catch (_: Exception) { }
            }
        }
    }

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
