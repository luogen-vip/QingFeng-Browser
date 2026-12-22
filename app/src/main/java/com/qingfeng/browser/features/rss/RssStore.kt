package com.qingfeng.browser.features.rss

import android.content.ContentValues
import android.util.Xml
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.long
import com.qingfeng.browser.core.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.TimeUnit
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale

data class RssSource(val id: Long, val title: String, val url: String)

data class RssItem(
    val sourceId: Long,
    val title: String,
    val link: String,
    val time: Long,
    val description: String,
    /** 订阅源给出的封面/缩略图；没有留空，界面会退回纯文字布局。 */
    val image: String = "",
)

/** 从 RSS 文章打开网页后，返回时回到 RSS 列表，而不是直接掉到首页。 */
object RssReturn {
    private val marking = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()

    fun mark(tabId: Int) { marking[tabId] = true }

    fun consume(tabId: Int): Boolean = marking.remove(tabId) == true

    fun clear(tabId: Int) { marking.remove(tabId) }
}

/** 订阅源与文章缓存 */
object Rss {
    private val _sources = MutableStateFlow<List<RssSource>>(emptyList())
    val sources: StateFlow<List<RssSource>> = _sources

    private val _items = MutableStateFlow<Map<Long, List<RssItem>>>(emptyMap())
    val items: StateFlow<Map<Long, List<RssItem>>> = _items

    private val _errors = MutableStateFlow<Map<Long, String>>(emptyMap())
    val errors: StateFlow<Map<Long, String>> = _errors

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    private val mutex = Mutex()
    private val refreshingLock = AtomicBoolean(false)
    private val feedClient by lazy {
        com.qingfeng.browser.core.Http.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun init(ctx: android.content.Context) {
        AppScope.launch { reload() }
    }

    suspend fun reload() = withContext(Dispatchers.IO) {
        val list = ArrayList<RssSource>()
        try {
            App.db.q("SELECT id,title,url FROM rss_sources ORDER BY ord, id").use { c ->
                while (c.moveToNext()) list.add(RssSource(c.long("id"), c.str("title"), c.str("url")))
            }
        } catch (_: Exception) {
        }
        _sources.value = list
    }

    /** @return 错误信息，null 表示成功 */
    suspend fun add(title: String, url: String): String? {
        val u = url.trim()
        if (!(u.startsWith("http://") || u.startsWith("https://"))) return "url"
        return withContext(Dispatchers.IO) {
            val feed = resolveFeed(u) ?: return@withContext "network"
            val parsed = parse(feed.xml, feed.url) ?: return@withContext "parse"
            if (parsed.isEmpty()) return@withContext "empty"
            val name = title.trim().ifEmpty { feed.title.ifBlank { host(u) } }
            val cv = ContentValues().apply {
                put("title", name)
                put("url", feed.url)
                put("ord", 0)
            }
            try {
                App.db.tx {
                    App.db.delete("rss_sources", "url = ?", arrayOf(feed.url))
                    App.db.delete("rss_sources", "url = ?", arrayOf(u))
                    val id = App.db.insert("rss_sources", cv)
                    _items.value = _items.value + (id to parsed.map { it.copy(sourceId = id) })
                    id
                }
            } catch (e: Exception) {
                return@withContext "db"
            }
            reload()
            null
        }
    }

    fun remove(url: String) {
        AppScope.launch(Dispatchers.IO) {
            App.db.delete("rss_sources", "url = ?", arrayOf(url))
            val stale = _sources.value.filter { it.url == url }.map { it.id }
            _items.value = _items.value.filterKeys { it !in stale }
            reload()
        }
    }

    fun rename(id: Long, title: String) {
        AppScope.launch(Dispatchers.IO) {
            App.db.update("rss_sources", ContentValues().apply { put("title", title.trim()) }, "id = ?", arrayOf(id.toString()))
            reload()
        }
    }

    suspend fun load(source: RssSource): List<RssItem> = withContext(Dispatchers.IO) {
        mutex.withLock { fetchSource(source) } ?: emptyList()
    }

    /** 刷新全部订阅源；并发进行，先返回的源立即更新列表，慢源不会拖住其它内容。 */
    suspend fun refreshAll(): Int = withContext(Dispatchers.IO) {
        if (!refreshingLock.compareAndSet(false, true)) return@withContext 0
        _refreshing.value = true
        try {
            val errs = HashMap<Long, String>()
            val results = coroutineScope {
                _sources.value.map { s ->
                    async {
                        try {
                            fetchSource(s) != null
                        } catch (e: Exception) {
                            synchronized(errs) { errs[s.id] = message(e) }
                            false
                        }
                    }
                }.awaitAll()
            }
            _errors.value = errs
            results.count { it }
        } finally {
            _refreshing.value = false
            refreshingLock.set(false)
        }
    }

    private fun message(e: Exception): String = when (e) {
        is FeedError -> e.code
        else -> "network"
    }

    class FeedError(val code: String) : Exception(code)

    private fun fetchSource(s: RssSource): List<RssItem>? {
        val feed = try {
            resolveFeed(s.url)
        } catch (e: Exception) {
            throw FeedError(if (e is FeedError) e.code else "network")
        } ?: throw FeedError("network")
        val parsed = parse(feed.xml, feed.url) ?: throw FeedError("parse")
        if (parsed.isEmpty()) throw FeedError("empty")
        val tagged = parsed.map { it.copy(sourceId = s.id) }
        _items.update { it + (s.id to tagged) }
        return tagged
    }

    private fun host(u: String): String = try {
        android.net.Uri.parse(u).host ?: u
    } catch (_: Exception) {
        u
    }

    private class Fetched(val xml: String, val url: String, val title: String)

    /** 取回内容；若是网页则自动查找 feed 自动发现链接 */
    private fun resolveFeed(url: String, depth: Int = 0): Fetched? {
        val (text, finalUrl) = download(url) ?: return null
        val head = text.trimStart().take(2000).lowercase()
        val isFeed = head.contains("<rss") || head.contains("<feed") || head.contains("<rdf:rdf")
        if (isFeed) return Fetched(text, finalUrl, feedTitle(text))
        // 看起来像 XML 声明开头的，也当作 feed
        if (head.startsWith("<?xml") && !head.contains("<html")) return Fetched(text, finalUrl, feedTitle(text))
        val link = findAlternate(text) ?: return null
        if (depth >= 2) return null
        val target = relative(finalUrl, link) ?: return null
        if (target == url) return null
        return resolveFeed(target, depth + 1)
    }

    private fun relative(base: String, link: String): String? = try {
        java.net.URI(base).resolve(java.net.URI(link)).toString()
    } catch (_: Exception) {
        null
    }

    private fun findAlternate(html: String): String? {
        val re = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
        for (m in re.findAll(html)) {
            val tag = m.value.lowercase()
            if (!tag.contains("alternate")) continue
            if (!(tag.contains("application/rss+xml") || tag.contains("application/atom+xml") || tag.contains("feed"))) continue
            val h = Regex("href\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(m.value) ?: continue
            return h.groupValues[1]
        }
        return null
    }

    private fun download(url: String): Pair<String, String>? {
        val req = Request.Builder().url(url)
            .header("User-Agent", com.qingfeng.browser.core.Http.ua())
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/html, */*")
            .build()
        return try {
            feedClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                val cap = if (bytes.size > 5_000_000) bytes.copyOf(5_000_000) else bytes
                String(cap, Charsets.UTF_8) to resp.request.url.toString()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun feedTitle(xml: String): String {
        val p = Xml.newPullParser()
        try {
            p.setInput(StringReader(xml))
            var depth = 0
            var event = p.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        depth++
                        if (depth == 3 && p.name.equals("title", true)) return p.nextText().trim()
                    }
                }
                event = p.next()
            }
        } catch (_: Exception) {
        }
        return ""
    }

    /** 解析 RSS 2.0 / Atom / RDF。baseUrl 用于补齐封面与文章链接的相对地址。 */
    fun parse(xml: String, baseUrl: String = ""): List<RssItem>? {
        val p = Xml.newPullParser()
        try {
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            p.setInput(StringReader(xml))
        } catch (_: Exception) {
            return null
        }
        val out = ArrayList<RssItem>()
        var rootSeen = false
        val itemTags = setOf("item", "entry")
        try {
            var event = p.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    if (!rootSeen) {
                        rootSeen = true
                    } else if (p.name in itemTags) {
                        readItem(p, baseUrl)?.let { out.add(it) }
                    }
                }
                event = p.next()
            }
        } catch (e: Exception) {
            if (out.isEmpty()) return null
        }
        return out
    }

    private fun readItem(p: XmlPullParser, baseUrl: String): RssItem? {
        var title = ""
        var link = ""
        var time = 0L
        var desc = ""
        var descRaw = ""
        var image = ""
        var imageBase = baseUrl
        var end = false
        val depth = p.depth
        try {
            while (!end) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = p.name.lowercase()
                        val type = p.getAttributeValue(null, "type").orEmpty().lowercase()
                        val rel = p.getAttributeValue(null, "rel").orEmpty().lowercase()
                        val attrUrl = p.getAttributeValue(null, "url")
                            ?: p.getAttributeValue(null, "href")
                        // RSS enclosure、media:content/thumbnail、itunes:image、Atom enclosure。
                        if (image.isBlank() && attrUrl != null && attrUrl.isNotBlank()) {
                            val looksImage = type.startsWith("image/") ||
                                tag.contains("thumbnail") || tag.contains("image") ||
                                tag == "enclosure" || tag.contains("media:content") ||
                                (tag == "link" && rel == "enclosure")
                            if (looksImage) image = resolveUrl(baseUrl, attrUrl)
                        }
                        if (p.depth == depth + 1) {
                            when (tag) {
                                "title" -> title = clean(p.nextText())
                                "link" -> {
                                    if (rel == "enclosure") {
                                        if (attrUrl != null && image.isBlank()) image = resolveUrl(baseUrl, attrUrl)
                                    } else if (rel.isEmpty() || rel == "alternate") {
                                        if (attrUrl != null && attrUrl.isNotEmpty()) link = attrUrl
                                        else {
                                            val t = p.nextText().trim()
                                            if (link.isEmpty()) link = t
                                        }
                                    }
                                }
                                "guid", "id" -> {
                                    val t = p.nextText().trim()
                                    if (link.isEmpty() && (t.startsWith("http://") || t.startsWith("https://"))) link = t
                                }
                                "description", "summary", "content", "content:encoded" -> {
                                    val t = p.nextText()
                                    descRaw = t
                                    desc = clean(t)
                                    if (image.isBlank()) firstImage(t)?.let { image = resolveUrl(baseUrl, it) }
                                }
                                "pubdate", "published", "updated", "dc:date", "date" -> {
                                    val t = parseTime(p.nextText().trim())
                                    if (t > time) time = t
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> if (p.depth == depth) end = true
                }
                if (!end) p.next()
            }
        } catch (_: Exception) {
            end = true
        }
        if (title.isEmpty() && link.isEmpty()) return null
        link = resolveUrl(baseUrl, link)
        imageBase = link.ifBlank { baseUrl }
        if (image.isNotBlank()) image = resolveUrl(imageBase, image)
        if (desc.isBlank() && descRaw.isNotBlank()) desc = clean(descRaw)
        return RssItem(0, title.ifEmpty { link }, link, time, desc, image)
    }

    /** 从 HTML 摘要中抓第一张图，兼容 data-src 与懒加载属性。 */
    private fun firstImage(html: String): String? {
        val re = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
        for (m in re.findAll(html)) {
            val tag = m.value
            val src = Regex("(?:data-src|data-original|src)\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.get(1)
            if (!src.isNullOrBlank() && !src.startsWith("data:")) return src
        }
        return null
    }

    private fun resolveUrl(base: String, url: String): String {
        val raw = url.trim()
        if (raw.isBlank()) return ""
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        return try {
            java.net.URI(base).resolve(raw).toString()
        } catch (_: Exception) {
            raw
        }
    }

    private fun clean(s: String?): String {
        if (s == null) return ""
        return s.replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
            .replace(Regex("\\s+"), " ").trim()
    }

    private val timeFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm Z",
        "dd MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm Z", "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
        "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss.SSS", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd",
    )

    fun parseTime(s: String): Long {
        if (s.isEmpty()) return 0L
        var t = s
        if (t.endsWith("Z")) t = t.dropLast(1) + "+0000"
        Regex("([+-]\\d{2}):(\\d{2})$").find(t)?.let { m -> t = t.replaceRange(m.range, m.groupValues[1] + m.groupValues[2]) }
        for (f in timeFormats) {
            try {
                val df = SimpleDateFormat(f, Locale.US)
                df.isLenient = false
                return df.parse(t)?.time ?: continue
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    /** 合并后的文章列表，最新在前 */
    fun merged(): List<RssItem> = _items.value.values.flatten().sortedByDescending { it.time }
}
