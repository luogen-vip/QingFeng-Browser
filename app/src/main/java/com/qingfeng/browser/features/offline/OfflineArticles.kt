package com.qingfeng.browser.features.offline

import android.webkit.CookieManager
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.features.packer.OfflineSnapshot
import com.qingfeng.browser.features.reader.Reader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 离线正文缓存：保存阅读模式提取出的标题和正文，没网时也能打开。 */
object OfflineArticles {
    data class Item(
        val id: Long,
        val title: String,
        val url: String,
        val time: Long,
        val paragraphs: List<String>,
        /** text=阅读模式正文；page=整页静态快照 */
        val kind: String = "text",
        /** page 时保存的 index.html 相对应用 files 目录的路径 */
        val file: String = "",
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
                    o.optString("kind", "text").ifBlank { "text" },
                    o.optString("file", ""),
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
                put("kind", it.kind)
                put("file", it.file)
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
            // 同 URL 只覆盖同类型：正文和网页快照可以同时保留，不再互相删掉。
            val old = all().filterNot { it.url == url && it.kind == "text" }
            withContext(Dispatchers.IO) { write(listOf(item) + old) }
            Toasts.show(L("已离线保存正文：%s").format(item.title.take(30)))
        }
    }

    /** 保存整页静态快照：抓取主页、样式、脚本和图片，改写成本地相对路径。 */
    fun savePage(tabId: Int) {
        val url = Tabs.byId(tabId)?.page?.url.orEmpty()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            Toasts.show(L("当前页面不是可缓存的网页"))
            return
        }
        Toasts.show(L("正在抓取网页，完成后可在离线缓存里打开"))
        AppScope.launch {
            // 优先保存 WebView 当前真正渲染出来的 DOM：登录态、动态内容、懒加载后的文字都在里面，
            // 直接重新请求 URL 很容易拿到登录页、验证码页或空壳页。
            val domHtml = runCatching {
                Tabs.evalJs(tabId, "(function(){try{return document.documentElement.outerHTML}catch(e){return ''}})()")
            }.getOrNull()?.let { raw ->
                runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw
            }?.takeIf { it.contains("<html", true) || it.contains("<body", true) }
            val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
            val result = withContext(Dispatchers.IO) {
                runCatching { OfflineSnapshot.capture(url, domHtml, cookie, url) }.getOrNull()
            }
            if (result == null || result.files.isEmpty() || result.files["index.html"] == null) {
                Toasts.show(L("网页抓取失败；可以改用“离线保存正文”"))
                return@launch
            }
            val id = System.currentTimeMillis()
            val dir = File(App.ctx.filesDir, "offline_pages/$id")
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    dir.mkdirs()
                    result.files.forEach { (name, bytes) ->
                        val out = File(dir, name)
                        out.parentFile?.mkdirs()
                        out.writeBytes(bytes)
                    }
                    true
                }.getOrDefault(false)
            }
            if (!ok) {
                dir.deleteRecursively()
                Toasts.show(L("网页快照写入失败，请检查存储空间"))
                return@launch
            }
            val title = Tabs.byId(tabId)?.page?.title.orEmpty().ifBlank { L("离线网页") }
            val item = Item(id, title, url, id, emptyList(), "page", "offline_pages/$id/index.html")
            val old = all().filterNot { it.url == url && it.kind == "page" }
            write(listOf(item) + old)
            Toasts.show(L("已离线保存网页：%s").format(title.take(30)))
        }
    }

    fun remove(id: Long) {
        deleteSnapshot(id)
        write(all().filterNot { it.id == id })
    }

    fun clear() {
        all().forEach { deleteSnapshot(it.id) }
        sp().edit().remove(KEY).apply()
    }

    private fun deleteSnapshot(id: Long) {
        runCatching { File(App.ctx.filesDir, "offline_pages/$id").deleteRecursively() }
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
