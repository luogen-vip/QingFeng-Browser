package com.qingfeng.browser.features.ads

import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.SearchEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** 搜索联想词。是否联网由调用方根据设置决定。 */
object Suggestions {
    private const val BAIDU_URL = "https://suggestion.baidu.com/su?wd=%s&ie=utf-8&json=1"

    suspend fun fetch(engine: SearchEngine, q: String): List<String> = withContext(Dispatchers.IO) {
        val query = q.trim()
        if (query.isEmpty() || engine.suggestUrl.isBlank()) return@withContext emptyList()
        try {
            val isBaidu = engine.key == "baidu" || engine.suggestUrl == "qf-baidu"
            val url = if (isBaidu) BAIDI_URL(query) else engine.suggestUrl.replace("{q}", URLEncoder.encode(query, "UTF-8"))
            val req = Request.Builder().url(url)
                .header("User-Agent", Http.ua())
                .header("Accept", "text/html,application/json,*/*")
                .build()
            Http.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val bytes = resp.body?.bytes() ?: return@withContext emptyList()
                val text = decode(bytes)
                if (isBaidu) parseBaidu(text) else parseGeneric(text)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun BAIDI_URL(q: String): String = BAIDU_URL.format(URLEncoder.encode(q, "UTF-8"))

    /** 接口通常返回 UTF-8；若含无效字符则按 GB18030 重解 */
    private fun decode(bytes: ByteArray): String {
        val utf = String(bytes, Charsets.UTF_8)
        if (!utf.contains('�')) return utf
        return try {
            String(bytes, charset("GB18030"))
        } catch (_: Exception) {
            utf
        }
    }

    /** `window.baidu.sug({"q":"..","g":[{"q":".."}]})` 或直接是 JSON；兼容 {"s":[...]} */
    internal fun parseBaidu(text: String): List<String> {
        val body = extractJson(text) ?: return emptyList()
        return try {
            val o = JSONObject(body)
            val out = ArrayList<String>()
            val s = o.optJSONArray("s")
            if (s != null) for (i in 0 until s.length()) s.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
            val g = o.optJSONArray("g")
            if (g != null) for (i in 0 until g.length()) g.optJSONObject(i)?.optString("q")?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            out.distinct()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Google/Firefox：["q",["a","b"]]；DuckDuckGo：["a","b"]；Bing：{"AS":{"Results":[{"Suggestion":".."}]}} */
    internal fun parseGeneric(text: String): List<String> {
        val body = extractJson(text.trim()) ?: return emptyList()
        return try {
            when (body[0]) {
                '[' -> {
                    val a = JSONArray(body)
                    if (a.length() >= 2 && a.opt(1) is JSONArray) {
                        val inner = a.getJSONArray(1)
                        (0 until inner.length()).mapNotNull { inner.optString(it).takeIf { s -> s.isNotBlank() } }
                    } else {
                        (0 until a.length()).mapNotNull { i ->
                            (a.opt(i) as? String)?.takeIf { s -> s.isNotBlank() }
                        }
                    }
                }
                '{' -> {
                    val results = JSONObject(body).optJSONObject("AS")?.optJSONArray("Results") ?: return emptyList()
                    (0 until results.length()).mapNotNull { results.optJSONObject(it)?.optString("Suggestion")?.takeIf { s -> s.isNotBlank() } }
                }
                else -> emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractJson(text: String): String? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (t[0] == '[' || t[0] == '{') return t
        val a = t.indexOf('(')
        val b = t.lastIndexOf(')')
        return if (a in 0 until b) t.substring(a + 1, b) else null
    }
}
