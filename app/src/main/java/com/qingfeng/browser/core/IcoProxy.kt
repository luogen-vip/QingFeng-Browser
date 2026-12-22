package com.qingfeng.browser.core

import android.graphics.Bitmap
import android.util.LruCache
import android.webkit.CookieManager
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * WebView 主框架与 <img> 都无法稳定渲染 ICO/CUR（不同系统版本表现不一致，常见结果是直接空白）。
 * 在请求层把 ICO 转成 PNG 再交还给 WebView：地址栏直接粘贴 .ico 链接、网页内 favicon 都能正常显示。
 * 仅处理路径以 .ico/.cur 结尾的请求；其它图片仍走 WebView 原生加载，避免无谓的内存与流量开销。
 */
object IcoProxy {
    private const val MAX_BYTES = 12 * 1024 * 1024

    private val cache = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    fun isIcoUrl(url: String): Boolean {
        val path = runCatching { android.net.Uri.parse(url).path }.getOrNull() ?: return false
        val lower = path.lowercase()
        return lower.endsWith(".ico") || lower.endsWith(".cur")
    }

    /** shouldInterceptRequest 中调用；不是 ICO 返回 null。 */
    fun response(url: String, referer: String): WebResourceResponse? {
        if (!isIcoUrl(url)) return null
        val png = cached(url) ?: fetchPng(url, referer) ?: return null
        return WebResourceResponse("image/png", "utf-8", ByteArrayInputStream(png))
    }

    private fun cached(url: String): ByteArray? = synchronized(cache) { cache.get(url) }

    private fun fetchPng(url: String, referer: String): ByteArray? {
        return try {
            val builder = okhttp3.Request.Builder()
                .url(url)
                .header("User-Agent", Http.ua())
                .header("Accept", "image/x-icon,image/*,*/*;q=0.8")
            if (referer.isNotBlank()) builder.header("Referer", referer)
            try {
                CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { builder.header("Cookie", it) }
            } catch (_: Exception) { }
            Http.client.newCall(builder.build()).execute().use { r ->
                if (!r.isSuccessful) return null
                val body = r.body ?: return null
                if (body.contentLength() > MAX_BYTES) return null
                val bytes = body.bytes()
                if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
                val bitmap: Bitmap = ImageDecode.decode(bytes) ?: return null
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                val png = out.toByteArray()
                synchronized(cache) { cache.put(url, png) }
                png
            }
        } catch (_: Exception) {
            null
        }
    }
}
