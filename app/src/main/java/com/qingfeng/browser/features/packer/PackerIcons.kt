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
        val bg = background(color)
        val fg = foreground(icon)
        val out = HashMap<String, ByteArray>()
        ZipFile(template).use { zip ->
            for (e in zip.entries()) {
                val n = e.name
                if (n.endsWith("qf_ic_bg.png") || n.endsWith("qf_ic_fg.png") || n.endsWith("ic_launcher.png")) {
                    val bytes = when {
                        n.endsWith("qf_ic_bg.png") -> png(bg)
                        n.endsWith("qf_ic_fg.png") -> png(fg)
                        else -> png(legacy(icon, color, legacySize(n)))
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
                    val bytes = r.body?.bytes() ?: return@use null
                    if (bytes.size > 8 * 1024 * 1024) return@use null
                    ImageDecode.decode(bytes)?.let { return it }
                }
            }.getOrNull()?.let { return it }
        }
        return null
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

    private fun foreground(src: Bitmap): Bitmap {
        val size = 432
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.TRANSPARENT)
        val side = 250
        val scale = minOf(side.toFloat() / src.width, side.toFloat() / src.height)
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val dst = Rect((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
        c.drawBitmap(src, null, dst, p)
        return b
    }

    private fun legacy(src: Bitmap, color: String, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val base = parseColor(color, 0xFF2F6BFF.toInt())
        c.drawColor(base)
        val p = Paint()
        p.shader = android.graphics.LinearGradient(
            0f, 0f, 0f, size.toFloat(), adjust(base, 10), adjust(base, -14),
            android.graphics.Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
        val icon = foreground(src)
        val dst = Rect((size * 12) / 100, (size * 12) / 100, (size * 88) / 100, (size * 88) / 100)
        c.drawBitmap(icon, null, dst, Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true })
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
