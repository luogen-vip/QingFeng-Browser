package com.qingfeng.browser.browser

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.BuiltinFonts
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.PageScripts
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.WebMessages
import com.qingfeng.browser.core.evalJs
import com.qingfeng.browser.core.hostOf
import com.qingfeng.browser.core.jsString
import com.qingfeng.browser.core.sha1
import com.qingfeng.browser.features.downloads.Downloads
import com.qingfeng.browser.features.history.History
import com.qingfeng.browser.features.permissions.SitePermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** 网页安全状态 */
enum class Security { NONE, HTTP, HTTPS, INSECURE }

data class NetEntry(val time: Long, val method: String, val url: String, val type: String)

/** 一个网页面板（标签页可有左右两个） */
class PageState(val tabId: Int, val incognito: Boolean) {
    var webView: WebView? = null
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var originalUrl by mutableStateOf("")
    var progress by mutableFloatStateOf(0f)
    var loading by mutableStateOf(false)
    var canBack by mutableStateOf(false)
    var canForward by mutableStateOf(false)
    var security by mutableStateOf(Security.NONE)
    var favicon: Bitmap? by mutableStateOf(null)
    /** 正在显示错误页 / 拦截页 */
    var errorPage by mutableStateOf<String?>(null)
    /** 正在加载内置错误页，期间的 onPageStarted/Finished 不应清掉错误状态 */
    var errorLoading by mutableStateOf(false)
    /** 加载失败时真正要重试的地址（错误页本身是 data URL，不能直接 reload） */
    var failedUrl by mutableStateOf("")
    var fullscreenView: View? by mutableStateOf(null)
    var customViewCallback: WebChromeClient.CustomViewCallback? = null
    var findCount by mutableIntStateOf(0)
    var findActive by mutableStateOf(false)
    var findIndex by mutableIntStateOf(0)
    /** 待恢复的 WebView 状态文件名 */
    var pendingRestore: String? = null
    var reloadKey: String = ""
    val requests = java.util.concurrent.ConcurrentLinkedDeque<NetEntry>()
    val console = java.util.concurrent.ConcurrentLinkedDeque<String>()
    /** 网络层嗅到的视频/音频地址，按请求出现顺序保存；换页时清空。 */
    val mediaUrls = java.util.concurrent.ConcurrentLinkedDeque<SniffedMedia>()

    fun host(): String = hostOf(url)
    /** 分屏两个面板可能同时出现证书错误页，用面板身份而不是 tabId 作为待继续动作的键。 */
    fun proceedKey(): String = "$tabId:${System.identityHashCode(this)}"
}

class Tab(val id: Int, val incognito: Boolean) {
    val main = PageState(id, incognito)
    var split: PageState? by mutableStateOf(null)
    var splitActive by mutableStateOf(false)
    /** 分屏方向：true 为上下，false 为左右 */
    var splitVertical by mutableStateOf(false)
    /** 是否交换两个面板的显示顺序（不改变主/副面板承载的内容） */
    var splitSwapped by mutableStateOf(false)
    /** 左右分屏时左侧占比 / 上下分屏时上方占比 */
    var splitRatio by mutableStateOf(0.5f)
    /** 显示首页（空白页 / 快捷网站）而不是网页 */
    var showHome by mutableStateOf(true)
    var adCount by mutableIntStateOf(0)
    var readerActive by mutableStateOf(false)
    /** 锁定后不能误关；长按/总览里可解锁 */
    var locked by mutableStateOf(false)
    /** 单个标签静音：只静音网页媒体，不影响其他标签 */
    var muted by mutableStateOf(false)

    val page: PageState get() = if (splitActive && split != null) split!! else main
    val otherPage: PageState? get() = split?.let { if (splitActive) main else it }

    fun allPages(): List<PageState> = listOfNotNull(main, split)
}

/** 网页可调用的原生桥 */
class WebBridgeHost(private val tabId: Int, private val page: PageState) {
    /** 网页划词条：朗读选中文字或整段；只接受文本，不暴露文件/页面对象。 */
    @android.webkit.JavascriptInterface
    fun speakSelection(text: String) {
        com.qingfeng.browser.features.reader.Reader.speakSelection(tabId, text.take(20000))
    }

    /** 网页划词条：复制选中文字（页面自身 clipboard 权限常被站点策略拦截，这里用原生剪贴板兜底）。 */
    /** 网页 clipboard.writeText 的底座：只写剪贴板，不弹“已复制选中文字”的提示。 */
    @android.webkit.JavascriptInterface
    fun setClipboard(text: String) {
        runCatching {
            val cm = com.qingfeng.browser.core.App.ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("QingFeng", text.take(40000)))
        }
    }

    @android.webkit.JavascriptInterface
    fun copyText(text: String) {
        val clean = text.take(20000)
        if (clean.isBlank()) return
        com.qingfeng.browser.core.AppScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            runCatching {
                val cm = com.qingfeng.browser.core.App.ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("QingFeng", clean))
                com.qingfeng.browser.core.Toasts.show(com.qingfeng.browser.core.L("已复制选中文字"))
            }
        }
    }

    /** 划词条：复制纯文本，去掉零宽字符和网页排版产生的多余空白。 */
    @android.webkit.JavascriptInterface
    fun copyPlainText(text: String) {
        val clean = text.replace("\u200b", "").replace("\u200c", "").replace("\u200d", "")
            .replace(Regex("\\s+"), " ").trim().take(20000)
        if (clean.isBlank()) return
        com.qingfeng.browser.core.AppScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            runCatching {
                val cm = com.qingfeng.browser.core.App.ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("QingFeng", clean))
                com.qingfeng.browser.core.Toasts.show(com.qingfeng.browser.core.L("已复制纯文本"))
            }
        }
    }

    /** 划词条：用当前默认搜索引擎新开一个标签页搜索选中文字。 */
    @android.webkit.JavascriptInterface
    fun searchText(text: String) {
        val query = text.trim().take(2000)
        if (query.isBlank()) return
        com.qingfeng.browser.core.AppScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            runCatching {
                val template = com.qingfeng.browser.core.App.settings.value.engine().url
                val url = template.replace("{q}", URLEncoder.encode(query, "UTF-8"))
                val tab = Tabs.byId(tabId)
                Tabs.newTab(url = url, incognito = tab?.incognito == true)
                com.qingfeng.browser.core.Toasts.show(com.qingfeng.browser.core.L("已用默认搜索引擎搜索"))
            }
        }
    }

    /** 划词条：把选中文字生成二维码，便于跨设备传文本。 */
    @android.webkit.JavascriptInterface
    fun showQrCode(text: String) {
        val value = text.trim().take(4000)
        if (value.isBlank()) return
        com.qingfeng.browser.core.AppScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            Router.push("qr_code", mapOf("url" to value))
        }
    }

    /** 划词条：调用系统分享。 */
    @android.webkit.JavascriptInterface
    fun shareSelection(text: String) {
        val value = text.trim().take(20000)
        if (value.isBlank()) return
        com.qingfeng.browser.core.AppScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            runCatching { com.qingfeng.browser.core.shareText(com.qingfeng.browser.core.App.ctx, value, page.title) }
        }
    }

    @android.webkit.JavascriptInterface
    fun post(message: String) {
        val tab = Tabs.byId(tabId) ?: return
        val p = page
        try {
            val o = JSONObject(message)
            val type = o.optString("type")
            val data = o.optJSONObject("data")?.toString() ?: "{}"
            if (!handleNative(tab, type, data)) {
                WebMessages.flow.tryEmit(com.qingfeng.browser.core.WebMsg(tabId, type, data, p.url, tab.incognito, o.optLong("script", -1L), o.optString("token")))
            }
        } catch (_: Exception) { }
    }

    private fun handleNative(tab: Tab, type: String, data: String): Boolean {
        val o = try { JSONObject(data) } catch (_: Exception) { return false }
        when (type) {
            "notifPerm" -> {
                // JS 桥在 JavaBridge 线程；权限弹窗和 evaluateJavascript 都必须切到主线程，
                // 否则页面点“通知”会没有任何反应。
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    val host = page.host()
                    val perm = SitePermissions.get(host, SitePermissions.KIND_NOTIFICATIONS)
                    when (perm) {
                        "allow" -> {
                            sessionNotif.add(host)
                            evalJs("window.__qfNotifPerm='granted';window.__qfNotifResult&&window.__qfNotifResult('granted');")
                        }
                        "deny" -> {
                            sessionNotif.remove(host)
                            evalJs("window.__qfNotifPerm='denied';window.__qfNotifResult&&window.__qfNotifResult('denied');")
                        }
                        else -> {
                            if (UiEvents.permission.value == null) {
                                UiEvents.permission.value = UiEvents.PermReq(
                                    tab.id, "notifications", host, page.url, null, null,
                                ) { result ->
                                    val r = if (result == "allow") "granted" else "denied"
                                    if (result == "allow") sessionNotif.add(host) else sessionNotif.remove(host)
                                    evalJs("window.__qfNotifPerm='$r';window.__qfNotifResult&&window.__qfNotifResult('$r');")
                                }
                            } else {
                                evalJs("window.__qfNotifPerm='default';window.__qfNotifResult&&window.__qfNotifResult('default');")
                            }
                        }
                    }
                }
                return true
            }
            "notify" -> {
                val host = page.host()
                if (SitePermissions.get(host, SitePermissions.KIND_NOTIFICATIONS) == "allow" || host in sessionNotif) {
                    WebNotifier.show(tab, o.optString("title", host), o.optString("body"), o.optString("icon"), o.optString("url").ifBlank { page.url })
                }
                return true
            }
            "telClick", "mailClick" -> {
                val target = o.optString("href")
                if (target.startsWith("tel:") || target.startsWith("mailto:")) {
                    try {
                        App.ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) { }
                }
                return true
            }
            "listenVideoPlay" -> {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Listen.onExternalVideoPlay(tab.id)
                }
                return true
            }
            "videoState" -> {
                val playing = o.optJSONObject("data")?.optBoolean("playing") == true
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    MainActivityRef.get()?.setPlaybackScreenOn(playing)
                }
                return true
            }
            "clipboardRead" -> {
                val id = o.optJSONObject("data")?.optString("id").orEmpty()
                if (id.isNotBlank()) {
                    // “放行”模式不再走确认弹窗，直接读系统剪贴板返回给网页。
                    // 之前放行时完全不注入守卫，网页仍然调用 WebView 原生 Clipboard API，
                    // 被系统/站点策略拒绝后就一直提示“请开启浏览器剪贴板权限”。
                    if (!com.qingfeng.browser.core.App.settings.value.clipboardPrompt) {
                        val text = runCatching {
                            val cm = com.qingfeng.browser.core.App.ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(com.qingfeng.browser.core.App.ctx)?.toString().orEmpty()
                        }.getOrDefault("")
                        evalJs("window.__qfClipResult(" +
                            com.qingfeng.browser.core.jsString(id) + "," +
                            com.qingfeng.browser.core.jsString(text) + ",true)")
                    } else android.os.Handler(android.os.Looper.getMainLooper()).post {
                        UiEvents.clipboard.value = UiEvents.ClipboardReq(tab.id, id, page.host(), page.url) { text, ok ->
                            val result = if (ok) "true" else "false"
                            val js = "window.__qfClipResult(" +
                                com.qingfeng.browser.core.jsString(id) + "," +
                                com.qingfeng.browser.core.jsString(text ?: "") + "," +
                                result + ")"
                            evalJs(js)
                        }
                    }
                }
                return true
            }
            "videoMenu" -> {
                val url = o.optJSONObject("data")?.optString("url").orEmpty()
                if (url.isNotBlank()) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        UiEvents.videoMenu.value = UiEvents.VideoMenuReq(
                            tab.id, url, page.url,
                            o.optJSONObject("data")?.optString("title").orEmpty(),
                        )
                    }
                }
                return true
            }
        }
        return false
    }

    private fun evalJs(js: String) {
        val wv = page.webView ?: return
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) wv.evalJs(js)
        else wv.post { wv.evalJs(js) }
    }

    companion object {
        /** “仅本次允许”时也要让原生 notify 放行，否则站点权限仍是 ask，通知会被静默丢弃。 */
        private val sessionNotif = ConcurrentHashMap.newKeySet<String>()
    }
}

/** 错误页里按钮使用的桥 */
class ErrorBridge(private val tabId: Int, private val page: PageState) {
    @android.webkit.JavascriptInterface
    fun back() {
        Tabs.byId(tabId)?.let { tab ->
            if (page.canBack) page.webView?.goBack() else {
                page.errorPage = null
                page.errorLoading = false
                tab.showHome = true
            }
        }
    }
    @android.webkit.JavascriptInterface
    fun reload() { Tabs.retry(page) }
    @android.webkit.JavascriptInterface
    fun home() {
        val tab = Tabs.byId(tabId) ?: return
        page.errorPage = null
        page.errorLoading = false
        if (page === tab.split) Tabs.closeSplit(tab)
        tab.showHome = true
    }
    @android.webkit.JavascriptInterface
    fun proceed() { Tabs.pendingProceed.remove(page.proceedKey())?.invoke() }
}

/** 无痕模式访问过的站点，用于关闭无痕时清理 Cookie */
object IncognitoCleaner {
    val hosts = ConcurrentHashMap.newKeySet<String>()

    fun cleanup() {
        val cm = CookieManager.getInstance()
        for (host in hosts) {
            val labels = host.split('.')
            val parents = (0..labels.size - 2).map { i -> labels.drop(i).joinToString(".") }
            for (h in parents) for (scheme in listOf("https", "http")) {
                val base = "$scheme://$h"
                val cookies = cm.getCookie(base) ?: continue
                cookies.split(";").map { it.trim().substringBefore('=') }.filter { it.isNotBlank() }.forEach { name ->
                    cm.setCookie(base, "$name=; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT")
                    if (h != host) cm.setCookie(base, "$name=; Domain=$h; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT")
                    cm.setCookie(base, "$name=; Domain=.${h.substringAfter("www.")}; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT")
                }
            }
        }
        // Cookie 清了不代表无痕真的无痕：localStorage/IndexedDB 还在 WebStorage 里。
        // 逐个访问过的 origin 删除 WebStorage（API 33+ 可直接 deleteOrigin；旧版本
        // 通过反射调用，失败也不影响 Cookie 清理）。
        val ws = android.webkit.WebStorage.getInstance()
        for (host in hosts) {
            for (scheme in listOf("https", "http")) {
                val origin = "$scheme://$host"
                try {
                    val m = ws.javaClass.getMethod("deleteOrigin", String::class.java)
                    m.invoke(ws, origin)
                } catch (_: Throwable) {
                    try {
                        val m = ws.javaClass.getDeclaredMethod("deleteOrigin", String::class.java)
                        m.isAccessible = true
                        m.invoke(ws, origin)
                    } catch (_: Throwable) { }
                }
            }
        }
        hosts.clear()
        // 无痕下载不留在普通下载列表里：关闭最后一个无痕标签时连记录和文件一起删除。
        try { com.qingfeng.browser.features.downloads.Downloads.deleteIncognito() } catch (_: Exception) { }
        try { Tabs.all().firstOrNull()?.main?.webView?.clearCache(true) } catch (_: Exception) { }
    }
}

/** 证书错误放行记录（仅本次运行） */
object SslBypass { val hosts = ConcurrentHashMap.newKeySet<String>() }

object Engine {
    val assetLoader: androidx.webkit.WebViewAssetLoader by lazy {
        androidx.webkit.WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/qf/", object : androidx.webkit.WebViewAssetLoader.PathHandler {
                override fun handle(path: String): WebResourceResponse? {
                    return try {
                        val safe = path.substringAfterLast('/')
                        if (path.contains("builtin/")) {
                            val builtin = BuiltinFonts.all.firstOrNull { it.id == safe } ?: return null
                            return WebResourceResponse(
                                "font/ttf", null, 200, "OK",
                                mapOf("Access-Control-Allow-Origin" to "*"),
                                App.ctx.resources.openRawResource(builtin.resId),
                            )
                        }
                        val f = File(Files.fonts(App.ctx), safe)
                        if (f.exists()) WebResourceResponse(
                            if (safe.endsWith(".otf", true)) "font/otf" else "font/ttf", null,
                            200, "OK",
                            mapOf("Access-Control-Allow-Origin" to "*"),
                            FileInputStream(f),
                        ) else null
                    } catch (_: Exception) { null }
                }
            })
            .build()
    }

    fun newWebView(tab: Tab, page: PageState): WebView {
        val ctx: Context = Tabs.activity.get() ?: App.ctx
        val gecko = App.settings.value.browserEngine == "gecko"
        val wv: WebView = if (gecko) {
            GeckoWebView(ctx, tab, page)
        } else {
            WebView(ctx).also { configure(it, tab, page) }
        }
        page.webView = wv
        wv.webViewClient = PageClient(tab, page)
        wv.webChromeClient = PageChrome(tab, page)
        wv.addJavascriptInterface(WebBridgeHost(tab.id, page), WebMessages.BRIDGE_NAME)
        wv.addJavascriptInterface(ErrorBridge(tab.id, page), "QFError")
        wv.setDownloadListener { url, ua, disposition, mime, length ->
            val referer = page.url
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (mime == "application/xhtml+xml" || mime == "text/html") {
                page.webView!!.loadUrl(url)
            } else {
                if (App.settings.value.openExternalConfirm) {
                    Tabs.pendingDownload.value = PendingDownload(url, ua, disposition, mime, referer, tab.incognito && App.settings.value.incognitoDownloadAutoDelete)
                } else {
                    Downloads.submit(url, ua, disposition, mime, referer, source = if (tab.incognito && App.settings.value.incognitoDownloadAutoDelete) com.qingfeng.browser.features.downloads.DownloadTask.SOURCE_INCOGNITO else 0)
                }
            }
        }
        wv.setOnLongClickListener { handleLongClick(tab, page, wv) }
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            wv.setOnScrollChangeListener { _, _, y, _, oy ->
                if (page !== tab.page) return@setOnScrollChangeListener
                val on = App.settings.value.autoHideToolbar
                val dy = y - oy
                if (!on) BrowserUi.toolbarHidden.value = false
                // 顶部附近始终显示；向下滚动隐藏，向上轻扫一点就恢复，不用一路滑回顶部。
                else if (y <= 120) BrowserUi.toolbarHidden.value = false
                else if (dy > 10 && y > 240) BrowserUi.toolbarHidden.value = true
                else if (dy < -10) BrowserUi.toolbarHidden.value = false
            }
        }
        wv.setFindListener { idx, n, active ->
            page.findCount = n
            page.findIndex = idx
            page.findActive = active
        }
        return wv
    }

    fun configure(wv: WebView, tab: Tab, page: PageState) {
        val s = App.settings.value
        val st = wv.settings
        st.javaScriptEnabled = s.javaScript
        st.domStorageEnabled = true
        st.databaseEnabled = true
        st.cacheMode = if (tab.incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        st.setSupportZoom(true)
        st.builtInZoomControls = true
        st.displayZoomControls = false
        st.useWideViewPort = true
        st.loadWithOverviewMode = true
        st.textZoom = s.textZoom
        // 很多国内站点仍是 HTTPS 主站 + HTTP 图片/视频封面；NEVER_ALLOW 会直接让它们全部空白。
        // 兼容模式在部分 WebView 上仍会拦图片，这里选择 ALWAYS_ALLOW，保证内容能正常显示。
        st.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        st.setGeolocationEnabled(true)
        st.allowFileAccess = true
        st.allowContentAccess = true
        st.allowFileAccessFromFileURLs = false
        st.allowUniversalAccessFromFileURLs = false
        st.javaScriptCanOpenWindowsAutomatically = false
        st.setSupportMultipleWindows(true)
        // 全屏播放器的播放键是 Compose 按钮，WebView 看不到这次点击属于页面手势；
        // 保持 true 时 evaluateJavascript 调 play() 会被自动播放策略拒绝，表现就是“点播放没反应”。
        // 因此允许脚本播放；网页音频仍受标签静音、音量键和页面自身交互约束。
        st.mediaPlaybackRequiresUserGesture = false
        st.loadsImagesAutomatically = s.loadImages
        st.blockNetworkImage = !s.loadImages
        st.userAgentString = when {
            // 自定义预设（Windows Edge / macOS Safari）本身带 desktop=true，
            // 必须先判 custom，否则会被 desktopMode 覆盖成通用 Windows Chrome UA。
            s.userAgentMode == "custom" && s.customUA.isNotBlank() -> s.customUA
            s.userAgentMode == "desktop" || s.desktopMode -> Http.DESKTOP_UA
            else -> Http.mobileUa()
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, s.thirdPartyCookies)
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            wv.isVerticalScrollBarEnabled = false
        }
        wv.setBackgroundColor(0)
    }

    /** 应用会实时变化的设置 */
    fun applyRuntimeSettings() {
        val s = App.settings.value
        val runtimeKey = "${s.webFont}|${s.forceZoom}|${s.webDarkMode}|${s.telMailLinkify}"
        for (t in Tabs.all()) for (p in t.allPages()) {
            if (p.reloadKey.isEmpty()) p.reloadKey = runtimeKey
            if (p.webView == null) continue
            // 满天星内核的会话设置走 GeckoRuntimeSettings/GeckoSessionSettings，
            // 不能把系统 WebSettings 的缩放/UA 写进去再触发 reload。
            if (p.webView is GeckoWebView) {
                (p.webView as GeckoWebView).applySettings(s)
                p.reloadKey = runtimeKey
                continue
            }
            p.webView!!.settings.textZoom = s.textZoom
            p.webView!!.settings.loadsImagesAutomatically = s.loadImages
            p.webView!!.settings.blockNetworkImage = !s.loadImages
            p.webView!!.settings.javaScriptEnabled = s.javaScript
            p.webView!!.settings.mediaPlaybackRequiresUserGesture = false
            val ua = when {
                s.userAgentMode == "custom" && s.customUA.isNotBlank() -> s.customUA
                s.userAgentMode == "desktop" || s.desktopMode -> Http.DESKTOP_UA
                else -> Http.mobileUa()
            }
            if (p.webView!!.settings.userAgentString != ua) {
                p.webView!!.settings.userAgentString = ua
                p.webView!!.reload()
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(p.webView!!, s.thirdPartyCookies)
            if (p.reloadKey != runtimeKey) { p.reloadKey = runtimeKey; p.webView!!.reload() }
        }
        // Gecko 的图片拦截走 WebExtension webRequest；设置变化时同步给扩展。
        GeckoBridge.updateConfig()
    }

    fun startScripts(page: PageState): String {
        // GeckoView 对根元素 CSS filter 的合成支持和 WebView 不一致：把整页 filter 挂在 html
        // 上会导致页面先空白、随后整块变黑（标题已加载但内容不可见）。深色/护眼滤镜
        // 在满天星内核下先关掉，避免一开搜索页就把渲染层弄坏。
        val gecko = page.webView is GeckoWebView
        val sb = StringBuilder(WebMessages.BRIDGE_JS)
        sb.append(NOTIFICATION_JS)
        sb.append(VideoControls.KEEP_SCREEN_JS)
        sb.append(VideoControls.LONG_PRESS_JS)
        sb.append(WebSocketMonitor.js(App.settings.value.blockWebSocket))
        if (App.settings.value.formDraft) sb.append(FormDraft.JS)
        sb.append(ClipboardGuard.JS)
        if (Tabs.byId(page.tabId)?.muted == true) sb.append(TabAudio.js(true))
        val filter = App.settings.value.webFilter
        if (filter != "none" && !gecko) sb.append(PageFilter.js(filter))
        if (App.settings.value.fingerprintProtect) sb.append(FINGERPRINT_JS)
        if (App.settings.value.forceZoom) sb.append(FORCE_ZOOM_JS)
        val font = App.settings.value.webFont
        if (font.isNotBlank() && !gecko) sb.append(fontCss(font))
        if (App.settings.value.webDarkMode && !gecko) sb.append(DARK_JS)
        for (f in PageScripts.start) {
            try { f(page.url)?.let { sb.append(it).append('\n') } } catch (_: Exception) { }
        }
        return sb.toString()
    }

    fun endScripts(page: PageState): String {
        val gecko = page.webView is GeckoWebView
        val sb = StringBuilder()
        if (App.settings.value.telMailLinkify) sb.append(LINKIFY_JS)
        if (App.settings.value.webDarkMode && !gecko) sb.append(DARK_JS)
        sb.append(NOTIFICATION_JS)
        sb.append(VideoControls.KEEP_SCREEN_JS)
        sb.append(VideoControls.LONG_PRESS_JS)
        sb.append(WebSocketMonitor.js(App.settings.value.blockWebSocket))
        if (App.settings.value.formDraft) sb.append(FormDraft.JS)
        sb.append(ClipboardGuard.JS)
        if (Tabs.byId(page.tabId)?.muted == true) sb.append(TabAudio.js(true))
        val filter = App.settings.value.webFilter
        if (filter != "none" && !gecko) sb.append(PageFilter.js(filter))
        if (App.settings.value.fingerprintProtect) sb.append(FINGERPRINT_JS)
        for (f in PageScripts.end) {
            try { f(page.url)?.let { sb.append(it).append('\n') } } catch (_: Exception) { }
        }
        return sb.toString()
    }

    private fun fontCss(path: String): String {
        val builtin = BuiltinFonts.find(path)
        val name = if (builtin == null) File(path).name else builtin.id
        val url = builtin?.webPath ?: "https://appassets.androidplatform.net/qf/font/$name"
        val fmt = if (builtin == null && name.endsWith(".otf", true)) "opentype" else "truetype"
        val css = "@font-face{font-family:'QFWebFont';src:url('$url') format('$fmt');}" +
            "body,body *:not(i):not(svg):not([class*=icon]):not([class*=ico]):not([class*=fa]):not([class*=glyph]){font-family:'QFWebFont',sans-serif !important;}"
        return "try{(function(){var a=function(){var s=document.createElement('style');s.textContent=" + jsString(css) +
            ";(document.head||document.documentElement).appendChild(s)};if(document.head)a();else new MutationObserver(function(o,r){r.disconnect();a()}).observe(document.documentElement,{childList:true})})()}catch(e){}"
    }

    /** 轻量指纹防护：只抹平 WebView 特征和 Canvas 输出，不伪装设备型号/地理位置。 */
    const val FINGERPRINT_JS = "try{(function(){if(window.__qfFp)return;window.__qfFp=1;" +
        "try{Object.defineProperty(navigator,'webdriver',{get:function(){return false},configurable:true})}catch(e){}" +
        "try{if(!navigator.plugins||navigator.plugins.length===0)Object.defineProperty(navigator,'plugins',{get:function(){return [1,2,3,4,5]},configurable:true})}catch(e){}" +
        "try{if(!navigator.mimeTypes||navigator.mimeTypes.length===0)Object.defineProperty(navigator,'mimeTypes',{get:function(){return [1,2]},configurable:true})}catch(e){}" +
        "try{var o=HTMLCanvasElement.prototype.toDataURL;HTMLCanvasElement.prototype.toDataURL=function(){try{var c=this.getContext('2d');" +
        "if(c){c.save();c.globalAlpha=0.01;c.fillStyle='#fff';c.fillRect(0,0,1,1);c.restore();}}catch(e){}return o.apply(this,arguments)}}catch(e){}" +
        "})()}catch(e){}"

    const val FORCE_ZOOM_JS = "try{(function(){var f=function(m){try{if(m.name=='viewport'){m.setAttribute('content','width=device-width, initial-scale=1, minimum-scale=0.1, maximum-scale=10, user-scalable=yes')}}catch(e){}};" +
        "var o=new MutationObserver(function(ms){ms.forEach(function(m){m.addedNodes&&m.addedNodes.forEach(function(n){if(n.tagName=='META')f(n)})})});" +
        "o.observe(document.documentElement,{childList:true,subtree:true});document.addEventListener('DOMContentLoaded',function(){o.disconnect();document.querySelectorAll('meta[name=viewport]').forEach(f)})})()}catch(e){}"

    const val DARK_JS = "try{(function(){var a=function(){var s=document.createElement('style');s.textContent='html{filter:invert(1) hue-rotate(180deg)!important;background:#111!important}img,video,picture,canvas,svg,iframe{filter:invert(1) hue-rotate(180deg)!important}';(document.head||document.documentElement).appendChild(s)};if(document.head)a();else new MutationObserver(function(o,r){r.disconnect();a()}).observe(document.documentElement,{childList:true})})()}catch(e){}"

    /** 网页通知接管：在页面脚本执行前覆盖 Notification，并同步 navigator.permissions 状态。 */
    const val NOTIFICATION_JS = "try{if(window.isSecureContext&&!window.__qfNotif){window.__qfNotif=1;window.__qfNotifPerm='default';" +
        "var P=function(cb){if(window.__qfNotifPerm==='granted'){var p=Promise.resolve('granted');if(cb)p.then(cb);return p}" +
        "if(window.__qfNotifPerm==='denied'){var d=Promise.resolve('denied');if(cb)d.then(cb);return d}" +
        "var q=new Promise(function(res){window.__qfNotifResult=res;try{window.QF.postMessage(JSON.stringify({type:'notifPerm',data:{}}))}catch(e){res('denied')}});if(cb)q.then(cb);return q};" +
        "var send=function(t,o){try{window.QF.postMessage(JSON.stringify({type:'notify',data:{title:String(t),body:String(o&&o.body||''),icon:String(o&&o.icon||''),tag:String(o&&o.tag||''),url:location.href}}))}catch(e){}};" +
        "var N=function(t,o){if(!(this instanceof N))return new N(t,o);o=o||{};if(window.__qfNotifPerm==='granted')send(t,o);else P().then(function(s){if(s==='granted')send(t,o)});return this};" +
        "Object.defineProperty(N,'permission',{get:function(){return window.__qfNotifPerm}});N.requestPermission=P;N.maxActions=0;N.__qf=1;" +
        "try{Object.defineProperty(window,'Notification',{configurable:true,get:function(){return N}})}catch(e){window.Notification=N}" +
        "try{var NP=window.navigator&&navigator.permissions;if(NP&&NP.query){var Q=NP.query.bind(NP);NP.query=function(d){if(d&&d.name==='notifications'){return Promise.resolve({state:window.__qfNotifPerm==='granted'?'granted':(window.__qfNotifPerm==='denied'?'denied':'prompt'),onchange:null})}return Q(d)}}}catch(e){}" +
        "}}catch(e){}"
    /** 只自动识别邮箱。电话数字绝不自动变成 tel: 链接——网页正文里的普通号码
     *  被隐式包成链接后，点按钮/朗读时很容易误触拨号盘。真正的 tel: 链接仍由
     *  handleNavigation 在用户点击时正常打开。 */
    val LINKIFY_JS: String by lazy {
        val mail = "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"
        """try{(function(){var re=new RegExp('($mail)','g');var done=0;
function walk(){var w=document.createTreeWalker(document.body,NodeFilter.SHOW_TEXT,{acceptNode:function(n){if(!n.nodeValue||n.nodeValue.length<5)return NodeFilter.FILTER_REJECT;var p=n.parentElement;if(!p)return NodeFilter.FILTER_REJECT;if(p.closest('a,script,style,textarea,button,input,select,option,noscript,[contenteditable]'))return NodeFilter.FILTER_REJECT;re.lastIndex=0;return re.test(n.nodeValue)?NodeFilter.FILTER_ACCEPT:NodeFilter.FILTER_REJECT}});var n;while((n=w.nextNode())&&done<60){var v=n.nodeValue,f=document.createDocumentFragment(),m,last=0;re.lastIndex=0;while((m=re.exec(v))){if(m.index>last)f.appendChild(document.createTextNode(v.slice(last,m.index)));var a=document.createElement('a');a.href='mailto:'+m[1];a.textContent=m[1];a.style.color='inherit';a.setAttribute('data-qf-link','1');f.appendChild(a);last=m.index+m[1].length;if(m[1].length===0)re.lastIndex++}if(last<v.length)f.appendChild(document.createTextNode(v.slice(last)));n.parentNode.replaceChild(f,n);done++}}
if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',walk)}else{walk()}
document.addEventListener('click',function(e){var a=e.target&&e.target.closest?e.target.closest('a[data-qf-link]'):null;if(a){e.preventDefault();window.QF.postMessage(JSON.stringify({type:'mailClick',data:{href:a.href}}))}},false)})()}catch(e){}"""
    }

    fun errorPageHtml(kind: String, url: String, detail: String): String {
        val safeDetail = detail.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;")
        val (title, msg) = when (kind) {
            "offline" -> L("网络未连接") to L("请检查网络连接后重试")
            "timeout" -> L("网页加载超时") to L("服务器响应时间过长，请稍后重试")
            "notfound" -> L("页面不存在") to L("服务器找不到请求的页面")
            "connect" -> L("无法连接服务器") to L("请检查网络或稍后重试")
            "dns" -> L("找不到该网站") to L("请检查网址是否正确")
            "http" -> L("无法打开网页") to safeDetail
            "ssl" -> L("您的连接不是私密连接") to L("该网站的证书无效，攻击者可能会尝试窃取您的信息。证书错误：") + safeDetail
            "malware" -> L("已拦截危险网站") to L("该网址已被识别为钓鱼/恶意网站，为保护您的设备与隐私，已停止访问。")
            else -> L("无法打开网页") to safeDetail.ifBlank { L("网页加载失败，请检查网址或网络后重试") }
        }
        val showProceed = kind == "ssl"
        val proceedBtn = if (showProceed) """<a class="btn warn" href="javascript:void(0)" onclick="QFError.proceed()">${L("仍要继续访问（不安全）")}</a>""" else ""
        val safeUrl = url.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        return """<!DOCTYPE html><html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$title</title><style>body{margin:0;font-family:-apple-system,"PingFang SC","Noto Sans CJK SC",sans-serif;background:#F4F6F8;color:#1C1F23;display:flex;min-height:100vh;align-items:center;justify-content:center}
.card{background:#fff;border-radius:20px;padding:36px 28px;width:min(86vw,420px);text-align:center;box-shadow:0 6px 24px rgba(20,40,80,.08)}
.ic{width:72px;height:72px;border-radius:50%;background:#FFF1F0;color:#E5484D;font-size:40px;line-height:72px;margin:0 auto 18px}
h1{font-size:20px;margin:0 0 10px}p{color:#858B96;font-size:14px;line-height:1.7;margin:0 0 8px;word-break:break-all}
.u{font-size:12px;color:#A5ABB5;margin-bottom:22px}*{-webkit-tap-highlight-color:transparent}
.btn{display:flex;align-items:center;justify-content:center;box-sizing:border-box;margin:12px auto 0;width:min(200px,72vw);min-height:44px;padding:8px 14px;border-radius:22px;background:#2F6BFF;color:#fff;text-decoration:none;font-size:15px;line-height:1.35;text-align:center;word-break:normal;overflow-wrap:break-word}
.btn:active{opacity:.86}.btn.o{background:#fff;color:#2F6BFF;border:1px solid #2F6BFF}.btn.warn{background:#fff;color:#E5484D;border:1px solid #E5484D}</style></head>
<body><div class="card"><div class="ic">${if (kind == "ssl") "⚠" else if (kind == "malware") "⛔" else "!"}</div><h1>$title</h1><p>$msg</p><p class="u">$safeUrl</p>
<a class="btn" href="javascript:void(0)" onclick="QFError.reload()">${L("重新加载")}</a><a class="btn o" href="javascript:void(0)" onclick="QFError.home()">${L("返回首页")}</a>$proceedBtn</div></body></html>"""
    }
}

class PageClient(val tab: Tab, val page: PageState) : WebViewClient() {

    private fun isMain(request: WebResourceRequest) = request.isForMainFrame

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        if (!request.isForMainFrame) return false
        return handleNavigation(view, url, request.hasGesture())
    }

    override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = handleNavigation(view, url, true)

    private fun handleNavigation(view: WebView, url: String, hasGesture: Boolean): Boolean {
        val scheme = Uri.parse(url).scheme ?: ""
        if (scheme == "http" || scheme == "https" || scheme == "file" || scheme == "about" || scheme == "data" || scheme == "blob" || scheme == "javascript") {
            if ((scheme == "http" || scheme == "https") && App.settings.value.blockMalware && !tab.incognito) {
                if (com.qingfeng.browser.features.ads.MalwareGuard.isMalware(url)) {
                    showWarning("malware", url)
                    return true
                }
            }
            // 从当前站点跳到陌生站点时提示；只在用户主动点击时拦，页面自动跳转/重定向不打断。
            if ((scheme == "http" || scheme == "https") && hasGesture && App.settings.value.domainWarn) {
                val from = page.url
                // 只对“网页里的链接跳转”提示；地址栏搜索、下载直链、搜索引擎结果页不弹。
                if (from.startsWith("http", true) && !isSearchHost(from) && !isDownloadLink(url) && sameSite(from, url).not()) {
                    UiEvents.domainWarn.value = UiEvents.DomainWarnReq(
                        tab.id, from, url,
                    ) { page.webView?.loadUrl(url) }
                    return true
                }
            }
            return false
        }
        if (scheme == "tel" || scheme == "sms") {
            if (!hasGesture) {
                com.qingfeng.browser.core.Toasts.show(L("已阻止网页自动拨打电话"))
                return true
            }
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            // 拨号/短信永远先让用户确认：即使页面把普通按钮写成 tel:，
            // 也只弹确认框，不会直接进拨号盘。
            if (App.settings.value.openExternalConfirm) {
                UiEvents.external.value = resolveExternal(i, url)
            } else if (!com.qingfeng.browser.core.launchExternalIntent(view.context, i, url)) {
                com.qingfeng.browser.core.Toasts.show(L("没有可打开此链接的应用"))
            }
            return true
        }
        if (scheme == "mailto" || scheme == "geo") {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (!com.qingfeng.browser.core.launchExternalIntent(view.context, i, url)) {
                com.qingfeng.browser.core.Toasts.show(L("没有可打开此链接的应用"))
            }
            return true
        }
        // intent:// 及其他应用链接
        if (scheme == "intent") {
            try {
                val i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                // 网页可以用 intent:// 直接构造 ACTION_CALL，绕过 tel: 的用户点击判断。
                if (i.action == Intent.ACTION_CALL) {
                    com.qingfeng.browser.core.Toasts.show(L("已阻止网页直接拨号"))
                    return true
                }
                // 不允许网页指定具体组件/选择器，只走系统默认的 BROWSABLE 解析。
                i.component = null
                i.selector = null
                i.addCategory(Intent.CATEGORY_BROWSABLE)
                i.removeExtra("android.support.customtabs.extra.SESSION")
                if (App.settings.value.openExternalConfirm) {
                    UiEvents.external.value = resolveExternal(i, url)
                } else if (!com.qingfeng.browser.core.launchExternalIntent(view.context, i, url)) {
                    com.qingfeng.browser.core.Toasts.show(L("没有可打开此链接的应用"))
                }
            } catch (_: Exception) {
                com.qingfeng.browser.core.Toasts.show(L("没有可打开此链接的应用"))
            }
            return true
        }
        val i = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull() ?: Intent(Intent.ACTION_VIEW, Uri.parse(url))
        i.component = null
        i.selector = null
        i.addCategory(Intent.CATEGORY_BROWSABLE)
        if (App.settings.value.openExternalConfirm) {
            UiEvents.external.value = resolveExternal(i, url)
        } else if (!com.qingfeng.browser.core.launchExternalIntent(view.context, i, url)) {
            com.qingfeng.browser.core.Toasts.show(L("没有可打开此链接的应用"))
        }
        return true
    }

    /** 粗粒度同站判断：忽略 www 和子域，跨注册域才提示，避免正常站内跳转频繁弹窗。 */
    private fun isSearchHost(url: String): Boolean {
        val host = hostOf(url).lowercase().removePrefix("www.")
        val engines = listOf(
            "baidu.com", "bing.com", "google.com", "google.com.hk", "sogou.com",
            "so.com", "yandex.com", "yandex.ru", "naver.com", "duckduckgo.com",
            "sm.cn", "quark.sm.cn", "douyin.com", "toutiao.com",
        )
        return engines.any { host == it || host.endsWith("." + it) }
    }

    private fun isDownloadLink(url: String): Boolean {
        val path = runCatching { Uri.parse(url).path.orEmpty() }.getOrDefault("")
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in setOf(
            "apk", "apks", "xapk", "apkm", "zip", "rar", "7z", "tar", "gz",
            "exe", "msi", "dmg", "iso", "bin", "pdf", "doc", "docx", "xls",
            "xlsx", "ppt", "pptx", "mp3", "mp4", "mkv", "avi", "flac", "wav",
        )
    }

    private fun sameSite(a: String, b: String): Boolean {
        val ha = hostOf(a).lowercase().removePrefix("www.")
        val hb = hostOf(b).lowercase().removePrefix("www.")
        if (ha.isBlank() || hb.isBlank()) return true
        val pa = ha.split('.').takeLast(2).joinToString(".")
        val pb = hb.split('.').takeLast(2).joinToString(".")
        return pa == pb
    }

    private fun showWarning(kind: String, url: String, detail: String = "") {
        page.errorPage = kind
        page.failedUrl = url
        Tabs.pendingProceed[page.proceedKey()] = {
            if (kind == "ssl") SslBypass.hosts.add(hostOf(url))
            if (kind == "malware") com.qingfeng.browser.features.ads.MalwareGuard.allowOnce(url)
            page.errorPage = null
            page.errorLoading = false
            page.webView!!.loadUrl(url)
        }
        page.loading = false
        page.progress = 100f
        // 不再把错误页 loadDataWithBaseURL 写进 WebView 历史。
        // 错误页由 Compose 覆盖层显示，前进/后退只走真实网页历史，不会出现白屏和错误页循环。
        page.errorLoading = false
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        if (url.startsWith("https://appassets.androidplatform.net/qf/")) {
            return Engine.assetLoader.shouldInterceptRequest(Uri.parse(url))
        }
        // WebView 主框架和图片元素都渲染不了 ICO/CUR；统一转成 PNG，地址栏直链也能显示。
        com.qingfeng.browser.core.IcoProxy.response(url, page.url)?.let { return it }
        if (tab.incognito) IncognitoCleaner.hosts.add(request.url.host ?: "")
        // 先记录媒体请求，再做广告拦截/省流量处理：即使某个媒体请求被规则误拦，
        // 嗅探列表仍然能拿到地址，用户可换一种方式打开，而不是页面里“什么都没有”。
        MediaSniffer.capture(page, request)
        val s = App.settings.value
        if (s.blockAds && com.qingfeng.browser.features.ads.AdBlocker.loaded()) {
            // 主文档绝不交给广告规则拦截：误杀一条主站规则时 WebView 会拿到 200 空响应，
            // 表现就是地址栏正常、锁图标正常，但整页纯白且没有任何错误提示。
            // 广告主要出现在子框架/脚本/图片请求里，放过 main_frame 不会明显放走广告。
            if (!request.isForMainFrame) {
                val type = guessType(request.requestHeaders["Accept"] ?: "", url)
                if (com.qingfeng.browser.features.ads.AdBlocker.shouldBlock(url, page.url, type)) {
                    tab.adCount++
                    com.qingfeng.browser.features.ads.AdBlocker.recordBlocked(page.host(), url, type)
                    return emptyResponse()
                }
            }
        }
        if (!s.loadImages && !request.isForMainFrame) {
            val accept = request.requestHeaders["Accept"] ?: ""
            if (accept.startsWith("image") || looksLikeImage(url)) return emptyResponse()
        }
        if (page.requests.size > 500) page.requests.removeFirst()
        page.requests.addLast(NetEntry(System.currentTimeMillis(), request.method, url, if (request.isForMainFrame) "main_frame" else "sub"))
        return null
    }

    private fun looksLikeImage(url: String): Boolean {
        val p = url.substringBefore('?').lowercase()
        return listOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg", ".bmp", ".ico", ".avif").any { p.endsWith(it) }
    }

    private fun guessType(accept: String, url: String): String = when {
        accept.contains("css") -> "stylesheet"
        accept.contains("javascript") -> "script"
        accept.startsWith("image") -> "image"
        accept.contains("font") || url.endsWith(".woff") || url.endsWith(".woff2") -> "font"
        accept.contains("video") || accept.contains("audio") -> "media"
        else -> if (url.endsWith(".mp4") || url.endsWith(".m3u8")) "media" else "xmlhttprequest"
    }

    private fun emptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        page.url = url
        page.originalUrl = url
        page.loading = true
        // 错误页自身也会触发 onPageStarted。这里不能无条件清掉 errorPage，
        // 否则工具栏的“重新加载”会变成重新加载错误页 HTML，看起来完全没反应。
        if (page.errorLoading) {
            page.errorPage = page.errorPage ?: "network"
        } else {
            page.errorPage = null
        }
        page.title = ""
        MediaSniffer.clear(page)
        page.findCount = 0
        page.findActive = false
        updateSecurity(url)
        Listen.onNavigated(tab.id, url)
        view.evalJs(Engine.startScripts(page))
        if (tab.incognito) IncognitoCleaner.hosts.add(hostOf(url))
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        page.url = url
        updateSecurity(url)
        page.canBack = view.canGoBack()
        page.canForward = view.canGoForward()
        if (!page.errorLoading && url != page.failedUrl && (url.startsWith("http") || url.startsWith("file"))) {
            page.errorPage = null
        }
    }

    private fun updateSecurity(url: String) {
        val scheme = Uri.parse(url).scheme
        page.security = when {
            page.errorPage == "ssl" -> Security.INSECURE
            scheme == "https" -> Security.HTTPS
            scheme == "http" -> Security.HTTP
            else -> Security.NONE
        }
    }

    override fun onPageFinished(view: WebView, url: String) {
        if (view !== page.webView) return
        page.progress = 100f
        AppScope.launch {
            delay(150)
            if (view === page.webView && (!page.loading || view.progress >= 100)) page.loading = false
        }
        view.evalJs(Engine.endScripts(page))
        // 在浏览器里直接打开 *.user.js 时，正文就是脚本源码。识别到标准元数据后
        // 弹出安装确认，不再要求用户先下载到本地再手动导入。
        if (!tab.incognito && (url.contains(".user.js", true) || url.contains("userscript", true) || url.contains("greasyfork.org", true))) {
            view.evaluateJavascript("(function(){try{return document.body?document.body.innerText:''}catch(e){return ''}})()") { raw ->
                val source = runCatching {
                    (org.json.JSONTokener(raw).nextValue() as? String).orEmpty()
                }.getOrDefault("")
                if (source.contains("==UserScript==") && source.contains("@name")) {
                    com.qingfeng.browser.features.userscripts.Userscripts.parse(source)?.let { meta ->
                        UiEvents.scriptInstall.value = UiEvents.ScriptInstallReq(
                            tab.id, source, meta.name, meta.description, meta.matches,
                        )
                    }
                }
            }
        }
        page.canBack = view.canGoBack()
        page.canForward = view.canGoForward()
        if (page.errorLoading) {
            page.errorLoading = false
            page.errorPage = null
            page.loading = false
            page.progress = 100f
        }
        // 不再在这里把 showHome 改回 false：用户点“返回首页”后，旧请求完成会把首页重新顶掉。
        if (page.errorPage == null && !tab.incognito && (url.startsWith("http") || url.startsWith("file://"))) {
            val title = page.title.ifBlank { hostOf(url) }
            History.visit(url, title)
            if (siteNameChanged(hostOf(url))) persistIcon(url)
        }
        Tabs.scheduleSave()
    }

    private val lastIconHost = arrayOf("")
    private fun siteNameChanged(h: String): Boolean { if (h == lastIconHost[0]) return false; lastIconHost[0] = h; return true }

    private fun persistIcon(url: String) {
        val bmp = page.favicon ?: return
        AppScope.launch(Dispatchers.IO) {
            try {
                val f = File(Files.icons(App.ctx), sha1(hostOf(url)) + ".png")
                if (!f.exists()) f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (_: Exception) { }
        }
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        val code = error.errorCode
        val kind = when (code) {
            -2 -> "offline"
            -8, -7, -118 -> "timeout"
            -6, -101, -102, -109 -> "connect"
            -105 -> "dns"
            -9, -10, -11 -> "notfound"
            else -> "error"
        }
        showWarning(kind, request.url.toString(), error.description?.toString() ?: "")
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
        if (!request.isForMainFrame) return
        val code = errorResponse.statusCode
        if (code >= 400) showWarning(if (code == 404) "notfound" else "http", request.url.toString(), "HTTP $code")
    }

    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        val host = error.url.let { hostOf(it) }
        if (SslBypass.hosts.contains(host)) {
            handler.proceed()
            return
        }
        // 子资源（favicon、统计脚本、图片等）证书错误不能把整个页面替换成错误页；
        // 浏览器只阻断该子资源，主页面继续显示。否则会出现“页面正常却突然提示证书错误”。
        val current = view.url
        if (!current.isNullOrBlank() && error.url != current) {
            handler.cancel()
            return
        }
        handler.cancel()
        val detail = when (error.primaryError) {
            SslError.SSL_EXPIRED -> L("证书已过期")
            SslError.SSL_IDMISMATCH -> L("证书与网站域名不匹配")
            SslError.SSL_NOTYETVALID -> L("证书尚未生效")
            SslError.SSL_UNTRUSTED -> L("证书颁发机构不受信任")
            else -> L("证书无效")
        }
        showWarning("ssl", error.url, detail)
        page.security = Security.INSECURE
    }

    override fun onFormResubmission(view: WebView, resend: Message, dontResend: Message) {
        com.qingfeng.browser.core.Toasts.show(L("页面已过期，请重新填写表单"))
        dontResend.sendToTarget()
    }

}

class PageChrome(val tab: Tab, val page: PageState) : WebChromeClient() {

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        if (view !== page.webView) return
        page.progress = newProgress / 100f
        if (newProgress >= 100) AppScope.launch { delay(120); if (view === page.webView && view.progress >= 100) page.loading = false }
        else page.loading = true
    }

    override fun onReceivedTitle(view: WebView, title: String) {
        page.title = title
        Tabs.scheduleSave()
    }

    override fun onReceivedIcon(view: WebView, icon: Bitmap) {
        page.favicon = icon
    }

    override fun onReceivedTouchIconUrl(view: WebView, url: String, precomposed: Boolean) { }

    override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
        UiEvents.postJs(UiEvents.JsDialogReq(tab.id, "alert", siteTitle(url), message, null, result, null))
        return true
    }

    override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
        UiEvents.postJs(UiEvents.JsDialogReq(tab.id, "confirm", siteTitle(url), message, null, result, null))
        return true
    }

    override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String, result: JsPromptResult): Boolean {
        UiEvents.postJs(UiEvents.JsDialogReq(tab.id, "prompt", siteTitle(url), message, defaultValue, null, result))
        return true
    }

    private fun siteTitle(url: String): String = com.qingfeng.browser.core.fmt(L("%s 显示"), hostOf(url).ifBlank { url })

    override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
        val host = hostOf(origin)
        val perm = SitePermissions.get(host, SitePermissions.KIND_LOCATION)
        val hasRuntime = ContextCompat.checkSelfPermission(App.ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(App.ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        when {
            perm == "deny" -> callback.invoke(origin, false, false)
            perm == "allow" && hasRuntime -> callback.invoke(origin, true, false)
            else -> {
                val cur = UiEvents.permission.value
                if (cur == null) {
                    UiEvents.permission.value = UiEvents.PermReq(tab.id, "location", host, origin, callback, null)
                } else callback.invoke(origin, false, false)
            }
        }
    }

    override fun onGeolocationPermissionsHidePrompt() { }

    override fun onPermissionRequest(request: PermissionRequest) {
        val host = hostOf(request.origin.toString())
        val resources = request.resources
        val wantsCamera = resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        val wantsMic = resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (!wantsCamera && !wantsMic) { request.deny(); return }
        // 用户可全局关闭网页摄像头/麦克风；关闭时连站点权限弹窗都不再出现。
        if (!App.settings.value.webrtcEnabled) {
            request.deny()
            com.qingfeng.browser.core.Toasts.show(com.qingfeng.browser.core.L("网页摄像头/麦克风已在设置中关闭"))
            return
        }
        val camPerm = SitePermissions.get(host, SitePermissions.KIND_CAMERA)
        val micPerm = SitePermissions.get(host, SitePermissions.KIND_MIC)
        val camRuntime = ContextCompat.checkSelfPermission(App.ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val micRuntime = ContextCompat.checkSelfPermission(App.ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        // 摄像头和麦克风必须分别校验站点权限；麦克风设为拒绝时不能因为摄像头允许而一起放行。
        val granted = ArrayList<String>()
        if (wantsCamera && camPerm == "allow" && camRuntime) granted.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        if (wantsMic && micPerm == "allow" && micRuntime) granted.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (granted.isNotEmpty()) {
            request.grant(granted.toTypedArray())
            return
        }
        val askCamera = wantsCamera && (camPerm == "ask" || (camPerm == "allow" && !camRuntime))
        val askMic = wantsMic && (micPerm == "ask" || (micPerm == "allow" && !micRuntime))
        val kind = when {
            askCamera && askMic -> "camera_mic"
            askCamera -> "camera"
            askMic -> "microphone"
            else -> { request.deny(); return }
        }
        val cur = UiEvents.permission.value
        if (cur == null) UiEvents.permission.value = UiEvents.PermReq(tab.id, kind, host, request.origin.toString(), null, request)
        else request.deny()
    }

    override fun onPermissionRequestCanceled(request: PermissionRequest) {
        if (UiEvents.permission.value?.request === request) UiEvents.permission.value = null
    }

    override fun onShowFileChooser(webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams): Boolean {
        UiEvents.chooser.value?.let { it.cb.onReceiveValue(null) }
        UiEvents.chooser.value = UiEvents.ChooserReq(
            tab.id, filePathCallback,
            fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE,
            fileChooserParams.acceptTypes.joinToString(","),
        )
        return true
    }

    override fun onShowCustomView(view: View, callback: CustomViewCallback) {
        page.fullscreenView = view
        page.customViewCallback = callback
        Tabs.fullscreen.value = tab.id
    }

    override fun onHideCustomView() {
        page.fullscreenView = null
        page.customViewCallback?.onCustomViewHidden()
        page.customViewCallback = null
        if (Tabs.fullscreen.value == tab.id) Tabs.fullscreen.value = -1
    }

    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        val ctx = view.context
        val transport = WebView(ctx)
        val behavior = App.settings.value.newLinkBehavior
        transport.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                transport.destroy()
                if (behavior == "current") {
                    page.webView!!.loadUrl(url)
                } else {
                    Tabs.newTab(url = url, incognito = tab.incognito, background = behavior == "background")
                }
                return true
            }
        }
        (resultMsg.obj as WebView.WebViewTransport).webView = transport
        resultMsg.sendToTarget()
        return true
    }

    override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
        val line = "[${consoleMessage.messageLevel()}] ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})"
        if (page.console.size > 500) page.console.removeFirst()
        page.console.addLast(line)
        return true
    }
}

/** 网页通知 */
data class WebNotification(
    val id: Long,
    val time: Long,
    val host: String,
    val title: String,
    val body: String,
    val url: String,
)

object WebNotifier {
    private val _history = kotlinx.coroutines.flow.MutableStateFlow<List<WebNotification>>(emptyList())
    /** 本次运行收到的网页通知，可在 设置 → 网页通知 中查看 */
    val history: kotlinx.coroutines.flow.StateFlow<List<WebNotification>> = _history

    private val nextNotificationId = java.util.concurrent.atomic.AtomicLong(0)

    fun clearHistory() { _history.value = emptyList() }

    fun show(tab: Tab, title: String, body: String, iconUrl: String, url: String) {
        val ctx = App.ctx
        // 系统通知权限未授予时，Android 13+ 会静默丢弃通知。这里主动补一次申请，
        // 用户授权后继续发送，避免“网页点测试通知毫无反应”。
        if (!Notifications.granted(ctx)) {
            // JS 桥回调在 WebView 的 JavaBridge 线程，权限 launcher 必须在主线程调用。
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                val activity = MainActivityRef.get()
                if (activity == null) {
                    com.qingfeng.browser.core.Toasts.show(L("请在系统设置中允许通知"))
                } else {
                    activity.ensureNotificationPermission { ok ->
                        if (ok) showNow(tab, title, body, iconUrl, url)
                        else com.qingfeng.browser.core.Toasts.show(L("请在系统设置中允许通知，才能显示网页通知"))
                    }
                }
            }
            return
        }
        showNow(tab, title, body, iconUrl, url)
    }

    private fun showNow(tab: Tab, title: String, body: String, iconUrl: String, url: String) {
        val ctx = App.ctx
        val host = tab.page.host()
        _history.value = (listOf(
            WebNotification(System.currentTimeMillis(), System.currentTimeMillis(), host, title, body, url)
        ) + _history.value).take(100)
        AppScope.launch(Dispatchers.IO) {
            var large: Bitmap? = null
            if (iconUrl.isNotBlank() && (iconUrl.startsWith("https://") || iconUrl.startsWith("http://"))) {
                try {
                    Http.client.newCall(okhttp3.Request.Builder().url(iconUrl).build()).execute().use { r ->
                        if (r.isSuccessful) r.body?.byteStream()?.use { android.graphics.BitmapFactory.decodeStream(it) }?.let { large = it }
                    }
                } catch (_: Exception) { }
            }
            if (large == null) {
                try {
                    File(Files.icons(ctx), sha1(host) + ".png").takeIf { it.exists() }?.let { large = android.graphics.BitmapFactory.decodeFile(it.path) }
                } catch (_: Exception) { }
            }
            withContext(Dispatchers.Main) {
                val id = 400000 + (nextNotificationId.incrementAndGet() % 100000).toInt()
                val n = Notifications.builder(ctx, Notifications.CH_WEB)
                    .setContentTitle(if (host.isNotBlank()) "$title · $host" else title)
                    .setContentText(body.ifBlank { title })
                    .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(body.ifBlank { title }))
                    .setLargeIcon(large)
                    .setContentIntent(Notifications.appIntent(ctx, "com.qingfeng.browser.OPEN_URL", url, id))
                    .setGroup("web-$host")
                    .build()
                Notifications.notify(ctx, id, n)
            }
        }
    }

    private val Notifications get() = com.qingfeng.browser.core.Notifications
}

/** 拦截到的网页下载，等待确认 */
data class PendingDownload(
    val url: String,
    val ua: String?,
    val disposition: String?,
    val mime: String?,
    val referer: String?,
    val incognito: Boolean = false,
)
