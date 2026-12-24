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
    val pendingProceed = ConcurrentHashMap<String, () -> Unit>()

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
        if ((p.webView == null)) {
            Engine.newWebView(tab, p)
            lastUsed[tab.id] = System.currentTimeMillis()
            trimWebViews()
            // 极端情况下（后台标签同时创建多个 WebView）刚创建的页面可能被回收，
            // 这里兜底重建，避免 return p.webView!! 直接空指针崩溃。
            if (p.webView == null) Engine.newWebView(tab, p)
        }
        lastUsed[tab.id] = System.currentTimeMillis()
        return p.webView!!
    }

    private fun trimWebViews() {
        // WebView 很吃内存；按“页面”而不是“标签”计数，分屏标签也不会绕过上限。
        // 保留当前标签和最近使用的页面，其余保存状态后销毁，切回时再恢复。
        val alive = all().flatMap { t -> t.allPages().map { p -> t to p } }.filter { it.second.webView != null }
        if (alive.size <= 6) return
        val victims = alive.filter { it.first.id != currentId.value && !Listen.isHost(it.first.id) }
            .sortedBy { lastUsed[it.first.id] ?: 0L }
        for ((t, p) in victims.take(alive.size - 6)) {
            if (p.webView == null) continue
            val wv = p.webView!!
            val index = t.allPages().indexOf(p)
            // 先保存内核状态，再销毁并置空；否则切回标签时会复用一个已 destroy 的 WebView。
            val key = "w${t.id}_$index"
            saveWebViewState(com.qingfeng.browser.core.App.ctx, p, key)
            try { wv.stopLoading(); wv.destroy() } catch (_: Exception) { }
            p.webView = null
            p.pendingRestore = key
            p.loading = false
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
        page.errorLoading = false
        page.url = url
        page.loading = true
        page.progress = 0.03f
        wv.loadUrl(url)
    }

    /** 地址栏提交：有分屏且刚从“分屏”入口进入时加载到右侧，否则加载当前面板。 */
    fun loadActive(tab: Tab, url: String) {
        val toSplit = tab.splitActive && tab.split != null
        load(tab, url, split = toSplit)
        if (toSplit) tab.splitActive = false
    }

    /** 从外部（搜索键/分享）进入：纯文本走搜索，网址直接打开。 */
    fun openInput(input: String) {
        val clean = input.trim()
        if (clean.isEmpty()) return
        val n = com.qingfeng.browser.core.normalizeInput(clean)
        val target = if (n.startsWith("search:")) {
            val term = n.removePrefix("search:")
            com.qingfeng.browser.core.App.settings.value.engine().url.replace("{q}", android.net.Uri.encode(term))
        } else n
        openUrl(target)
    }

    /** 重试当前出错页面（错误页上的“重新加载”与工具栏刷新共用）。 */
    fun retry(page: PageState) {
        val target = page.failedUrl.ifBlank { page.url }
        if (target.isBlank() || page.webView == null) return
        // 用户主动点“重新加载”本身就是一次明确放行：风险页不能再次被同一规则拦住，
        // 否则表现就是点重载后一直白屏，连地址栏搜索也像失效了。
        if (page.errorPage == "malware") {
            com.qingfeng.browser.features.ads.MalwareGuard.allowOnce(target)
        }
        // 不清掉 errorPage：先保留内置错误盖层，等新页面真正加载完成再撤掉，
        // 否则会露出 WebView 自带的 Chromium 错误页，表现为“点重新加载闪一下系统错误页”。
        page.errorLoading = true
        page.loading = true
        page.progress = 0.03f
        page.webView!!.loadUrl(target)
    }

    /** 打开地址；按设置决定是否新建标签 */
    fun openUrl(url: String, newTab: Boolean = false, incognito: Boolean? = null) {
        var clean = url.trim()
        if (clean.isEmpty()) return
        if (clean.startsWith("search:")) {
            val term = clean.removePrefix("search:")
            clean = com.qingfeng.browser.core.App.settings.value.engine().url.replace("{q}", android.net.Uri.encode(term))
        }
        val cur = current
        if (newTab || cur == null || (incognito != null && incognito != cur.incognito)) {
            newTab(clean, incognito ?: incognitoMode.value)
        } else {
            // 如果当前标签开着分屏，要加载到正在显示的面板，否则会写进被遮住的主面板，
            // 用户看到的就是“点了链接没反应”。
            loadActive(cur, clean)
        }
    }

    fun closeTab(id: Int, keepEmpty: Boolean = true, force: Boolean = false) {
        val tab = byId(id) ?: return
        if (tab.locked && !force) {
            com.qingfeng.browser.core.Toasts.show(com.qingfeng.browser.core.L("这个标签已锁定，先解锁再关闭"))
            return
        }
        // 音源 WebView 即将销毁，先结束收听，避免界面继续向已 destroy 的 WebView 发命令。
        Listen.stopIfTab(id)
        AutoRefresh.stop(id)
        com.qingfeng.browser.features.passwords.PasswordAutofill.dropTab(id)
        val flow = listFlow(tab.incognito)
        val list = flow.value
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        Tabs.pendingProceed.keys.removeIf { it.startsWith("$id:") }
        for (p in tab.allPages()) {
            try { p.webView?.let { it.stopLoading(); it.destroy() } } catch (_: Exception) { }
            p.webView = null
        }
        val remaining = list.filter { it.id != id }
        flow.value = remaining
        if (currentId.value == id) {
            val next = remaining.getOrNull(minOf(idx, remaining.size - 1))
            currentId.value = next?.id ?: -1
        }
        if (tab.incognito && incognito.value.isEmpty()) IncognitoCleaner.cleanup()
        if (currentId.value == -1 && !tab.incognito && keepEmpty) {
            // 普通标签全部关闭：回到普通模式新建一个
            incognitoMode.value = false
            if (normal.value.isEmpty()) newTab()
        }
        if (currentId.value == -1 && tab.incognito && incognitoMode.value) {
            incognitoMode.value = false
            if (normal.value.isEmpty()) {
                if (keepEmpty) newTab()
            } else currentId.value = normal.value.last().id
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
        val list = if (on) incognito.value else normal.value
        currentId.value = list.lastOrNull()?.id ?: newTab(incognito = on).id
    }

    fun closeAllIncognito() {
        for (t in incognito.value.toList()) closeTab(t.id, keepEmpty = false)
        incognitoMode.value = false
        currentId.value = normal.value.lastOrNull()?.id ?: -1
        scheduleSave()
    }

    fun closeAllNormal() {
        for (t in normal.value.toList()) closeTab(t.id, keepEmpty = false)
        if (currentId.value == -1) {
            val other = incognito.value.lastOrNull()?.id
            if (other != null) {
                incognitoMode.value = true
                currentId.value = other
            } else {
                // 全部关闭后不能留下 currentId=-1 的空壳，否则 UI 只剩底栏/黑屏。
                incognitoMode.value = false
                currentId.value = newTab().id
            }
        }
    }

    fun postAction(id: Int, block: (PageState) -> Unit) {
        val t = byId(id) ?: return
        block(t.page)
    }

    /** 查找 */
    fun find(tab: Tab, query: String) {
        if ((tab.page.webView == null)) return
        if (query.isEmpty()) { tab.page.webView!!.clearMatches(); tab.page.findActive = false; tab.page.findCount = 0; return }
        tab.page.webView!!.findAllAsync(query)
    }

    fun findNext(tab: Tab, forward: Boolean) {
        if ((tab.page.webView != null)) tab.page.webView!!.findNext(forward)
    }

    suspend fun evalJs(tabId: Int, js: String): String? = withContext(Dispatchers.Main) {
        val t = byId(tabId) ?: return@withContext null
        if ((t.page.webView == null) || t.showHome) return@withContext null
        evalOn(t.page.webView!!, js)
    }

    suspend fun evalOn(wv: WebView, js: String): String? = suspendCancellableCoroutine { c ->
        try {
            wv.evaluateJavascript(js) { r -> if (c.isActive) c.resume(r) }
        } catch (e: Exception) { if (c.isActive) c.resume(null) }
    }

    fun withWebView(tabId: Int, block: (WebView) -> Unit) {
        val t = byId(tabId) ?: return
        if ((t.page.webView == null)) return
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
        val ctx = com.qingfeng.browser.core.App.ctx
        // WebView.saveState 必须在主线程调用；状态很小，序列化完再交给 IO 写文件。
        com.qingfeng.browser.core.AppScope.launch(Dispatchers.Main) { writeState(ctx) }
    }

    private suspend fun writeState(ctx: Context) {
        try {
            val arr = JSONArray()
            for (t in normal.value) {
                val o = JSONObject()
                o.put("id", t.id).put("url", t.main.url).put("title", t.main.title).put("home", t.showHome)
                o.put("splitUrl", t.split?.url ?: "").put("splitActive", t.splitActive)
                o.put("splitVertical", t.splitVertical).put("splitSwapped", t.splitSwapped)
                o.put("splitRatio", t.splitRatio)
                o.put("inc", t.incognito)
                arr.put(o)
                saveWebViewState(ctx, t.main, "w${t.id}_0")
                t.split?.let { saveWebViewState(ctx, it, "w${t.id}_1") }
            }
            val root = JSONObject().put("current", currentId.value).put("seq", seq).put("tabs", arr)
            withContext(Dispatchers.IO) { stateFile(ctx).writeText(root.toString()) }
        } catch (_: Exception) { }
    }

    private fun saveWebViewState(ctx: Context, p: PageState, name: String) {
        if ((p.webView == null) || p.errorPage != null) return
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
            val savedSeq = root.optInt("seq", 0)
            val arr = root.optJSONArray("tabs") ?: return
            val savedIds = HashSet<Int>()
            for (i in 0 until arr.length()) savedIds.add(arr.getJSONObject(i).optInt("id"))
            try {
                webStateDir(ctx).listFiles()?.forEach { f ->
                    val id = f.name.removePrefix("w").substringBefore('_').toIntOrNull()
                    if (id == null || id !in savedIds) f.delete()
                }
            } catch (_: Exception) { }
            val idMap = HashMap<Int, Int>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val oldId = o.optInt("id")
                val tab = Tab(++seq, false)
                idMap[oldId] = tab.id
                tab.main.url = o.optString("url")
                tab.main.title = o.optString("title")
                tab.showHome = o.optBoolean("home", true)
                if (o.optString("splitUrl").isNotBlank()) {
                    tab.split = PageState(tab.id, false)
                    tab.split!!.url = o.optString("splitUrl")
                    tab.splitActive = o.optBoolean("splitActive", false)
                    tab.splitVertical = o.optBoolean("splitVertical", false)
                    tab.splitSwapped = o.optBoolean("splitSwapped", false)
                    tab.splitRatio = o.optDouble("splitRatio", 0.5).toFloat().coerceIn(0.25f, 0.75f)
                }
                tab.main.pendingRestore = "w${oldId}_0"
                tab.split?.pendingRestore = "w${oldId}_1"
                normal.value = normal.value + tab
            }
            seq = maxOf(seq, savedSeq)
            val savedCurrent = root.optInt("current", -1)
            val mapped = idMap[savedCurrent]
            currentId.value = if (mapped != null && byId(mapped) != null) mapped else normal.value.lastOrNull()?.id ?: -1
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
        if (tab.showHome) return
        when (what) {
            // 先停止当前请求，避免返回后旧页面加载完成又把页面覆盖回来。
            "back" -> if (page.canBack) { page.webView?.stopLoading(); page.webView?.goBack() }
            "forward" -> if (page.canForward) { page.webView?.stopLoading(); page.webView?.goForward() }
            "reload" -> if (page.errorPage != null) retry(page)
            else if (page.loading) page.webView?.stopLoading()
            else page.webView?.reload()
            "stop" -> page.webView?.stopLoading()
        }
    }

    /** 应用实时设置变化 */
    fun onSettingsChanged() { Engine.applyRuntimeSettings() }

    fun detach(page: PageState) {
        try {
            val wv = page.webView ?: return
            (wv.parent as? android.view.ViewGroup)?.removeView(wv)
        } catch (_: Exception) { }
    }

    /** 把当前标签页的面板视图挂到容器 */
    fun attachCurrent(container: android.view.ViewGroup) {
        val tab = current ?: return
        val key = "${tab.id}|${tab.split != null}|${tab.splitVertical}|${tab.splitSwapped}|${System.identityHashCode(tab.main.webView)}|${System.identityHashCode(tab.split?.webView)}|${tab.showHome}"
        if (container.getTag(0x7f0f0001) == key) return
        container.setTag(0x7f0f0001, key)
        container.removeAllViews()
        if (tab.showHome) return
        if (tab.split == null) {
            val wv = ensureWebView(tab)
            restoreIfPending(tab, tab.main)
            if (wv.parent !== container) { (wv.parent as? android.view.ViewGroup)?.removeView(wv); container.addView(wv) }
        } else {
            val first = ensureWebView(tab, if (tab.splitSwapped) tab.split!! else tab.main)
            restoreIfPending(tab, if (tab.splitSwapped) tab.split!! else tab.main)
            val second = ensureWebView(tab, if (tab.splitSwapped) tab.main else tab.split!!)
            restoreIfPending(tab, if (tab.splitSwapped) tab.main else tab.split!!)
            val ctx = container.context
            val horizontal = !tab.splitVertical
            val row = android.widget.LinearLayout(ctx).apply {
                orientation = if (horizontal) android.widget.LinearLayout.HORIZONTAL else android.widget.LinearLayout.VERTICAL
            }
            val density = ctx.resources.displayMetrics.density
            val handlePx = (14 * density).toInt().coerceAtLeast(2)
            fun lp(weight: Float): android.widget.LinearLayout.LayoutParams =
                if (horizontal) android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.MATCH_PARENT, weight)
                else android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, weight)
            val w1 = tab.splitRatio.coerceIn(0.25f, 0.75f)
            val lp1 = lp(w1)
            val lp2 = lp(1f - w1)
            for (w in listOf(first, second)) {
                (w.parent as? android.view.ViewGroup)?.removeView(w)
            }
            row.addView(first, lp1)
            val handle = android.view.View(ctx).apply {
                val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                setBackgroundColor(if (night) 0xFF333A45.toInt() else 0xFFE1E5EB.toInt())
            }
            val hp = if (horizontal) android.widget.LinearLayout.LayoutParams(handlePx, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            else android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, handlePx)
            row.addView(handle, hp)
            row.addView(second, lp2)
            var startRatio = 0.5f
            var startPos = 0f
            handle.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        startRatio = tab.splitRatio
                        startPos = if (horizontal) e.rawX else e.rawY
                        true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val total = (if (horizontal) row.width else row.height).coerceAtLeast(1)
                        val delta = ((if (horizontal) e.rawX else e.rawY) - startPos) / total
                        val r = (startRatio + delta).coerceIn(0.25f, 0.75f)
                        lp1.weight = r
                        lp2.weight = 1f - r
                        tab.splitRatio = r
                        row.requestLayout()
                        true
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        scheduleSave()
                        true
                    }
                    else -> false
                }
            }
            container.addView(row)
        }
    }

    private fun restoreIfPending(tab: Tab, page: PageState) {
        val key = page.pendingRestore ?: return
        page.pendingRestore = null
        try {
            val f = File(webStateDir(com.qingfeng.browser.core.App.ctx), key)
            if (!f.exists() || f.length() == 0L) {
                if (page.url.isNotBlank()) page.webView!!.loadUrl(page.url)
                return
            }
            val parcel = android.os.Parcel.obtain()
            val bytes = f.readBytes()
            try { f.delete() } catch (_: Exception) { }
            parcel.unmarshall(bytes, 0, bytes.size)
            parcel.setDataPosition(0)
            val b = parcel.readBundle(javaClass.classLoader)
            parcel.recycle()
            if (b == null) {
                if (page.url.isNotBlank()) page.webView!!.loadUrl(page.url)
                return
            }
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
    fun openSplit(tab: Tab, vertical: Boolean = false) {
        if (tab.split == null) tab.split = PageState(tab.id, tab.incognito)
        tab.splitVertical = vertical
        tab.splitRatio = 0.5f
        tab.splitSwapped = false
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

    /** 交换分屏左右/上下面板（真实交换显示顺序，而不是只切换当前面板） */
    fun swapSplit(tab: Tab) {
        if (tab.split == null) return
        tab.splitSwapped = !tab.splitSwapped
        scheduleSave()
    }

    /** 关闭分屏面板 */
    fun closeSplit(tab: Tab) {
        val p = tab.split ?: return
        Listen.stopIfWebView(p.webView)
        try { p.webView?.let { it.stopLoading(); it.destroy() } } catch (_: Exception) { }
        p.webView = null
        tab.split = null
        tab.splitActive = false
        tab.splitVertical = false
        tab.splitSwapped = false
        tab.splitRatio = 0.5f
        // 关闭分屏后强制回到主面板。这里不再手动 remove/add WebView：
        // BrowserScreen 的 AndroidView key 会因 split 从有到无而重建容器，
        // attachCurrent 会自己把主 WebView 从旧父容器搬到新容器。
        // 两处同时搬迁会造成主 WebView 被挂到已销毁的旧容器上，表现为持续白屏。
        val main = tab.main
        if (main.url.isBlank()) {
            tab.showHome = true
        } else {
            tab.showHome = false
            ensureWebView(tab, main)
            // 不 reload 已加载过的主页面；reload 会把本来正常的内容清空并重新等待网络。
            main.errorPage = null
            main.errorLoading = false
        }
        BrowserUi.addressing.value = false
        BrowserUi.finding.value = false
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
        val query = Intent(i)
        // 查询时不要强制 package，否则某些应用会把自己的 Activity 误判成唯一结果。
        // startActivity 时仍使用原始 i（保留 intent:// 中的 package/scheme）。
        val resolved = ctx.packageManager.resolveActivity(query, PackageManager.MATCH_DEFAULT_ONLY)
        if (resolved != null && resolved.activityInfo != null) {
            pkg = resolved.activityInfo.packageName
            label = resolved.activityInfo.loadLabel(ctx.packageManager).toString()
            (resolved.activityInfo.loadIcon(ctx.packageManager) as? BitmapDrawable)?.bitmap?.let { icon = it }
        }
    } catch (_: Exception) { }
    return UiEvents.ExternalReq(url, label, icon, pkg, Intent(i))
}
