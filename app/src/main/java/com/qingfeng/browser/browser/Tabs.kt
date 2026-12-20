package com.qingfeng.browser.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** 供外部模块读取的标签页信息 */
class TabInfo(val id: Int, val title: String, val url: String, val incognito: Boolean, val active: Boolean)

val Tab.url: String get() = page.url
val Tab.title: String get() = page.title

/**
 * 标签页管理：普通标签与无痕标签完全隔离，普通标签状态可持久化。
 * 所有方法必须在主线程调用。
 */
object Tabs {
    var activity = WeakReference<Activity>(null)
    val normal = MutableStateFlow<List<Tab>>(emptyList())
    val incognito = MutableStateFlow<List<Tab>>(emptyList())
    val incognitoMode = MutableStateFlow(false)
    val currentId = MutableStateFlow(-1)
    val fullscreen = MutableStateFlow(-1)
    val pendingDownload = MutableStateFlow<PendingDownload?>(null)
    val pendingProceed = ConcurrentHashMap<Int, () -> Unit>()

    /** 当前显示首页的标签页需要加载的地址（由界面消费） */
    private var seq = 0
    private var restored = false
    private val lastUsed = HashMap<Int, Long>()
    private var saveJob: Runnable? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    fun all(): List<Tab> = normal.value + incognito.value
    fun byId(id: Int): Tab? = all().firstOrNull { it.id == id }
    val current: Tab? get() = byId(currentId.value)

    fun list(): List<TabInfo> = all().map { TabInfo(it.id, it.title.ifBlank { it.url }, it.url, it.incognito, it.id == currentId.value) }

    fun init(ctx: Context) {
        if (restored) return
        restored = true
        if (App_settings().startupPolicy == "restore") restore(ctx)
        if (normal.value.isEmpty() && incognito.value.isEmpty()) newTab()
    }

    private fun App_settings() = com.qingfeng.browser.core.App.settings.value

    private fun listFlow(inc: Boolean) = if (inc) incognito else normal

    fun currentList(): List<Tab> = listFlow(incognitoMode.value).value

    /** 确保标签页的 WebView 已创建 */
    fun ensureWebView(tab: Tab, page: PageState? = null): WebView {
        val p = page ?: tab.page
        if (!(p.webView!! != null)) {
            Engine.newWebView(tab, p)
            trimWebViews()
        }
        lastUsed[tab.id] = System.currentTimeMillis()
        return p.webView!!
    }

    private fun trimWebViews() {
        val alive = all().filter { (it.main.webView!! != null) }
        if (alive.size <= 12) return
        val victims = alive.filter { it.id != currentId.value }.sortedBy { lastUsed[it.id] ?: 0L }
        for (t in victims.take(alive.size - 10)) {
            for (p in t.allPages()) {
                if (!(p.webView!! != null)) continue
                try { p.webView!!.stopLoading(); p.webView!!.destroy() } catch (_: Exception) { }
            }
        }
    }

    fun newTab(url: String = "", incognito: Boolean = false, background: Boolean = false): Tab {
        val tab = Tab(++seq, incognito)
        val flow = listFlow(incognito)
        flow.value = flow.value + tab
        if (!background) {
            incognitoMode.value = incognito
            currentId.value = tab.id
        }
        if (url.isNotBlank()) load(tab, url)
        scheduleSave()
        return tab
    }

    /** 在指定标签页加载地址；标签页当前面板加载 */
    fun load(tab: Tab, url: String, split: Boolean = false) {
        if (split && tab.split == null) tab.split = PageState(tab.id, tab.incognito)
        val page = if (split) tab.split!! else tab.main
        val wv = ensureWebView(tab, page)
        tab.showHome = false
        if (split) tab.splitActive = true
        page.errorPage = null
        page.url = url
        if (url.startsWith("file://")) {
            wv.loadUrl(url)
        } else {
            wv.loadUrl(url)
        }
    }

    /** 打开地址；按设置决定是否新建标签 */
    fun openUrl(url: String, newTab: Boolean = false, incognito: Boolean? = null) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        val cur = current
        if (newTab || cur == null || (incognito != null && incognito != cur.incognito)) {
            newTab(clean, incognito ?: incognitoMode.value)
        } else {
            load(cur, clean)
        }
    }

    fun closeTab(id: Int) {
        val tab = byId(id) ?: return
        val flow = listFlow(tab.incognito)
        val list = flow.value
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        for (p in tab.allPages()) {
            try { if ((p.webView!! != null)) { p.webView!!.stopLoading(); p.webView!!.destroy() } } catch (_: Exception) { }
        }
        val remaining = list.filter { it.id != id }
        flow.value = remaining
        if (currentId.value == id) {
            val next = remaining.getOrNull(minOf(idx, remaining.size - 1))
            currentId.value = next?.id ?: -1
        }
        if (tab.incognito && incognito.value.isEmpty()) IncognitoCleaner.cleanup()
        if (currentId.value == -1 && !tab.incognito) {
            // 普通标签全部关闭：回到普通模式新建一个
            incognitoMode.value = false
            if (normal.value.isEmpty()) newTab()
        }
        if (currentId.value == -1 && tab.incognito && incognitoMode.value) {
            incognitoMode.value = false
            if (normal.value.isEmpty()) newTab() else currentId.value = normal.value.last().id
        }
        scheduleSave()
    }

    fun selectTab(id: Int) {
        val t = byId(id) ?: return
        incognitoMode.value = t.incognito
        currentId.value = id
        lastUsed[id] = System.currentTimeMillis()
    }

    fun setIncognitoMode(on: Boolean) {
        if (on == incognitoMode.value) return
        incognitoMode.value = on
        val list = currentList()
        currentId.value = list.lastOrNull()?.id ?: newTab(incognito = true).id
        if (!on && currentId.value == -1) currentId.value = normal.value.lastOrNull()?.id ?: newTab().id
    }

    fun closeAllIncognito() {
        for (t in incognito.value.toList()) closeTab(t.id)
        incognitoMode.value = false
        currentId.value = normal.value.lastOrNull()?.id ?: newTab().id
        scheduleSave()
    }

    fun closeAllNormal() {
        for (t in normal.value.toList()) closeTab(t.id)
    }

    fun postAction(id: Int, block: (PageState) -> Unit) {
        val t = byId(id) ?: return
        block(t.page)
    }

    /** 查找 */
    fun find(tab: Tab, query: String) {
        if (!(tab.page.webView!! != null)) return
        if (query.isEmpty()) { tab.page.webView!!.clearMatches(); tab.page.findActive = false; tab.page.findCount = 0; return }
        tab.page.webView!!.findAllAsync(query)
    }

    fun findNext(tab: Tab, forward: Boolean) {
        if ((tab.page.webView!! != null)) tab.page.webView!!.findNext(forward)
    }

    suspend fun evalJs(tabId: Int, js: String): String? = withContext(Dispatchers.Main) {
        val t = byId(tabId) ?: return@withContext null
        if (!(t.page.webView!! != null) || t.showHome) return@withContext null
        evalOn(t.page.webView!!, js)
    }

    suspend fun evalOn(wv: WebView, js: String): String? = suspendCancellableCoroutine { c ->
        try {
            wv.evaluateJavascript(js) { r -> if (c.isActive) c.resume(r) }
        } catch (e: Exception) { if (c.isActive) c.resume(null) }
    }

    fun withWebView(tabId: Int, block: (WebView) -> Unit) {
        val t = byId(tabId) ?: return
        if (!(t.page.webView!! != null)) return
        try { block(t.page.webView!!) } catch (_: Exception) { }
    }

    fun scheduleSave() {
        if (saveJob != null) return
        saveJob = Runnable { saveJob = null; saveState() }.also { handler.postDelayed(it, 800) }
    }

    // ---------- 状态持久化（仅普通标签） ----------

    private fun stateFile(ctx: Context): File = File(ctx.filesDir, "tabs_state.json")
    private fun webStateDir(ctx: Context): File = File(ctx.cacheDir, "web_state").apply { mkdirs() }

    fun saveState() {
        if (incognitoMode.value) return
        val ctx = com.qingfeng.browser.core.App.ctx
        com.qingfeng.browser.core.AppScope.launch(Dispatchers.IO) { writeState(ctx) }
    }

    private fun writeState(ctx: Context) {
        try {
            val arr = JSONArray()
            for (t in normal.value) {
                val o = JSONObject()
                o.put("id", t.id).put("url", t.main.url).put("title", t.main.title).put("home", t.showHome)
                o.put("splitUrl", t.split?.url ?: "").put("splitActive", t.splitActive)
                o.put("inc", t.incognito)
                arr.put(o)
                saveWebViewState(ctx, t.main, "w${t.id}_0")
                t.split?.let { saveWebViewState(ctx, it, "w${t.id}_1") }
            }
            val root = JSONObject().put("current", currentId.value).put("seq", seq).put("tabs", arr)
            val f = stateFile(ctx)
            f.writeText(root.toString())
        } catch (_: Exception) { }
    }

    private fun saveWebViewState(ctx: Context, p: PageState, name: String) {
        if (!(p.webView!! != null) || p.errorPage != null) return
        try {
            val b = Bundle()
            val saved = p.webView!!.saveState(b) ?: return
            val parcel = android.os.Parcel.obtain()
            parcel.writeBundle(b)
            val bytes = parcel.marshall()
            parcel.recycle()
            File(webStateDir(ctx), name).writeBytes(bytes)
        } catch (_: Exception) { }
    }

    private fun restore(ctx: Context) {
        try {
            val f = stateFile(ctx)
            if (!f.exists()) return
            val root = JSONObject(f.readText())
            seq = root.optInt("seq", 0)
            val arr = root.optJSONArray("tabs") ?: return
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val tab = Tab(++seq, false)
                tab.main.url = o.optString("url")
                tab.main.title = o.optString("title")
                tab.showHome = o.optBoolean("home", true)
                if (o.optString("splitUrl").isNotBlank()) {
                    tab.split = PageState(tab.id, false)
                    tab.split!!.url = o.optString("splitUrl")
                    tab.splitActive = o.optBoolean("splitActive", false)
                }
                tab.main.pendingRestore = "w${o.optInt("id")}_0"
                tab.split?.pendingRestore = "w${o.optInt("id")}_1"
                normal.value = normal.value + tab
            }
            val cur = root.optInt("current", -1)
            currentId.value = if (byId(cur) != null) cur else normal.value.lastOrNull()?.id ?: -1
            if (normal.value.isEmpty()) newTab()
        } catch (_: Exception) {
        }
    }

    /** Activity 进入后台时保存 */
    fun onStop() {
        for (t in all()) lastUsed[t.id] = lastUsed[t.id] ?: System.currentTimeMillis()
        saveState()
    }

    /** 用户主动退出应用 */
    fun exitApp() {
        if (App_settings().exitPolicy == "close") {
            closeAllNormal()
        }
        closeAllIncognito()
        saveState()
    }

    /** 页面状态切换（前进后退刷新）后由界面调用 */
    fun nav(tab: Tab, what: String) {
        val page = tab.page
        if (!(page.webView!! != null) || tab.showHome) return
        when (what) {
            "back" -> if (page.canBack) page.webView!!.goBack()
            "forward" -> if (page.canForward) page.webView!!.goForward()
            "reload" -> if (page.loading) page.webView!!.stopLoading() else page.webView!!.reload()
            "stop" -> page.webView!!.stopLoading()
        }
    }

    /** 应用实时设置变化 */
    fun onSettingsChanged() { Engine.applyRuntimeSettings() }

    fun detach(page: PageState) {
        try {
            val wv = page.webView!!
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
        } catch (_: Exception) { }
    }

    /** 把当前标签页的面板视图挂到容器 */
    fun attachCurrent(container: android.view.ViewGroup) {
        val tab = current ?: return
        val key = "${tab.id}|${tab.split != null}|${tab.showHome}"
        if (container.getTag(0x7f0f0001) == key) return
        container.setTag(0x7f0f0001, key)
        container.removeAllViews()
        if (tab.showHome) return
        if (tab.split == null) {
            val wv = ensureWebView(tab)
            restoreIfPending(tab, tab.main)
            if (wv.parent !== container) { (wv.parent as? android.view.ViewGroup)?.removeView(wv); container.addView(wv) }
        } else {
            val left = ensureWebView(tab, tab.main)
            restoreIfPending(tab, tab.main)
            val right = ensureWebView(tab, tab.split!!)
            restoreIfPending(tab, tab.split!!)
            val row = android.widget.LinearLayout(container.context).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
            for (w in listOf(left, right)) {
                (w.parent as? android.view.ViewGroup)?.removeView(w)
                row.addView(w, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            }
            container.addView(row)
        }
    }

    private fun restoreIfPending(tab: Tab, page: PageState) {
        val key = page.pendingRestore ?: return
        page.pendingRestore = null
        try {
            val f = File(webStateDir(com.qingfeng.browser.core.App.ctx), key)
            if (!f.exists() || f.length() == 0L) return
            val parcel = android.os.Parcel.obtain()
            val bytes = f.readBytes()
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            val b = parcel.readBundle(javaClass.classLoader) ?: return
            parcel.recycle()
            val rs = page.webView!!.restoreState(b)
            if (rs == null) {
                if (page.url.isNotBlank()) page.webView!!.loadUrl(page.url)
            } else {
                page.canBack = page.webView!!.canGoBack()
                page.canForward = page.webView!!.canGoForward()
            }
        } catch (_: Exception) {
            if (page.url.isNotBlank()) page.webView!!.loadUrl(page.url)
        }
    }

    /** 开启分屏：在当前标签页创建第二个面板 */
    fun openSplit(tab: Tab) {
        if (tab.split == null) tab.split = PageState(tab.id, tab.incognito)
        tab.splitActive = true
        tab.showHome = false
        if (tab.main.url.isBlank()) {
            ensureWebView(tab, tab.main)
            tab.main.webView!!.loadData("<html><body style='background:#fff'></body></html>", "text/html", "utf-8")
        }
        ensureWebView(tab, tab.split!!)
        BrowserUi.addressInitial.value = ""
        BrowserUi.addressing.value = true
    }

    /** 关闭分屏面板 */
    fun closeSplit(tab: Tab) {
        val p = tab.split ?: return
        try { if ((p.webView!! != null)) { p.webView!!.stopLoading(); p.webView!!.destroy() } } catch (_: Exception) { }
        tab.split = null
        tab.splitActive = false
        scheduleSave()
    }

    /** 新建无痕标签并切换到无痕列表 */
    fun newIncognito() {
        incognitoMode.value = true
        newTab(incognito = true)
    }
}

/** 解析外部应用信息 */
fun resolveExternal(i: Intent, url: String): UiEvents.ExternalReq {
    val ctx = com.qingfeng.browser.core.App.ctx
    var label = ""
    var icon: android.graphics.Bitmap? = null
    var pkg: String? = null
    try {
        val resolved = ctx.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        if (resolved != null && resolved.activityInfo != null) {
            pkg = resolved.activityInfo.packageName
            label = resolved.activityInfo.loadLabel(ctx.packageManager).toString()
            (resolved.activityInfo.loadIcon(ctx.packageManager) as? BitmapDrawable)?.bitmap?.let { icon = it }
        }
    } catch (_: Exception) { }
    return UiEvents.ExternalReq(url, label, icon, pkg)
}
