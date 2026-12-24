package com.qingfeng.browser.features.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/** 图片预览：双指缩放、拖动、双击在“适应屏幕 / 2.5 倍”间切换；大图按区域采样解码 */
@Composable
fun ImagePreview(
    path: String,
    onLongPress: (() -> Unit)? = null,
    onSwipeLeft: (() -> Unit)? = null,
    onSwipeRight: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        var decoder by remember { mutableStateOf<BitmapRegionDecoder?>(null) }
        var whole by remember { mutableStateOf<Bitmap?>(null) }
        var imgW by remember { mutableStateOf(0) }
        var imgH by remember { mutableStateOf(0) }
        var failed by remember { mutableStateOf(false) }
        var webFallback by remember { mutableStateOf(false) }
        var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
        LaunchedEffect(path) {
            val r: Triple<BitmapRegionDecoder?, Int, Int>? = withContext(Dispatchers.IO) {
                try {
                    val f = File(path)
                    if (!f.exists() || f.length() == 0L) return@withContext null
                    val ico = f.inputStream().use { input ->
                        val head = ByteArray(4)
                        if (input.read(head) != 4) false else com.qingfeng.browser.core.ImageDecode.isIco(head)
                    }
                    if (!ico) {
                        val d = BitmapRegionDecoder.newInstance(path, false)
                        if (d != null) return@withContext Triple(d, d.width, d.height)
                    }
                    val b = com.qingfeng.browser.core.ImageDecode.decode(f) ?: return@withContext null
                    Triple<BitmapRegionDecoder?, Int, Int>(null, b.width, b.height)
                } catch (_: Exception) {
                    try {
                        val b = com.qingfeng.browser.core.ImageDecode.decode(File(path)) ?: return@withContext null
                        Triple<BitmapRegionDecoder?, Int, Int>(null, b.width, b.height)
                    } catch (_: Exception) { null }
                }
            }
            if (r == null) { failed = true; webFallback = true }
            else {
                if (r.first != null) {
                    decoder = r.first; imgW = r.second; imgH = r.third
                } else {
                    whole = withContext(Dispatchers.IO) { com.qingfeng.browser.core.ImageDecode.decode(File(path)) }
                    if (whole == null) { failed = true; webFallback = true } else { imgW = whole!!.width; imgH = whole!!.height }
                }
            }
        }
        DisposableEffect(Unit) {
            onDispose {
                decoder?.recycle()
                whole?.recycle()
                webView?.destroy()
                webView = null
            }
        }

        var scale by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        var cw by remember { mutableStateOf(1f) }
        var ch by remember { mutableStateOf(1f) }
        val fit = if (imgW > 0) minOf(cw / imgW, ch / imgH) else 1f
        val k = fit * scale

        // 关键：拖动/缩放时必须用“手势中的新倍率”算边界。
        // 原实现闭包捕获的是进入手势那一刻的 k，放大后仍按适应屏幕的尺寸夹紧，
        // 纵向可移动范围恒为 0，所以放大后只能看中间，不能上下拖。
        fun clampPan(p: Offset, atScale: Float = scale): Offset {
            val kk = fit * atScale
            val mx = max(0f, (imgW * kk - cw) / 2f)
            val my = max(0f, (imgH * kk - ch) / 2f)
            return Offset(p.x.coerceIn(-mx, mx), p.y.coerceIn(-my, my))
        }
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { cw = it.width.toFloat(); ch = it.height.toFloat() }
                .pointerInput(imgW, imgH, cw, ch) {
                    detectTapGestures(onLongPress = { if (onLongPress != null) onLongPress() }, onDoubleTap = { t ->
                        if (imgW == 0) return@detectTapGestures
                        if (scale > 1.01f) {
                            scale = 1f; pan = Offset.Zero
                        } else {
                            val oldK = k
                            val cx = (cw - imgW * oldK) / 2f
                            val cy = (ch - imgH * oldK) / 2f
                            val px = (t.x - cx - pan.x) / oldK
                            val py = (t.y - cy - pan.y) / oldK
                            val newK = fit * 2.5f
                            val ncx = (cw - imgW * newK) / 2f
                            val ncy = (ch - imgH * newK) / 2f
                            scale = 2.5f
                            pan = clampPan(Offset(t.x - ncx - px * newK, t.y - ncy - py * newK), 2.5f)
                        }
                    })
                }
                .pointerInput(imgW, imgH, cw, ch, onSwipeLeft, onSwipeRight) {
                    var swipeX = 0f
                    detectTransformGestures { centroid, p, z, _ ->
                        if (imgW == 0) return@detectTransformGestures
                        // 适应屏幕时，单指左右滑切换上一张/下一张；放大后才用于拖动图片。
                        if (scale <= 1.01f && kotlin.math.abs(p.x) > kotlin.math.abs(p.y)) {
                            swipeX += p.x
                            // 手势方向必须和图片画廊的“左滑下一张、右滑上一张”一致：
                            // 手指向右拖是上一张，向左拖是下一张，不能反着调。
                            if (swipeX > 70f) {
                                swipeX = 0f
                                onSwipeRight?.invoke()
                            } else if (swipeX < -70f) {
                                swipeX = 0f
                                onSwipeLeft?.invoke()
                            }
                            return@detectTransformGestures
                        }
                        swipeX = 0f
                        val oldK = fit * scale
                        val newScale = (scale * z).coerceIn(1f, 8f)
                        val newK = fit * newScale
                        // 以双指中心缩放，同时允许任意方向拖动；单指 z=1 时就是纯平移。
                        val focus = centroid - Offset(cw / 2f, ch / 2f)
                        scale = newScale
                        pan = clampPan(focus + (pan - focus) * (newK / oldK.coerceAtLeast(0.0001f)) + p, newScale)
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                // 棋盘格不能只用浅灰：浅灰图片/白底截图会和背景融成一片。
                // 改用深灰 + 中灰，并在图片实际显示区域画一圈亮边框，透明图也能看清边界。
                drawRect(Color(0xFF24272D))
                val cell = 22f
                var yy = 0f
                var row = 0
                while (yy < size.height) {
                    var xx = if (row % 2 == 0) 0f else cell
                    var col = if (row % 2 == 0) 0 else 1
                    while (xx < size.width) {
                        if (col % 2 == 0) {
                            drawRect(Color(0xFF3A3F47), topLeft = Offset(xx, yy), size = androidx.compose.ui.geometry.Size(cell, cell))
                        }
                        xx += cell
                        col++
                    }
                    yy += cell
                    row++
                }
                val b = whole
                if (b != null && !b.isRecycled) {
                    val left = (size.width - imgW * k) / 2f + pan.x
                    val top = (size.height - imgH * k) / 2f + pan.y
                    val w = (imgW * k).roundToInt()
                    val h = (imgH * k).roundToInt()
                    drawImage(b.asImageBitmap(), dstOffset = IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize(w, h))
                    drawRect(Color(0xFFB7C0CA), topLeft = Offset(left, top), size = androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()), style = Stroke(1.2f))
                    return@Canvas
                }
                val d = decoder ?: return@Canvas
                if (imgW == 0 || k <= 0f) return@Canvas
                val ox = (size.width - imgW * k) / 2f + pan.x
                val oy = (size.height - imgH * k) / 2f + pan.y
                val vx0 = (-ox / k).toInt().coerceIn(0, max(0, imgW - 1))
                val vy0 = (-oy / k).toInt().coerceIn(0, max(0, imgH - 1))
                val vx1 = ((size.width - ox) / k).roundToInt().coerceIn(vx0 + 1, imgW)
                val vy1 = ((size.height - oy) / k).roundToInt().coerceIn(vy0 + 1, imgH)
                var sample = 1
                while ((vx1 - vx0) / (sample * 2) >= size.width / 2 && (vy1 - vy0) / (sample * 2) >= size.height / 2) sample *= 2
                val rect = Rect(vx0, vy0, vx1, vy1)
                val bmp = try {
                    d.decodeRegion(rect, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
                } catch (_: Exception) {
                    null
                } ?: return@Canvas
                val left = (rect.left * k + ox).roundToInt()
                val top = (rect.top * k + oy).roundToInt()
                val w = (rect.width() * k).roundToInt() + 1
                val h = (rect.height() * k).roundToInt() + 1
                drawIntoCanvas { cv ->
                    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                    cv.nativeCanvas.drawBitmap(bmp, null, android.graphics.RectF(left.toFloat(), top.toFloat(), (left + w).toFloat(), (top + h).toFloat()), paint)
                }
                drawRect(Color(0xFFB7C0CA), topLeft = Offset(left.toFloat(), top.toFloat()), size = androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()), style = Stroke(1.2f))
                bmp.recycle()
            }
        }
        if (failed) {
            if (webFallback) {
                // SVG、AVIF 等 BitmapFactory 不支持的格式交给 WebView 渲染，保证“能打开就能预览”。
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        android.webkit.WebView(ctx).apply {
                            webView = this
                            settings.javaScriptEnabled = false
                            settings.allowFileAccess = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            setBackgroundColor(android.graphics.Color.WHITE)
                            try { loadUrl(File(path).toURI().toString()) } catch (_: Exception) { }
                        }
                    },
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    com.qingfeng.browser.ui.QText(com.qingfeng.browser.core.L("无法预览此图片"), color = Color.White)
                }
            }
        }
    }
}
