package com.qingfeng.browser.features.preview

import android.webkit.CookieManager
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.sha1
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * 网页图片查看器：用当前网页的 UA / Cookie / Referer 下载原图，
 * 再交给本地图片预览页显示。直接新标签打开图片地址经常因为防盗链只显示空白。
 */
object ImageViewer {
    /** 下载图片到本地缓存；返回本地路径和真实 MIME。 */
    suspend fun cache(url: String, referer: String = ""): Pair<String, String>? = withContext(Dispatchers.IO) {
        try {
            val builder = Request.Builder().url(url)
                .header("User-Agent", Http.ua())
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            if (referer.isNotBlank()) builder.header("Referer", referer)
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let {
                builder.header("Cookie", it)
            }
            Http.client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                val body = resp.body ?: throw IllegalStateException("empty")
                val headerMime = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
                val bytes = Http.readLimited(body, 48 * 1024 * 1024) ?: throw IllegalStateException("too large")
                if (bytes.isEmpty()) throw IllegalStateException("empty")
                // 以文件头为准识别图片格式：ICO/SVG/AVIF/HEIC 等 MIME 不规范的站点也能正确保存和预览。
                val mime = com.qingfeng.browser.core.ImageDecode.mimeOf(bytes, headerMime)
                if (mime.isNotBlank() && !mime.startsWith("image/")) throw IllegalStateException(mime)
                val ext = when {
                    mime.contains("png") -> "png"
                    mime.contains("jpeg") -> "jpg"
                    mime.contains("webp") -> "webp"
                    mime.contains("gif") -> "gif"
                    mime.contains("svg") -> "svg"
                    mime.contains("icon") || mime.contains("ico") -> "ico"
                    mime.contains("bmp") -> "bmp"
                    mime.contains("avif") -> "avif"
                    mime.contains("heic") || mime.contains("heif") -> "heic"
                    mime.contains("tiff") -> "tiff"
                    mime.contains("jxl") -> "jxl"
                    else -> "img"
                }
                val file = File(Files.cacheDir(App.ctx), "image_${sha1(url)}.$ext")
                file.writeBytes(bytes)
                file.absolutePath to mime
            }
        } catch (_: Exception) {
            null
        }
    }

    fun open(url: String, referer: String = "") {
        if (url.isBlank()) return
        Toasts.show(L("正在加载图片…"))
        AppScope.launch {
            val got = cache(url, referer)
            if (got == null) {
                Toasts.show(L("图片加载失败，可能已失效或需要登录"))
            } else withContext(Dispatchers.Main) {
                Router.push("preview", mapOf("path" to got.first, "name" to File(got.first).name, "mime" to got.second))
            }
        }
    }

    /** 页面资源图片：以画廊方式打开，左右滑切换上一张/下一张。 */
    fun openGallery(urls: List<String>, referer: String = "", index: Int = 0) {
        val list = urls.filter { it.isNotBlank() }.distinct()
        if (list.isEmpty()) return
        if (list.size == 1) {
            open(list[0], referer)
            return
        }
        Router.push("image_gallery", mapOf(
            "urls" to list.joinToString("\n"),
            "index" to index.coerceIn(0, list.size - 1).toString(),
            "referer" to referer,
        ))
    }
}