package com.qingfeng.browser.features.packer

import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.ImageDecode
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.regex.Pattern

/** 读取网页标题、theme-color 与 PWA manifest，尽量自动填好应用信息。 */
object PackProbe {

    data class Result(
        val title: String = "",
        val themeColor: String = "",
        val icon: ByteArray? = null,
        val manifestName: String = "",
    )

    fun read(url: String): Result? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val html = fetch(url, 600_000)?.toString(Charsets.UTF_8) ?: return null
        val title = between(html, "<title[^>]*>", "</title>")
            .replace(Regex("\\s+"), " ").trim()
        val theme = Regex("<meta[^>]+name=[\"']theme-color[\"'][^>]+content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?: Regex("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+name=[\"']theme-color[\"']", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
        val manifestHref = Regex("<link[^>]+rel=[\"']manifest[\"'][^>]+href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        var manifestName = ""
        var pwaTheme = ""
        var iconUrl = ""
        if (!manifestHref.isNullOrBlank()) {
            val abs = resolve(url, manifestHref) ?: ""
            if (abs.isNotBlank()) {
                fetch(abs, 300_000)?.let { body ->
                    runCatching {
                        val o = JSONObject(String(body, Charsets.UTF_8))
                        manifestName = o.optString("short_name").ifBlank { o.optString("name") }
                        pwaTheme = o.optString("theme_color")
                        val icons = o.optJSONArray("icons")
                        if (icons != null) {
                            var best = -1
                            var bestArea = 0
                            for (i in 0 until icons.length()) {
                                val it = icons.optJSONObject(i) ?: continue
                                val sizes = it.optString("sizes")
                                val area = Regex("(\\d+)x(\\d+)").find(sizes)?.groupValues?.let {
                                    it[1].toIntOrNull()?.let { n -> n * n } ?: 0
                                } ?: 0
                                if (area > bestArea) {
                                    bestArea = area
                                    best = i
                                }
                            }
                            val pick = (if (best >= 0) icons.optJSONObject(best) else icons.optJSONObject(0))
                            iconUrl = pick?.optString("src").orEmpty()
                        }
                    }
                }
            }
        }
        if (iconUrl.isBlank()) {
            iconUrl = Regex("<link[^>]+rel=[\"'](?:shortcut icon|icon|apple-touch-icon)[\"'][^>]+href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1).orEmpty()
        }
        val bytes = if (iconUrl.isNotBlank()) {
            resolve(url, iconUrl)?.let { fetch(it, 8 * 1024 * 1024) }
        } else null
        val icon = bytes?.let { ImageDecode.decode(it) }
        val iconBytes = if (icon != null) {
            val out = java.io.ByteArrayOutputStream()
            icon.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } else null
        return Result(
            title = title,
            themeColor = normalizeColor(theme) ?: normalizeColor(pwaTheme).orEmpty(),
            icon = iconBytes,
            manifestName = manifestName,
        )
    }

    private fun fetch(url: String, max: Int): ByteArray? = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", Http.ua()).build()
        Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val len = r.body?.contentLength() ?: -1
            if (len > max) return@use null
            r.body?.bytes()?.takeIf { it.size <= max }
        }
    }.getOrNull()

    private fun resolve(base: String, ref: String): String? =
        runCatching { URI(base).resolve(ref).toString() }.getOrNull()

    private fun between(s: String, start: String, end: String): String {
        val m = Pattern.compile(start + "(.+?)" + Pattern.quote(end), Pattern.CASE_INSENSITIVE or Pattern.DOTALL).matcher(s)
        return if (m.find()) m.group(1).orEmpty() else ""
    }

    private fun normalizeColor(s: String?): String? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        return if (Regex("#[0-9a-fA-F]{6}").matches(t) || Regex("#[0-9a-fA-F]{3}").matches(t)) t else null
    }
}
