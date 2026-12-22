package com.qingfeng.browser.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 统一图片解码。BitmapFactory 不认 ICO/CUR，这里补上 ICO 容器解析
 * （内嵌 PNG 或 BMP/DIB 位图），其余格式交给 BitmapFactory。
 */
object ImageDecode {
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val ICO = byteArrayOf(0x00, 0x00, 0x01, 0x00)
    private val CUR = byteArrayOf(0x00, 0x00, 0x02, 0x00)

    fun isIco(bytes: ByteArray): Boolean =
        bytes.size >= 4 && (bytes.startsWith(ICO) || bytes.startsWith(CUR))

    fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        if (isIco(bytes)) return decodeIco(bytes) ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { return it }
        // 一些站点把 SVG 当图片返回，BitmapFactory 解不了，交给预览层用 WebView 渲染。
        return null
    }

    fun decode(file: File): Bitmap? = try {
        decode(file.readBytes())
    } catch (_: Exception) {
        null
    }

    fun mimeOf(bytes: ByteArray, fallback: String = ""): String {
        if (bytes.size >= 12) {
            if (bytes.startsWith(PNG)) return "image/png"
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return "image/jpeg"
            if (bytes.startsWith("GIF8".toByteArray())) return "image/gif"
            if (bytes.size >= 12 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WEBP") return "image/webp"
            if (bytes.startsWith("BM".toByteArray())) return "image/bmp"
            if (bytes.startsWith(byteArrayOf(0x49, 0x49, 0x2A, 0x00)) || bytes.startsWith(byteArrayOf(0x4D, 0x4D, 0x00, 0x2A))) return "image/tiff"
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0x0A.toByte()) return "image/jxl"
            if (bytes.size >= 12 && String(bytes, 4, 4) == "JXL ") return "image/jxl"
            if (isIco(bytes)) return "image/x-icon"
            val head = String(bytes, 0, minOf(256, bytes.size)).trimStart()
            if (head.startsWith("<svg") || (head.startsWith("<?xml") && head.contains("<svg"))) return "image/svg+xml"
            if (bytes.size >= 12 && String(bytes, 4, 4) == "ftyp") {
                val brand = String(bytes, 8, 4)
                if (brand == "avif" || brand == "avis") return "image/avif"
                if (brand == "heic" || brand == "heix" || brand == "mif1" || brand == "msf1") return "image/heic"
            }
        }
        return fallback
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        for (i in prefix.indices) if (this[i] != prefix[i]) return false
        return true
    }

    private fun decodeIco(bytes: ByteArray): Bitmap? {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.getShort(4).toInt() and 0xFFFF
        if (count <= 0 || count > 512) return null
        data class Entry(val area: Int, val w: Int, val h: Int, val off: Int, val size: Int)
        val entries = ArrayList<Entry>()
        for (i in 0 until count) {
            val p = 6 + i * 16
            if (p + 16 > bytes.size) break
            val w = bytes[p].toInt() and 0xFF
            val h = bytes[p + 1].toInt() and 0xFF
            val size = buf.getInt(p + 8)
            val off = buf.getInt(p + 12)
            if (size <= 0 || off < 0 || off + size > bytes.size) continue
            val ew = if (w == 0) 256 else w
            val eh = if (h == 0) 256 else h
            entries.add(Entry(ew * eh, ew, eh, off, size))
        }
        // 不再只赌“面积最大的那一张”：部分站点的大尺寸条目是损坏的 PNG/非常规 DIB，
        // 逐个尝试并按面积从大到小回退，能救回很多只坏了最大条目的 favicon。
        for (e in entries.sortedByDescending { it.area }) {
            val data = bytes.copyOfRange(e.off, minOf(bytes.size, e.off + e.size))
            val bmp = try {
                if (data.size >= 8 && data.startsWith(PNG)) {
                    BitmapFactory.decodeByteArray(data, 0, data.size) ?: decodeDib(data, e.w, e.h)
                } else {
                    decodeDib(data, e.w, e.h)
                }
            } catch (_: Exception) {
                null
            }
            if (bmp != null) return bmp
        }
        // 某些 ICO 外壳不规范，但整个文件仍能被 BitmapFactory 直接识别。
        return try { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) } catch (_: Exception) { null }
    }

    private fun decodeDib(data: ByteArray, expectW: Int, expectH: Int): Bitmap? {
        if (data.size < 40) return null
        val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val header = b.getInt(0)
        if (header < 40) return null
        val w = b.getInt(4)
        val hRaw = b.getInt(8)
        val hAbs = kotlin.math.abs(hRaw)
        val bpp = b.getShort(14).toInt() and 0xFFFF
        if (w <= 0 || hAbs <= 0 || w > 1024 || hAbs > 2048) return null
        if (bpp != 1 && bpp != 4 && bpp != 8 && bpp != 24 && bpp != 32) return null
        var paletteSize = 0
        if (bpp <= 8) paletteSize = if (header >= 40) b.getInt(32).let { if (it <= 0) (1 shl bpp) else it.coerceAtMost(1 shl bpp) } else (1 shl bpp)
        val paletteOff = header
        val pixelOff = paletteOff + paletteSize * 4
        val stride = ((w * bpp + 31) / 32) * 4
        // 标准 ICO 的 DIB 高度包含 XOR 图 + AND 掩码；少数生成器写成不翻倍的高度。
        // 先按完整高度判断能否容纳，不能再按一半高度，避免那类文件直接解码失败。
        val h = if (hAbs % 2 == 0 && pixelOff + stride * hAbs > data.size) hAbs / 2 else hAbs
        if (pixelOff + stride * h > data.size) return null
        val out = IntArray(w * h)
        val palette = IntArray(if (bpp <= 8) paletteSize else 0)
        for (i in palette.indices) {
            val p = paletteOff + i * 4
            if (p + 3 >= data.size) break
            val bl = data[p].toInt() and 0xFF
            val g = data[p + 1].toInt() and 0xFF
            val r = data[p + 2].toInt() and 0xFF
            palette[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
        val topDown = hRaw < 0
        for (y in 0 until h) {
            val srcY = if (topDown) y else h - 1 - y
            val row = pixelOff + srcY * stride
            for (x in 0 until w) {
                val idx = y * w + x
                val color: Int = when (bpp) {
                    32 -> {
                        val p = row + x * 4
                        val bl = data[p].toInt() and 0xFF
                        val g = data[p + 1].toInt() and 0xFF
                        val r = data[p + 2].toInt() and 0xFF
                        val a = data[p + 3].toInt() and 0xFF
                        (a shl 24) or (r shl 16) or (g shl 8) or bl
                    }
                    24 -> {
                        val p = row + x * 3
                        val bl = data[p].toInt() and 0xFF
                        val g = data[p + 1].toInt() and 0xFF
                        val r = data[p + 2].toInt() and 0xFF
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                    }
                    8 -> palette.getOrElse(data[row + x].toInt() and 0xFF) { 0xFF000000.toInt() }
                    4 -> {
                        val v = data[row + x / 2].toInt() and 0xFF
                        val i = if (x % 2 == 0) (v shr 4) and 0xF else v and 0xF
                        palette.getOrElse(i) { 0xFF000000.toInt() }
                    }
                    else -> {
                        val v = data[row + x / 8].toInt() and 0xFF
                        val i = (v shr (7 - x % 8)) and 1
                        palette.getOrElse(i) { 0xFF000000.toInt() }
                    }
                }
                out[idx] = color
            }
        }
        // 某些 32bpp ICO 的 alpha 全为 0，此时按不透明处理，避免整张图透明。
        if (bpp == 32 && out.none { (it ushr 24) != 0 }) {
            for (i in out.indices) out[i] = out[i] or (0xFF shl 24)
        }
        return try {
            Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        } catch (_: Exception) {
            null
        }
    }
}
