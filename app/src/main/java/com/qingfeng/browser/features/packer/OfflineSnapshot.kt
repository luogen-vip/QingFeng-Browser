package com.qingfeng.browser.features.packer

import com.qingfeng.browser.core.Http
import okhttp3.Request
import java.io.File
import java.net.URI
import java.security.MessageDigest

/**
 * 基础静态快照：抓取首页、样式、脚本、图片，改写成本地相对路径后放进 APK。
 *
 * 这不是浏览器级离线缓存，动态接口、登录态页面、运行时生成的资源无法完整复刻；
 * 对文档站、博客、产品介绍页这类静态页面效果最好。
 */
internal object OfflineSnapshot {

    private const val MAX_FILES = 260
    private const val MAX_BYTES = 30L * 1024 * 1024

    data class Result(val files: Map<String, ByteArray>, val bytes: Long, val skipped: Int)

    fun capture(
        url: String,
        htmlOverride: String? = null,
        cookie: String? = null,
        referer: String? = null,
        onProgress: (Int) -> Unit = {},
    ): Result {
        val root = URI(url)
        val base = root.toString()
        val files = LinkedHashMap<String, ByteArray>()
        var total = 0L
        var skipped = 0
        val queue = ArrayDeque<Pair<String, String>>() // url -> local path
        queue.add(base to "index.html")
        val visited = HashSet<String>()

        fun add(name: String, bytes: ByteArray): Boolean {
            if (bytes.size > 8 * 1024 * 1024) return false
            if (total + bytes.size > MAX_BYTES) return false
            files[name] = bytes
            total += bytes.size
            return true
        }

        while (queue.isNotEmpty() && files.size < MAX_FILES) {
            val (current, local) = queue.removeFirst()
            if (current.isBlank() || !visited.add(current)) continue
            val body = if (current == base && !htmlOverride.isNullOrBlank()) htmlOverride.toByteArray(Charsets.UTF_8) else fetch(current, cookie, referer)
            if (body == null) {
                skipped++
                continue
            }
            if (local == "index.html") {
                val html = String(body, Charsets.UTF_8)
                val rewritten = rewriteHtml(html, current) { abs, kind ->
                    val name = localName(abs, kind)
                    if (!visited.contains(abs) && !files.containsKey(name)) queue.add(abs to "assets/$name")
                    "assets/$name"
                }
                add(local, rewritten.toByteArray(Charsets.UTF_8))
            } else if (local.endsWith(".css")) {
                val css = String(body, Charsets.UTF_8)
                val rewritten = rewriteCss(css, current) { abs ->
                    val name = localName(abs, "img")
                    if (!visited.contains(abs) && !files.containsKey(name)) queue.add(abs to "assets/$name")
                    name
                }
                add(local, rewritten.toByteArray(Charsets.UTF_8))
            } else {
                add(local, body)
            }
            onProgress((files.size * 100 / MAX_FILES).coerceIn(0, 99))
        }
        return Result(files.toMap(), total, skipped)
    }

    private fun fetch(url: String, cookie: String?, referer: String?): ByteArray? {
        return runCatching {
            val req = Request.Builder().url(url)
                .header("User-Agent", Http.ua())
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8")
                .apply {
                    if (!referer.isNullOrBlank()) header("Referer", referer)
                    if (!cookie.isNullOrBlank()) header("Cookie", cookie)
                }
                .build()
            Http.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val len = r.body?.contentLength() ?: -1
                if (len > 8L * 1024 * 1024) return@use null
                r.body?.bytes()
            }
        }.getOrNull()
    }

    private fun rewriteHtml(html: String, base: String, map: (String, String) -> String): String {
        var out = html
        // <link rel=stylesheet href=...>
        out = Regex("<link[^>]+>", RegexOption.IGNORE_CASE).replace(out) { m ->
            val tag = m.value
            if (!tag.contains("stylesheet", true)) return@replace tag
            val href = attr(tag, "href") ?: return@replace tag
            val abs = resolve(base, href)
            if (abs == null) tag else tag.replace(href, map(abs, "css"))
        }
        // <script src=...>
        out = Regex("<script[^>]+>", RegexOption.IGNORE_CASE).replace(out) { m ->
            val tag = m.value
            val src = attr(tag, "src") ?: return@replace tag
            val abs = resolve(base, src)
            if (abs == null) tag else tag.replace(src, map(abs, "js"))
        }
        // <img src=...>、<video poster>、<audio/video src>、<source src> 都改成本地资源。
        out = Regex("<img[^>]+>", RegexOption.IGNORE_CASE).replace(out) { m ->
            val tag = m.value
            val src = attr(tag, "src") ?: return@replace tag
            val abs = resolve(base, src) ?: return@replace tag
            tag.replace(src, map(abs, "img"))
        }
        out = Regex("<source[^>]+>", RegexOption.IGNORE_CASE).replace(out) { m ->
            val tag = m.value
            val src = attr(tag, "src") ?: return@replace tag
            val abs = resolve(base, src) ?: return@replace tag
            tag.replace(src, map(abs, "media"))
        }
        Regex("<(video|audio)[^>]+>", RegexOption.IGNORE_CASE).replace(out) { m ->
            var tag = m.value
            attr(tag, "src")?.let { src -> resolve(base, src)?.let { tag = tag.replace(src, map(it, "media")) } }
            attr(tag, "poster")?.let { src -> resolve(base, src)?.let { tag = tag.replace(src, map(it, "img")) } }
            tag
        }
        return out
    }

    private fun rewriteCss(css: String, base: String, map: (String) -> String): String =
        Regex("url\\(([^)]+)\\)", RegexOption.IGNORE_CASE).replace(css) { m ->
            val raw = m.groupValues[1].trim().trim('\'', '"')
            if (raw.startsWith("data:") || raw.startsWith("#")) return@replace m.value
            val abs = resolve(base, raw) ?: return@replace m.value
            "url(\"${map(abs)}\")"
        }

    private fun attr(tag: String, name: String): String? =
        Regex("$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.let {
                it[2].ifBlank { it[3].ifBlank { it[4] } }
            }?.takeIf { it.isNotBlank() }

    private fun resolve(base: String, ref: String): String? = runCatching {
        if (ref.startsWith("data:") || ref.startsWith("javascript:") || ref.startsWith("#")) return@runCatching null
        URI(base).resolve(ref).toString()
    }.getOrNull()

    private fun localName(url: String, kind: String): String {
        val path = runCatching { URI(url).path }.getOrNull().orEmpty()
        val ext = path.substringAfterLast('.', "").lowercase()
        val allowed = ext.takeIf {
            it.length in 1..5 && it.all { c -> c.isLetterOrDigit() }
        } ?: when (kind) {
            "css" -> "css"
            "js" -> "js"
            "img" -> "png"
            "media" -> "mp4"
            else -> "bin"
        }
        val hash = MessageDigest.getInstance("SHA-1").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(16)
        return "$hash.$allowed"
    }
}
