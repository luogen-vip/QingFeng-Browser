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
    fun open(url: String, referer: String = "") {
        if (url.isBlank()) return
        Toasts.show(L("正在加载图片…"))
        AppScope.launch(Dispatchers.IO) {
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
                    val mime = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
                    if (mime.isNotBlank() && !mime.startsWith("image/")) {
                        throw IllegalStateException(mime)
                    }
                    val bytes = body.bytes()
                    if (bytes.isEmpty()) throw IllegalStateException("empty")
                    val ext = when {
                        mime.contains("png") -> "png"
                        mime.contains("webp") -> "webp"
                        mime.contains("gif") -> "gif"
                        else -> "jpg"
                    }
                    val file = File(Files.cacheDir(App.ctx), "image_${sha1(url)}.$ext")
                    file.writeBytes(bytes)
                    withContext(Dispatchers.Main) {
                        Router.push("preview", mapOf("path" to file.absolutePath, "name" to file.name, "mime" to mime))
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toasts.show(L("图片加载失败，可能已失效或需要登录"))
                }
            }
        }
    }
}
