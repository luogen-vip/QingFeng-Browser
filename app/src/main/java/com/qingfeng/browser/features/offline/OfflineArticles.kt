package com.qingfeng.browser.features.offline

import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.features.reader.Reader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 离线正文缓存：保存阅读模式提取出的标题和正文，没网时也能打开。 */
object OfflineArticles {
    data class Item(
        val id: Long,
        val title: String,
        val url: String,
        val time: Long,
        val paragraphs: List<String>,
    )

    private const val PREF = "offline_articles"
    private const val KEY = "items"
    private const val MAX = 50

    private fun sp() = App.ctx.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE)

    fun all(): List<Item> {
        val raw = sp().getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Item>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ps = o.optJSONArray("paragraphs") ?: JSONArray()
                val list = ArrayList<String>()
                for (j in 0 until ps.length()) ps.optString(j).takeIf { it.isNotBlank() }?.let { list.add(it) }
                out += Item(
                    o.optLong("id"), o.optString("title"), o.optString("url"), o.optLong("time"), list,
                )
            }
            out
        } catch (_: Exception) { emptyList() }
    }

    fun get(id: Long): Item? = all().firstOrNull { it.id == id }

    private fun write(items: List<Item>) {
        val arr = JSONArray()
        for (it in items.take(MAX)) {
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("title", it.title)
                put("url", it.url)
                put("time", it.time)
                put("paragraphs", JSONArray(it.paragraphs))
            })
        }
        sp().edit().putString(KEY, arr.toString()).apply()
    }

    /** 保存当前网页正文；页面没有可读正文时不写入空条目。 */
    fun save(tabId: Int) {
        AppScope.launch {
            val raw = try { Tabs.evalJs(tabId, Reader.EXTRACTION_JS) } catch (_: Exception) { null }
            val parsed = parse(raw)
            if (parsed.second.isEmpty()) {
                Toasts.show(L("没有提取到正文，可能是视频页、登录页或纯图片页"))
                return@launch
            }
            val url = Tabs.byId(tabId)?.page?.url.orEmpty()
            val id = System.currentTimeMillis()
            val item = Item(id, parsed.first.ifBlank { L("离线文章") }, url, id, parsed.second)
            val old = all().filterNot { it.url == url && it.title == item.title }
            withContext(Dispatchers.IO) { write(listOf(item) + old) }
            Toasts.show(L("已离线保存正文：%s").format(item.title.take(30)))
        }
    }

    fun remove(id: Long) {
        write(all().filterNot { it.id == id })
    }

    fun clear() {
        sp().edit().remove(KEY).apply()
    }

    private fun parse(raw: String?): Pair<String, List<String>> {
        if (raw.isNullOrBlank()) return "" to emptyList()
        return try {
            var obj = try { JSONObject(raw) } catch (_: Exception) { null }
            if (obj == null) {
                val text = JSONObject("{\"v\":$raw}").optString("v")
                obj = JSONObject(text)
            }
            val arr = obj?.optJSONArray("paragraphs") ?: JSONArray()
            val list = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val p = arr.optString(i).trim()
                if (p.isNotEmpty()) list += p
            }
            obj?.optString("title").orEmpty() to list
        } catch (_: Exception) { "" to emptyList() }
    }
}
