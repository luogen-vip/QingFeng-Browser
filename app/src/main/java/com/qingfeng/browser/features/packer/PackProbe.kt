package com.qingfeng.browser.features.packer

import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.ImageDecode
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

/** 读取网页标题、theme-color、PWA manifest 与 favicon，尽量自动填好应用信息。 */
object PackProbe {

    data class Result(
        val title: String = "",
        val themeColor: String = "",
        val icon: ByteArray? = null,
        val manifestName: String = "",
    )

    /** 探测网页信息不能拖住配置页：连接 6 秒、读取 8 秒，失败就回退到域名。 */
    private val client by lazy {
        Http.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun read(url: String): Result? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val html = fetch(url, 800_000)?.toString(Charsets.UTF_8) ?: return null
        val title = firstNonBlank(
            between(html, "<title[^>]*>", "</title>"),
            metaContent(html, "og:title"),
            metaContent(html, "twitter:title"),
            metaContent(html, "application-name"),
        ).let { decodeHtml(it) }.replace(Regex("\\s+"), " ").trim()

        val theme = firstNonBlank(
            metaContent(html, "theme-color"),
            Regex("<meta[^>]+name=[\"']theme-color[\"'][^>]+content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1).orEmpty(),
        )

        val manifestHref = linkHrefs(html).firstOrNull { rel -> rel.first.contains("manifest") }?.second
        var manifestName = ""
        var pwaTheme = ""
        var manifestIcon = ""
        if (!manifestHref.isNullOrBlank()) {
            val abs = resolve(url, manifestHref) ?: ""
            if (abs.isNotBlank()) {
                fetch(abs, 500_000)?.let { body ->
                    runCatching {
                        val o = JSONObject(String(body, Charsets.UTF_8))
                        manifestName = decodeHtml(o.optString("short_name").ifBlank { o.optString("name") })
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
                            manifestIcon = pick?.optString("src").orEmpty()
                        }
                    }
                }
            }
        }

        // 优先用 HTML 里明确声明的图标，再补 PWA manifest，最后尝试站点根目录的常见 favicon。
        // 很多站点（例如抖音）首页是 JS 空壳，HTML 里没有 <link rel=icon>，只能走根目录兜底。
        val candidates = LinkedHashSet<String>()
        for ((rel, href) in linkHrefs(html)) {
            if (!(rel.contains("icon") || rel.contains("apple-touch-icon"))) continue
            resolve(url, href)?.let { candidates.add(it) }
        }
        if (manifestIcon.isNotBlank()) resolve(url, manifestIcon)?.let { candidates.add(it) }
        val origin = origin(url)
        if (origin.isNotBlank()) {
            candidates.add("$origin/apple-touch-icon.png")
            candidates.add("$origin/favicon.ico")
            candidates.add("$origin/favicon.png")
        }

        var iconBytes: ByteArray? = null
        for (c in candidates) {
            val bytes = fetch(c, 8 * 1024 * 1024, acceptImage = true) ?: continue
            val bmp = ImageDecode.decode(bytes) ?: continue
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            iconBytes = out.toByteArray()
            break
        }

        return Result(
            title = title,
            themeColor = normalizeColor(theme) ?: normalizeColor(pwaTheme).orEmpty(),
            icon = iconBytes,
            manifestName = manifestName.trim(),
        )
    }

    private fun fetch(url: String, max: Int, acceptImage: Boolean = false): ByteArray? = runCatching {
        val req = Request.Builder().url(url).header("User-Agent", Http.ua())
            .header("Accept", if (acceptImage) "image/avif,image/webp,image/png,image/*,*/*;q=0.8" else "text/html,application/xhtml+xml,*/*;q=0.8")
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@use null
            val len = r.body?.contentLength() ?: -1
            if (len > max) return@use null
            val type = r.header("Content-Type").orEmpty().lowercase()
            if (acceptImage && type.startsWith("text/")) return@use null
            r.body?.bytes()?.takeIf { it.size <= max }
        }
    }.getOrNull()

    /** 返回 (rel 小写, href) 列表；属性顺序、单双引号都能处理。 */
    private fun linkHrefs(html: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val linkRe = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
        for (m in linkRe.findAll(html)) {
            val tag = m.value
            val rel = attr(tag, "rel")?.lowercase().orEmpty()
            val href = attr(tag, "href") ?: continue
            if (rel.isBlank() || href.isBlank()) continue
            out.add(rel to href)
        }
        return out
    }

    private fun metaContent(html: String, key: String): String {
        val metaRe = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE)
        for (m in metaRe.findAll(html)) {
            val tag = m.value
            val name = attr(tag, "name")?.lowercase() ?: attr(tag, "property")?.lowercase() ?: continue
            if (name == key.lowercase()) return attr(tag, "content").orEmpty()
        }
        return ""
    }

    private fun attr(tag: String, key: String): String? {
        val re = Regex("\\b" + Regex.escape(key) + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE)
        val m = re.find(tag) ?: return null
        return (m.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() }
            ?: m.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }
            ?: m.groupValues.getOrNull(3)).orEmpty()
    }

    private fun resolve(base: String, ref: String): String? =
        runCatching { URI(base).resolve(ref.trim()).toString() }.getOrNull()

    private fun origin(url: String): String = runCatching {
        val u = URI(url)
        "${u.scheme}://${u.host}"
    }.getOrNull().orEmpty()

    private fun between(s: String, start: String, end: String): String {
        val m = Pattern.compile(start + "(.+?)" + Pattern.quote(end), Pattern.CASE_INSENSITIVE or Pattern.DOTALL).matcher(s)
        return if (m.find()) m.group(1).orEmpty() else ""
    }

    private fun decodeHtml(s: String): String = s
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    private fun normalizeColor(s: String?): String? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        return if (Regex("#[0-9a-fA-F]{6}").matches(t) || Regex("#[0-9a-fA-F]{3}").matches(t)) t else null
    }
}
