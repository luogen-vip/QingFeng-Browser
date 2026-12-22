package com.qingfeng.browser.features.preview

import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.hostOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.URI

/** 长按链接的轻量预览卡片。只抓标题、描述、站点名和 og:image，不执行页面代码。 */
object LinkPreview {
    data class Card(
        val url: String,
        val title: String,
        val description: String,
        val site: String,
        val image: String = "",
        val error: String = "",
    )

    suspend fun load(url: String): Card = withContext(Dispatchers.IO) {
        val host = hostOf(url).ifBlank { url }
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", Http.ua())
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            Http.client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Card(url, host, "无法读取网页（HTTP ${resp.code}）", host, error = "http")
                }
                val body = resp.body?.string()?.take(320_000).orEmpty()
                val title = firstMeta(body, "og:title") ?: tagText(body, "title")
                val desc = firstMeta(body, "og:description") ?: firstMeta(body, "description")
                val site = firstMeta(body, "og:site_name").orEmpty().ifBlank { host }
                val image = firstMeta(body, "og:image").orEmpty()
                Card(
                    url = resp.request.url.toString(),
                    title = clean(title).ifBlank { host },
                    description = clean(desc).take(220),
                    site = clean(site),
                    image = absolute(resp.request.url.toString(), image),
                )
            }
        } catch (e: Exception) {
            Card(url, host, "预览加载失败：${e.message ?: "网络异常"}", host, error = "net")
        }
    }

    private fun firstMeta(html: String, key: String): String? {
        // property / name 两种写法都兼容，顺序不敏感。
        val patterns = listOf(
            Regex("<meta[^>]+(?:property|name)=[\"']${Regex.escape(key)}[\"'][^>]*content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE),
            Regex("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']${Regex.escape(key)}[\"']", RegexOption.IGNORE_CASE),
        )
        for (p in patterns) p.find(html)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    private fun tagText(html: String, tag: String): String? =
        Regex("<$tag[^>]*>(.*?)</$tag>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)

    private fun clean(raw: String?): String = (raw ?: "")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun absolute(base: String, src: String): String {
        if (src.isBlank()) return ""
        if (src.startsWith("http://") || src.startsWith("https://")) return src
        return try { URI(base).resolve(src).toString() } catch (_: Exception) { "" }
    }
}
