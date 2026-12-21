package com.qingfeng.browser.features.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qingfeng.browser.ui.Icon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val imageExts = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "avif", "svg", "ico")
private val videoExts = setOf("mp4", "mkv", "m4v", "avi", "mov", "wmv", "flv", "webm", "3gp", "ts", "mpg", "mpeg")
private val audioExts = setOf("mp3", "flac", "m4a", "aac", "ogg", "wav", "wma", "amr", "aiff", "opus")
private val textExts = setOf(
    "txt", "md", "log", "json", "xml", "rtf", "html", "htm", "mhtml", "mht", "css", "js", "ts", "java", "kt",
    "py", "c", "h", "cpp", "hpp", "sh", "yaml", "yml", "toml", "ini", "conf", "csv", "sql", "bat",
)
private val apkExts = setOf("apk")
private val pdfExts = setOf("pdf")
private val docExts = setOf("doc", "docx")
private val xlsExts = setOf("xls", "xlsx")
private val pptExts = setOf("ppt", "pptx")
private val zipExts = setOf("zip", "rar", "7z", "tar", "gz")
private val htmlExts = setOf("html", "htm", "mhtml", "mht")

private fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase()

/** 文件类型图标名（Icons 键） */
fun iconFor(fileName: String): String {
    val e = extOf(fileName)
    return when {
        e in imageExts -> "image"
        e in videoExts -> "video"
        e in audioExts -> "music"
        e in apkExts -> "apk"
        e in pdfExts -> "pdf"
        e in docExts -> "doc"
        e in xlsExts -> "xls"
        e in pptExts -> "ppt"
        e in zipExts -> "zip"
        e in htmlExts -> "html"
        e in textExts -> "file_text"
        else -> "file"
    }
}

/** 每种类型的底色 */
fun categoryColor(icon: String): Color = when (icon) {
    "image" -> Color(0xFF3B82F6)
    "video" -> Color(0xFF8B5CF6)
    "music" -> Color(0xFFEC4899)
    "apk" -> Color(0xFF22A06B)
    "pdf" -> Color(0xFFE5484D)
    "doc" -> Color(0xFF2F6BFF)
    "xls" -> Color(0xFF16A34A)
    "ppt" -> Color(0xFFF97316)
    "zip" -> Color(0xFFB45309)
    "html" -> Color(0xFF0EA5E9)
    "file_text" -> Color(0xFF6B7280)
    else -> Color(0xFF8A919E)
}

/** 能否在应用内预览 */
fun isPreviewable(fileName: String): Boolean {
    val e = extOf(fileName)
    return e in imageExts && e != "svg" || e in videoExts || e in audioExts || e in apkExts ||
        e in pdfExts || e in textExts || e == "mht"
}

// ------------------------------------------------------------------ 缩略图

private val cache = object : LruCache<String, Any>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Any): Int = if (value is Bitmap) value.byteCount else 1
}
private val MISS = Any()
private val LOADING = Any()

private fun sampledImage(path: String): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) sample *= 2
    return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun mediaThumb(path: String, video: Boolean): Bitmap? {
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(path)
        r.embeddedPicture?.let { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { return it }
        }
        if (video) {
            return r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { scale(it, 512) }
        }
    } catch (_: Exception) {
    } finally {
        try {
            r.release()
        } catch (_: Exception) {
        }
    }
    return null
}

private fun scale(src: Bitmap, maxEdge: Int): Bitmap {
    val f = maxEdge.toFloat() / maxOf(src.width, src.height)
    if (f >= 1f) return src
    return Bitmap.createScaledBitmap(src, (src.width * f).toInt().coerceAtLeast(1), (src.height * f).toInt().coerceAtLeast(1), true)
}

/** 读取 APK 内真实的 launcher 图标；损坏或非 APK 返回 null，由调用方退回安卓机器人。 */
fun apkBitmap(path: String): Bitmap? = apkIcon(path)

private fun apkIcon(path: String): Bitmap? {
    return try {
        val pm = com.qingfeng.browser.core.App.ctx.packageManager
        val info = pm.getPackageArchiveInfo(path, 0) ?: return null
        val ai = info.applicationInfo ?: return null
        ai.sourceDir = path
        ai.publicSourceDir = path
        pm.getApplicationIcon(ai).toBitmap(160, 160)
    } catch (_: Exception) {
        null
    }
}

private fun loadThumb(path: String, fileName: String): Any {
    val f = File(path)
    if (!f.isFile) return MISS
    val key = "$path:${f.lastModified()}:${f.length()}"
    cache.get(key)?.let { return it }
    val icon = iconFor(fileName)
    val bmp: Bitmap? = when (icon) {
        "image" -> sampledImage(path)
        "video" -> mediaThumb(path, true)
        "music" -> mediaThumb(path, false)
        "apk" -> apkIcon(path)
        else -> null
    }
    val v = bmp ?: MISS
    cache.put(key, v)
    return v
}

/** 文件缩略图：有缩略图则显示，否则显示带类型图标的色块 */
@Composable
fun FileThumb(path: String, fileName: String, size: Dp, modifier: Modifier = Modifier) {
    val icon = iconFor(fileName)
    val file = remember(path) { File(path) }
    val thumb by produceState<Any?>(initialValue = LOADING, path, file.lastModified(), file.length()) {
        value = withContext(Dispatchers.IO) { try { loadThumb(path, fileName) } catch (_: Exception) { MISS } }
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(if (icon == "apk" || thumb === LOADING) com.qingfeng.browser.ui.theme.colors().field else categoryColor(icon)),
        contentAlignment = Alignment.Center,
    ) {
        val b = thumb as? Bitmap
        if (b != null) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = if (icon == "apk") ContentScale.Fit else ContentScale.Crop)
        } else if (thumb === LOADING) {
            // 先占位，避免 APK 先闪一下绿色机器人再变真实图标
        } else {
            Icon(icon, tint = if (icon == "apk") Color(0xFF8A919E) else Color.White, size = 24.dp)
        }
    }
}
