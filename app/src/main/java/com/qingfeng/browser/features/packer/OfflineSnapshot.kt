package com.qingfeng.browser.features.packer

import android.webkit.CookieManager
import com.qingfeng.browser.core.Http
import okhttp3.Request
import java.io.File
import java.net.URI
import java.nio.charset.Charset
import java.security.MessageDigest

/**
 * 静态离线快照：抓首页、样式、脚本、字体、图片、视频封面/媒体，改写成文件相对路径后放进 APK。
 *
 * 目标不是做一个浏览器级缓存，而是尽量把“用户当前看到的页面”完整搬进安装包：
 * - 优先使用 WebView 已经渲染完成的 DOM（动态插入、懒加载后的内容都在里面）；
 * - 递归抓 CSS 的 @import/url()、HTML 的 src/href/srcset/内联 style/iframe；
 * - 保留响应头字符集和 Cookie，避免登录站/中文站抓到空壳或乱码；
 * - 只有首页真的抓不到时才返回空结果，由调用方决定是否回退网址模式。
 */
internal object OfflineSnapshot {

    // 原先 260 个文件很容易在图片/字体多的站点中途截断，这里放宽到 900 个、90MB。
    private const val MAX_FILES = 900
    private const val MAX_BYTES = 90L * 1024 * 1024L
    private const val MAX_ONE_FILE = 20L * 1024 * 1024L

    data class Result(val files: Map<String, ByteArray>, val bytes: Long, val skipped: Int)

    private data class Fetched(val bytes: ByteArray, val charset: Charset)

    fun capture(
        url: String,
        htmlOverride: String? = null,
        cookie: String? = null,
        referer: String? = null,
        onProgress: (Int) -> Unit = {},
    ): Result {
        val root = runCatching { URI(url) }.getOrNull() ?: return Result(emptyMap(), 0, 1)
        val base = root.toString()
        val files = LinkedHashMap<String, ByteArray>()
        val mapping = HashMap<String, String>() // 绝对 URL -> assets 相对路径
        val queue = ArrayDeque<Pair<String, String>>() // url -> local path
        queue.add(base to "index.html")
        val visited = HashSet<String>()
        var total = 0L
        var skipped = 0
        var fetched = 0

        fun add(name: String, bytes: ByteArray): Boolean {
            if (bytes.size > MAX_ONE_FILE) return false
            if (total + bytes.size > MAX_BYTES) return false
            if (files.containsKey(name)) return true
            files[name] = bytes
            total += bytes.size
            return true
        }

        fun local(abs: String, kind: String): String {
            mapping[abs]?.let { return it }
            val n = localName(abs, kind)
            mapping[abs] = "assets/$n"
            if (!visited.contains(abs)) queue.add(abs to "assets/$n")
            return "assets/$n"
        }

        while (queue.isNotEmpty() && files.size < MAX_FILES) {
            val (current, localPath) = queue.removeFirst()
            val clean = current.substringBefore('#').trim()
            if (clean.isBlank() || !visited.add(clean)) continue
            fetched++
            val body = if (localPath == "index.html" && !htmlOverride.isNullOrBlank()) {
                Fetched(htmlOverride.toByteArray(Charsets.UTF_8), Charsets.UTF_8)
            } else fetch(clean, cookie, referer)
            if (body == null) {
                skipped++
                onProgress((fetched * 100 / MAX_FILES).coerceIn(0, 99))
                continue
            }
            when {
                localPath == "index.html" || localPath.endsWith(".html") -> {
                    val html = decode(body)
                    val effectiveBase = baseTag(html, clean)
                    // index.html 在 offline 根目录；iframe 和 CSS 都在 assets/ 下，
                    // 相对链接必须去掉 assets/ 前缀，否则会变成 assets/assets/xxx。
                    val stripAssets = localPath.startsWith("assets/")
                    val rewritten = rewriteHtml(html, effectiveBase) { abs, kind ->
                        local(abs, kind).let { if (stripAssets && it.startsWith("assets/")) it.removePrefix("assets/") else it }
                    }
                    add(localPath, rewritten.toByteArray(Charsets.UTF_8))
                }
                localPath.endsWith(".css") -> {
                    val css = decode(body)
                    val rewritten = rewriteCss(css, clean) { abs, kind ->
                        local(abs, kind).removePrefix("assets/")
                    }
                    add(localPath, rewritten.toByteArray(Charsets.UTF_8))
                }
                else -> add(localPath, body.bytes)
            }
            onProgress((files.size * 100 / MAX_FILES).coerceIn(0, 99))
        }
        return Result(files.toMap(), total, skipped)
    }

    private fun fetch(url: String, cookie: String?, referer: String?): Fetched? {
        return runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", Http.ua())
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .apply {
                    if (!referer.isNullOrBlank()) header("Referer", referer)
                    // 资源可能在 CDN/另一域名；优先用该 URL 自己的 Cookie，拿不到再用首页 Cookie。
                    val c = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
                    val headerCookie = c.ifBlank { cookie.orEmpty() }
                    if (headerCookie.isNotBlank()) header("Cookie", headerCookie)
                }
                .build()
            Http.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val len = r.body?.contentLength() ?: -1L
                if (len > MAX_ONE_FILE) return@use null
                val bytes = r.body?.bytes() ?: return@use null
                if (bytes.size > MAX_ONE_FILE) return@use null
                Fetched(bytes, r.body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
            }
        }.getOrNull()
    }

    private fun decode(f: Fetched): String {
        val text = String(f.bytes, f.charset)
        if (text.count { it == '\uFFFD' } > 8) {
            // 有些中文站点响应头不写 charset，按 UTF-8 解会整页乱码；再试一次 GB18030。
            val gb = runCatching { String(f.bytes, Charset.forName("GB18030")) }.getOrNull()
            if (gb != null && gb.count { it == '\uFFFD' } < text.count { it == '\uFFFD' }) return gb
        }
        return text
    }

    private fun baseTag(html: String, fallback: String): String {
        val m = Regex("<base\\b[^>]*>", RegexOption.IGNORE_CASE).find(html) ?: return fallback
        val href = attr(m.value, "href") ?: return fallback
        return resolve(fallback, href) ?: fallback
    }

    private fun rewriteHtml(html: String, base: String, map: (String, String) -> String): String {
        var out = html
        // 离线包里的 CSP 会拦截本地 assets；去掉它，避免页面被自己的安全策略弄成空白。
        out = Regex("<meta[^>]+http-equiv\\s*=\\s*(?:\"|')?content-security-policy(?:\"|')?[^>]*>", RegexOption.IGNORE_CASE)
            .replace(out, "")
        // <base href> 只用于解析，不让它覆盖本地相对路径。
        out = Regex("<base\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out, "")

        fun rewriteTag(tag: String, attrs: List<String>, kind: String): String {
            var t = tag
            for (a in attrs) {
                val v = attr(t, a) ?: continue
                if (a.equals("srcset", true) || a.equals("imagesrcset", true)) {
                    t = t.replace(v, rewriteSrcset(v, base, kind, map))
                } else {
                    val abs = resolve(base, v) ?: continue
                    t = t.replace(v, map(abs, kindFor(abs, kind)))
                }
            }
            return t
        }

        out = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            val tag = m.value
            val rel = attr(tag, "rel").orEmpty().lowercase()
            val href = attr(tag, "href") ?: return@replace tag
            val abs = resolve(base, href) ?: return@replace tag
            val kind = when {
                rel.contains("stylesheet") -> "css"
                href.substringBefore('?').substringAfterLast('.', "").lowercase() == "css" -> "css"
                rel.contains("manifest") -> "json"
                rel.contains("icon") || rel.contains("apple-touch-icon") || rel.contains("image") -> "img"
                rel.contains("preload") || rel.contains("prefetch") || rel.contains("modulepreload") ->
                    kindFor(abs, "asset")
                else -> return@replace tag
            }
            tag.replace(href, map(abs, kind))
        }
        out = Regex("<script\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            rewriteTag(m.value, listOf("src"), "js")
        }
        out = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            rewriteTag(m.value, listOf("src", "data-src", "data-original", "data-lazy-src", "srcset", "data-srcset"), "img")
        }
        out = Regex("<source\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            rewriteTag(m.value, listOf("src", "srcset"), "media")
        }
        out = Regex("<(video|audio)\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            rewriteTag(m.value, listOf("src", "poster"), "media")
        }
        out = Regex("<iframe\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            rewriteTag(m.value, listOf("src"), "html")
        }
        out = Regex("<(object|embed)\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            rewriteTag(m.value, listOf("data", "src"), "asset")
        }
        out = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE).replace(out) { m ->
            val tag = m.value
            val prop = attr(tag, "property").orEmpty().lowercase()
            val name = attr(tag, "name").orEmpty().lowercase()
            if (prop.contains("og:image") || prop.contains("twitter:image") || name == "twitter:image") {
                rewriteTag(tag, listOf("content"), "img")
            } else tag
        }
        // 内联 style 属性中的 background-image:url(...)
        out = Regex("style\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE).replace(out) { m ->
            val quote = if (m.value.contains("\"")) "\"" else "'"
            val raw = m.groupValues[2].ifBlank { m.groupValues[3] }
            val rewritten = rewriteCss(raw, base) { abs, kind -> map(abs, kind) }
            "style=$quote$rewritten$quote"
        }
        // <style> 里的 CSS，包括字体、背景图和 @import。
        out = Regex("<style\\b[^>]*>([\\s\\S]*?)</style>", RegexOption.IGNORE_CASE).replace(out) { m ->
            val css = m.groupValues[1]
            m.value.replace(css, rewriteCss(css, base) { abs, kind -> map(abs, kind) })
        }
        return out
    }

    private fun rewriteSrcset(value: String, base: String, kind: String, map: (String, String) -> String): String =
        value.split(',').joinToString(",") { part ->
            val seg = part.trim()
            if (seg.isBlank()) return@joinToString part
            val url = seg.substringBefore(' ').trim()
            if (url.startsWith("data:")) return@joinToString part
            val abs = resolve(base, url) ?: return@joinToString part
            val rest = seg.removePrefix(url)
            map(abs, kindFor(abs, kind)) + rest
        }

    private fun rewriteCss(css: String, base: String, map: (String, String) -> String): String {
        var out = Regex("@import\\s+(?:url\\(\\s*)?(?:\"([^\"]+)\"|'([^']+)'|([^)\\s;]+))(?:\\s*\\))?", RegexOption.IGNORE_CASE)
            .replace(css) { m ->
                val raw = m.groupValues[1].ifBlank { m.groupValues[2].ifBlank { m.groupValues[3] } }.trim()
                val abs = resolve(base, raw) ?: return@replace m.value
                "@import url(\"${map(abs, "css")}\")"
            }
        out = Regex("url\\(([^)]+)\\)", RegexOption.IGNORE_CASE).replace(out) { m ->
            val raw = m.groupValues[1].trim().trim('\'', '"')
            if (raw.startsWith("data:") || raw.startsWith("#")) return@replace m.value
            val abs = resolve(base, raw) ?: return@replace m.value
            "url(\"${map(abs, kindFor(abs, "img"))}\")"
        }
        return out
    }

    private fun attr(tag: String, name: String): String? =
        Regex("$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.let {
                it[2].ifBlank { it[3].ifBlank { it[4] } }
            }?.takeIf { it.isNotBlank() }

    private fun resolve(base: String, ref: String): String? = runCatching {
        val r = ref.trim()
        if (r.startsWith("data:") || r.startsWith("javascript:") || r.startsWith("mailto:") || r.startsWith("#")) return@runCatching null
        if (r.startsWith("blob:")) return@runCatching null
        URI(base).resolve(r).toString().substringBefore('#')
    }.getOrNull()

    private fun kindFor(url: String, fallback: String): String {
        val path = runCatching { URI(url).path }.getOrNull().orEmpty().lowercase()
        val ext = path.substringAfterLast('.', "")
        return when (ext) {
            "woff", "woff2", "ttf", "otf", "eot" -> "font"
            "css" -> "css"
            "js", "mjs" -> "js"
            "json", "webmanifest" -> "json"
            "html", "htm" -> "html"
            "mp4", "webm", "m3u8", "mpd", "mov", "m4v", "mp3", "m4a", "aac", "flac", "wav", "ogg" -> "media"
            "png", "jpg", "jpeg", "gif", "webp", "svg", "avif", "ico", "bmp" -> "img"
            else -> fallback
        }
    }

    private fun localName(url: String, kind: String): String {
        val path = runCatching { URI(url).path }.getOrNull().orEmpty()
        val ext = path.substringAfterLast('.', "").lowercase()
        val allowed = ext.takeIf {
            it in setOf(
                "woff", "woff2", "ttf", "otf", "eot", "css", "js", "mjs", "json", "webmanifest",
                "html", "htm", "mp4", "webm", "m3u8", "mpd", "mov", "m4v", "mp3", "m4a", "aac",
                "flac", "wav", "ogg", "png", "jpg", "jpeg", "gif", "webp", "svg", "avif", "ico", "bmp"
            )
        } ?: when (kind) {
            "css" -> "css"
            "js" -> "js"
            "json" -> "json"
            "html" -> "html"
            "img" -> "png"
            "media" -> "mp4"
            "font" -> "woff2"
            else -> "bin"
        }
        val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(20)
        return "$hash.$allowed"
    }
}
