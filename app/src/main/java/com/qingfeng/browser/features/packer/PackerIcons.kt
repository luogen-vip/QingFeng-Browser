package com.qingfeng.browser.features.packer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.ImageDecode
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

internal object PackerIcons {
    /** 图标抓取要快：配置页不能为了一个 favicon 等 25 秒。 */
    private val iconClient by lazy {
        com.qingfeng.browser.core.Http.client.newBuilder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }


    fun load(
        url: String,
        title: String,
        customPath: String,
        color: String,
        auto: Boolean,
    ): Bitmap? {
        val local = if (customPath.isNotBlank()) ImageDecode.decode(File(customPath)) else null
        if (!auto && local != null) return local
        if (url.startsWith("http")) {
            fetchFavicon(url)?.let { return it }
        }
        // 自动抓取失败时，配置页已经抓到的本地图标仍应作为兜底，
        // 否则明明预览里有图标，打包后却退回模板默认图/字母图。
        return local
    }

    fun letter(title: String, color: String): Bitmap {
        val size = 432
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.TRANSPARENT)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            textSize = 190f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val letter = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Q"
        val fm = p.fontMetrics
        c.drawText(letter, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, p)
        return b
    }

    /** 编辑器/记录列表里显示的首字母图标，必须和安装后桌面图标一致（带主题底色）。 */
    fun avatar(title: String, color: String): Bitmap {
        val letter = letter(title, color)
        val size = 192
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val base = parseColor(color, 0xFF2F6BFF.toInt())
        c.drawColor(base)
        val p = Paint()
        p.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, size.toFloat(), adjust(base, 10), adjust(base, -14),
            android.graphics.Shader.TileMode.CLAMP
        )
        val path = android.graphics.Path()
        val r = size * 0.22f
        path.addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, android.graphics.Path.Direction.CW)
        c.save()
        c.clipPath(path)
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        c.restore()
        val dst = Rect((size * 12) / 100, (size * 12) / 100, (size * 88) / 100, (size * 88) / 100)
        c.drawBitmap(letter, null, dst, Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true })
        letter.recycle()
        return b
    }

    fun replacements(template: File, icon: Bitmap, color: String): Map<String, ByteArray> {
        // 如果抓到的图标自带整块白底/品牌底色，就以它的底色作为自适应图标背景，
        // 并让图形全出血。这样桌面无论裁成圆形、圆角方形还是水滴形，都不会出现
        // “圆形里再套一个方形/白色圆角块”；透明 logo 才继续用主题渐变背景。
        val dominant = dominantBackground(icon)
        val bg = if (dominant != null) solidBackground(dominant) else background(color)
        val fg = foreground(icon, forceFullBleed = dominant != null)
        val legacyColor = dominant ?: parseColor(color, 0xFF2F6BFF.toInt())
        val out = HashMap<String, ByteArray>()
        ZipFile(template).use { zip ->
            for (e in zip.entries()) {
                val n = e.name
                if (n.endsWith("qf_ic_bg.png") || n.endsWith("qf_ic_fg.png") || n.endsWith("ic_launcher.png")) {
                    val bytes = when {
                        n.endsWith("qf_ic_bg.png") -> png(bg)
                        n.endsWith("qf_ic_fg.png") -> png(fg)
                        else -> png(legacy(icon, legacyColor, legacySize(n)))
                    }
                    out[n] = bytes
                }
            }
        }
        return out
    }

    private fun fetchFavicon(url: String): Bitmap? {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val base = "${uri.scheme}://${uri.host}"
        val candidates = linkedSetOf(
            "$base/apple-touch-icon.png",
            "$base/favicon.ico",
            "$base/favicon.png",
        )
        runCatching {
            val req = Request.Builder().url(url).header("User-Agent", Http.ua()).build()
            iconClient.newCall(req).execute().use { r ->
                if (r.isSuccessful) {
                    val html = r.body?.string()?.take(400_000) ?: ""
                    // 属性顺序不固定，逐条 <link> 解析 rel/href，兼容 shortcut icon、apple-touch-icon 与多 rel。
                    Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
                        val tag = m.value
                        val rel = Regex("\\b" + "rel" + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE)
                            .find(tag)?.groupValues?.let { it[1].ifBlank { it[2].ifBlank { it[3] } } }?.lowercase().orEmpty()
                        if (!(rel.contains("icon") || rel.contains("apple-touch-icon"))) return@forEach
                        val href = Regex("\\b" + "href" + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE)
                            .find(tag)?.groupValues?.let { it[1].ifBlank { it[2].ifBlank { it[3] } } }?.trim().orEmpty()
                        if (href.isNotBlank() && !href.startsWith("data:")) {
                            runCatching { candidates.add(java.net.URI(url).resolve(href).toString()) }
                        }
                    }
                }
            }
        }
        for (c in candidates) {
            runCatching {
                val req = Request.Builder().url(c).header("User-Agent", Http.ua()).build()
                iconClient.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val bytes = Http.readLimited(r.body, 8 * 1024 * 1024) ?: return@use null
                    ImageDecode.decode(bytes)?.let { return it }
                }
            }.getOrNull()?.let { return it }
        }
        return null
    }

    /** 图标自带底色时，取边缘/大面积主色作为背景，避免另套一层主题色。 */
    private fun dominantBackground(src: Bitmap): Int? {
        if (src.width < 8 || src.height < 8) return null
        val bins = HashMap<Int, Int>()
        var opaque = 0
        var samples = 0
        val stepX = (src.width / 24).coerceAtLeast(1)
        val stepY = (src.height / 24).coerceAtLeast(1)
        var y = 0
        while (y < src.height) {
            var x = 0
            while (x < src.width) {
                val c = src.getPixel(x, y)
                samples++
                if (Color.alpha(c) > 220) {
                    opaque++
                    // 量化到 5 位，避免渐变/压缩噪点把同一种底色拆成很多桶
                    val q = (Color.red(c) / 8 shl 10) or (Color.green(c) / 8 shl 5) or (Color.blue(c) / 8)
                    bins[q] = (bins[q] ?: 0) + 1
                }
                x += stepX
            }
            y += stepY
        }
        if (samples == 0 || opaque < samples * 0.55f) return null
        val best = bins.maxByOrNull { it.value } ?: return null
        if (best.value < opaque * 0.45f) return null
        val q = best.key
        val r = ((q shr 10) and 31) * 8 + 4
        val g = ((q shr 5) and 31) * 8 + 4
        val b = (q and 31) * 8 + 4
        // 用图标边缘的颜色，而不是中心 logo 的颜色；边缘和主色相差太大就放弃。
        val edges = intArrayOf(
            src.getPixel(src.width / 2, 3),
            src.getPixel(src.width / 2, src.height - 4),
            src.getPixel(3, src.height / 2),
            src.getPixel(src.width - 4, src.height / 2),
        )
        var near = 0
        for (e in edges) {
            if (Color.alpha(e) > 200 && colorDistance(e, Color.rgb(r, g, b)) < 34) near++
        }
        return if (near >= 3) Color.rgb(r, g, b) else null
    }

    private fun colorDistance(a: Int, b: Int): Int {
        val dr = Color.red(a) - Color.red(b)
        val dg = Color.green(a) - Color.green(b)
        val db = Color.blue(a) - Color.blue(b)
        return kotlin.math.abs(dr) + kotlin.math.abs(dg) + kotlin.math.abs(db)
    }

    private fun solidBackground(base: Int): Bitmap {
        val size = 432
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(base)
        return b
    }

    private fun background(color: String): Bitmap {
        val size = 432
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val base = parseColor(color, 0xFF2F6BFF.toInt())
        c.drawColor(base)
        // 轻微上浅下深的渐变，避免纯色图标显得像临时套壳
        val p = Paint()
        p.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, size.toFloat(),
            adjust(base, 10), adjust(base, -14), android.graphics.Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        return b
    }

    private fun foreground(src: Bitmap, forceFullBleed: Boolean = false): Bitmap = renderIcon(src, 432, forceFullBleed)

    /**
     * 自适应图标的前景只负责“图形”，外轮廓由系统遮罩裁切。
     * 如果抓到的 favicon 本身是方形/带不透明底，必须铺满整个前景，
     * 否则会在圆形图标里再出现一个方形；透明底的 logo 才放在安全区，
     * 用主题背景补满四周。
     */
    private fun renderIcon(src: Bitmap, size: Int, forceFullBleed: Boolean = false): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.TRANSPARENT)
        val trimmed = trimTransparent(src)
        val square = forceFullBleed || isOpaqueSquare(trimmed)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
        if (square) {
            // 全出血铺满，交给桌面圆形/方形遮罩裁切，不再多出一圈边角。
            val scale = maxOf(size.toFloat() / trimmed.width, size.toFloat() / trimmed.height)
            val w = (trimmed.width * scale).toInt().coerceAtLeast(1)
            val h = (trimmed.height * scale).toInt().coerceAtLeast(1)
            val dst = Rect((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2)
            c.drawBitmap(trimmed, null, dst, p)
        } else {
            // 透明 logo 放在自适应图标安全区内，四周由 qf_ic_bg 渐变补满。
            val side = (size * 0.64f).toInt()
            val scale = minOf(side.toFloat() / trimmed.width, side.toFloat() / trimmed.height)
            val w = (trimmed.width * scale).toInt().coerceAtLeast(1)
            val h = (trimmed.height * scale).toInt().coerceAtLeast(1)
            val dst = Rect((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2)
            c.drawBitmap(trimmed, null, dst, p)
        }
        if (trimmed !== src) trimmed.recycle()
        // 小 favicon 放大后容易糊，做一次轻量锐化；源图本身清晰时不动。
        return if (src.width < 160 || src.height < 160) sharpen(b) else b
    }

    /** 去掉四周透明留白，避免图标因为自带 padding 在桌面里显得又小又糊。 */
    private fun trimTransparent(src: Bitmap): Bitmap {
        if (src.width < 2 || src.height < 2) return src
        var minX = src.width
        var minY = src.height
        var maxX = -1
        var maxY = -1
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                if (Color.alpha(src.getPixel(x, y)) > 8) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX <= minX || maxY <= minY) return src
        if (minX == 0 && minY == 0 && maxX == src.width - 1 && maxY == src.height - 1) return src
        return Bitmap.createBitmap(src, minX, minY, maxX - minX + 1, maxY - minY + 1)
    }

    /**
     * 接近正方形且“大部分面积不透明”就视为自带方底/圆角方底，必须全出血。
     * 只看四角不够：很多 favicon 是圆角方形，四角透明但主体是整块底色，
     * 旧逻辑会把它当透明 logo 缩小放到安全区，桌面圆形图标里就会再套一个方形。
     */
    private fun isOpaqueSquare(src: Bitmap): Boolean {
        if (src.width < 5 || src.height < 5) return false
        val ratio = src.width.toFloat() / src.height
        if (ratio < 0.84f || ratio > 1.19f) return false
        var opaque = 0
        var total = 0
        val stepX = (src.width / 16).coerceAtLeast(1)
        val stepY = (src.height / 16).coerceAtLeast(1)
        var y = stepY / 2
        while (y < src.height) {
            var x = stepX / 2
            while (x < src.width) {
                if (Color.alpha(src.getPixel(x, y)) > 180) opaque++
                total++
                x += stepX
            }
            y += stepY
        }
        val coverage = if (total == 0) 0f else opaque.toFloat() / total
        val corners = arrayOf(
            intArrayOf(2, 2),
            intArrayOf(src.width - 3, 2),
            intArrayOf(2, src.height - 3),
            intArrayOf(src.width - 3, src.height - 3),
        )
        var cornerOpaque = 0
        for (p in corners) if (Color.alpha(src.getPixel(p[0], p[1])) > 200) cornerOpaque++
        return cornerOpaque >= 3 || coverage >= 0.62f
    }

    /** 轻量 3x3 锐化，改善小尺寸 favicon 放大后的糊感，不改变透明边缘。 */
    private fun sharpen(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w < 3 || h < 3) return src
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val inp = IntArray(w * h)
        val dst = IntArray(w * h)
        src.getPixels(inp, 0, w, 0, 0, w, h)
        val amount = 0.42f
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val c = inp[i]
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) {
                    dst[i] = c
                    continue
                }
                val up = inp[i - w]
                val down = inp[i + w]
                val left = inp[i - 1]
                val right = inp[i + 1]
                fun channel(shift: Int): Int {
                    val v = ((c shr shift) and 0xFF) * (1f + 4f * amount) -
                        ((up shr shift) and 0xFF) * amount -
                        ((down shr shift) and 0xFF) * amount -
                        ((left shr shift) and 0xFF) * amount -
                        ((right shr shift) and 0xFF) * amount
                    return v.toInt().coerceIn(0, 255)
                }
                dst[i] = (Color.alpha(c) shl 24) or (channel(16) shl 16) or
                    (channel(8) shl 8) or channel(0)
            }
        }
        out.setPixels(dst, 0, w, 0, 0, w, h)
        src.recycle()
        return out
    }

    private fun legacy(src: Bitmap, base: Int, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(base)
        val p = Paint()
        p.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, size.toFloat(), adjust(base, 10), adjust(base, -14),
            android.graphics.Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        val icon = renderIcon(src, size, forceFullBleed = dominantBackground(src) != null)
        // renderIcon 已经处理了“方底全出血 / 透明 logo 安全区”，这里再套 12%~88%
        // 会把透明 logo 缩成更小一圈，看起来像网页快捷方式而不是 App 图标。
        c.drawBitmap(icon, 0f, 0f, null)
        icon.recycle()
        // 圆角蒙版，生成真正像桌面图标的 PNG
        val rounded = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val rc = Canvas(rounded)
        val path = android.graphics.Path()
        val r = size * 0.22f
        path.addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, android.graphics.Path.Direction.CW)
        rc.drawColor(Color.TRANSPARENT)
        rc.save()
        rc.clipPath(path)
        rc.drawBitmap(b, 0f, 0f, null)
        rc.restore()
        b.recycle()
        return rounded
    }

    private fun legacySize(name: String): Int = when {
        name.contains("xxxhdpi") -> 192
        name.contains("xxhdpi") -> 144
        name.contains("xhdpi") -> 96
        name.contains("hdpi") -> 72
        else -> 48
    }

    private fun png(b: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private fun parseColor(s: String, def: Int): Int =
        runCatching { Color.parseColor(s) }.getOrDefault(def)

    private fun adjust(color: Int, delta: Int): Int {
        fun part(v: Int) = (v + delta).coerceIn(0, 255)
        return Color.argb(255, part(Color.red(color)), part(Color.green(color)), part(Color.blue(color)))
    }
}
