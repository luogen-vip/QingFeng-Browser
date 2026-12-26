package com.qingfeng.browser.browser

import android.content.Context
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.features.bookmarks.Bookmarks
import com.qingfeng.browser.features.downloads.Downloads
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.QIconButton
import androidx.compose.runtime.key
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.SheetHeader
import com.qingfeng.browser.ui.ToolSheet
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/** “更多”面板与网页操作 */
@Composable
fun BrowserMenuSheet(tab: Tab) {
    val settings by App.settings.collectAsState()
    val c = colors()
    var bookmarkDialog by remember { mutableStateOf(false) }
    var textSize by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(settings.textZoom / 100f) }
    var siteInfo by remember { mutableStateOf(false) }
    var splitChoice by remember { mutableStateOf(false) }
    var quickSiteDialog by remember { mutableStateOf(false) }
    var uaQuick by remember { mutableStateOf(false) }
    var historyQuick by remember { mutableStateOf(false) }
    var downloadQuick by remember { mutableStateOf(false) }
    var bookmarkQuick by remember { mutableStateOf(false) }
    var videoSniff by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var captureMenu by remember { mutableStateOf(false) }
    var pageMeta by remember { mutableStateOf<PageMeta.Info?>(null) }
    var refreshUi by remember { mutableStateOf(0) }
    var wsLogs by remember { mutableStateOf<List<WebSocketMonitor.Entry>?>(null) }
    val page = tab.page
    val hasPage = !tab.showHome && page.url.isNotBlank()
    val downloadTasks by com.qingfeng.browser.features.downloads.Downloads.tasks.collectAsState()
    val filterLabel = when (settings.webFilter) {
        "grayscale" -> L("灰度")
        "invert" -> L("反色")
        else -> L("关")
    }
    val orientationLabel = when (settings.forceOrientation) {
        "portrait" -> L("竖屏")
        "landscape" -> L("横屏")
        else -> L("自动")
    }
    val activeDownloads = downloadTasks.count { it.active && !com.qingfeng.browser.features.downloads.Downloads.isConfirming(it.id) }

    ToolSheet(
        onDismiss = { BrowserUi.menu.value = false },
        header = {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon("shield", tint = c.primary, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                QText(
                    if (settings.blockAds) L("已拦截 %d 个广告").replace("%d", tab.adCount.toString()) else L("广告拦截已关闭"),
                    fontSize = 13.sp, color = c.sub, modifier = Modifier.weight(1f),
                )
                QIconButton("settings", { BrowserUi.menu.value = false; Router.clear(); Router.push("settings") }, size = 36.dp, iconSize = 20.dp)
            }
        },
        items = listOf(
            MenuEntry("plus", L("新建标签"), { Tabs.newTab(incognito = Tabs.incognitoMode.value) }),
            MenuEntry("incognito", L("无痕模式"), { Tabs.newIncognito() }),
            MenuEntry(if (tab.split != null) "close" else "split", if (tab.split != null) L("关闭分屏") else L("分屏"), {
                if (tab.split != null) Tabs.closeSplit(tab) else splitChoice = true
            }, keepOpen = true),
            MenuEntry("refresh", if (page.loading) L("停止加载") else L("刷新"), { if (page.loading) Tabs.nav(tab, "stop") else Tabs.nav(tab, "reload") }, show = hasPage),
            MenuEntry(if (tab.muted) "mute" else "volume", if (tab.muted) L("恢复这个标签的声音") else L("静音这个标签"), {
                TabAudio.toggle(tab)
            }, trailing = if (tab.muted) L("已静音") else "", keepOpen = true),
            MenuEntry("share", L("分享网页"), { shareText(App.ctx, page.url) }, show = hasPage),
            MenuEntry("apk", L("网页打包"), {
                BrowserUi.menu.value = false
                Router.push("app_packer", mapOf("url" to page.url, "title" to page.title, "tab" to tab.id.toString()))
            }, show = hasPage),
            MenuEntry("copy", L("复制链接"), { PageTools.copyLink(page.url, page.title) }, show = hasPage),
            MenuEntry("unlock", L("解除复制限制"), { PageTools.unlockCopy(tab) }, show = hasPage),
            MenuEntry("arrow_down", L("自动滚动"), { PageTools.toggleAutoScroll(tab) }, show = hasPage, keepOpen = true),
            MenuEntry("open_in_new", L("新标签打开"), { Tabs.newTab(page.url) }, show = hasPage),
            MenuEntry("home", L("添加到桌面"), {
                com.qingfeng.browser.features.shortcuts.SiteShortcut.pin(App.ctx, page.title, page.url)
            }, show = hasPage),
            MenuEntry("star", L("添加到首页快捷网站"), { quickSiteDialog = true }, show = hasPage, keepOpen = true),
            MenuEntry(if (Bookmarks.isBookmarked(page.url)) "star_filled" else "star", L("收藏书签"), { bookmarkDialog = true }, show = hasPage, keepOpen = true),
            MenuEntry("bookmark", L("书签"), { BrowserUi.menu.value = false; Router.push("bookmarks") }, keepOpen = true, onLongClick = { bookmarkQuick = true }),
            MenuEntry("history", L("历史记录"), { BrowserUi.menu.value = false; Router.push("history") }, keepOpen = true, onLongClick = { historyQuick = true }),
            MenuEntry("download", L("下载管理"), { BrowserUi.menu.value = false; Router.push("downloads") }, trailing = if (activeDownloads > 0) activeDownloads.toString() else "", keepOpen = true, onLongClick = { downloadQuick = true }),
            MenuEntry("video", L("视频/音频嗅探"), {
                val wv = tab.page.webView
                if (wv == null) {
                    Toasts.show(L("当前页面还没有加载完成"))
                } else {
                    // 网络层已经抓到的地址先立即展示，避免脚本注入慢/被站点拦截时
                    // 用户点了半天没有任何反馈。
                    VideoSniffer.merge(emptyList(), tab.page).takeIf { it.isNotEmpty() }?.let { videoSniff = it }
                    wv.evaluateJavascript(VideoSniffer.SCAN_JS) { raw ->
                        val list = VideoSniffer.merge(VideoSniffer.parse(raw), tab.page)
                        if (list.isEmpty()) {
                            // 页面脚本没拿到时，用“页面资源”的同一套 DOM 扫描兜底：
                            // 这条链路已经能在真机识别到图片/视频/音频，不能让它和视频嗅探各说各话。
                            AppScope.launch {
                                val res = PageResources.load(tab.id)
                                val extra = ArrayList<MediaItem>()
                                res?.videos?.forEach { extra += MediaItem(it.url, tab.page.url, "video", it.name, it.cover) }
                                res?.audios?.forEach { extra += MediaItem(it.url, tab.page.url, "audio", it.name, it.cover) }
                                val merged = VideoSniffer.merge(emptyList(), tab.page) + extra
                                if (merged.isNotEmpty()) {
                                    videoSniff = merged.distinctBy { it.url }
                                } else if (videoSniff.isEmpty()) {
                                    Toasts.show(L("没有嗅探到视频/音频地址；有些站点用 blob 流或 DRM 加密，只能长按视频复制"))
                                }
                            }
                        } else {
                            videoSniff = list
                            // 网络嗅探只能给地址，用户分不清对应网页里的哪一个视频；
                            // 再用页面 DOM 的名称/封面补一次，列表显示“标题 + 地址 + 排名”。
                            AppScope.launch {
                                val res = PageResources.load(tab.id) ?: return@launch
                                val names = HashMap<String, MediaItem>()
                                res.videos.forEach { names[it.url] = MediaItem(it.url, tab.page.url, "video", it.name, it.cover) }
                                res.audios.forEach { names[it.url] = MediaItem(it.url, tab.page.url, "audio", it.name, it.cover) }
                                videoSniff = videoSniff.map { m ->
                                    names[m.url]?.let { n -> m.copy(name = n.name.ifBlank { m.name }, cover = n.cover.ifBlank { m.cover }, kind = if (m.kind == "media" || m.kind.isBlank()) n.kind else m.kind) } ?: m
                                }
                            }
                        }
                    }
                }
            }, show = hasPage, keepOpen = true),
            MenuEntry("image", L("网页截图"), { captureMenu = true }, show = hasPage, keepOpen = true),
            MenuEntry("grid", L("二维码"), {
                BrowserUi.menu.value = false
                Router.push("qr_code", mapOf("url" to page.url, "tabId" to tab.id.toString()))
            }, show = hasPage),
            MenuEntry("camera", L("扫一扫"), {
                BrowserUi.menu.value = false
                Router.push("qr_scan")
            }, keepOpen = true),
            MenuEntry("info", L("页面元信息"), {
                val id = tab.id
                AppScope.launch {
                    val info = PageMeta.load(id)
                    if (info == null) Toasts.show(L("没有读取到页面元信息"))
                    else pageMeta = info
                }
            }, show = hasPage, keepOpen = true),
            MenuEntry("image", L("页面资源"), {
                BrowserUi.menu.value = false
                Router.push("page_resources", mapOf("tabId" to tab.id.toString()))
            }, show = hasPage),
            MenuEntry("code", L("WebSocket 日志"), {
                val id = tab.id
                AppScope.launch {
                    val logs = WebSocketMonitor.logs(id)
                    if (logs.isEmpty()) Toasts.show(L("当前页面还没有 WebSocket 连接"))
                    else wsLogs = logs
                }
            }, show = hasPage, keepOpen = true),
            MenuEntry("find", L("页内查找"), { BrowserUi.finding.value = true }, show = hasPage),
            MenuEntry("refresh", L("定时刷新"), {
                val current = AutoRefresh.interval(tab.id)
                val next = when (current) {
                    0 -> 30
                    30 -> 60
                    60 -> 300
                    300 -> 600
                    else -> 0
                }
                AutoRefresh.set(tab.id, next)
                refreshUi++
                Toasts.show(
                    if (next == 0) L("已关闭定时刷新")
                    else L("每 %s 自动刷新一次").format(AutoRefresh.label(next))
                )
            }, trailing = refreshUi.let { AutoRefresh.label(AutoRefresh.interval(tab.id)) }, keepOpen = true, show = hasPage),
            MenuEntry("arrow_up", L("回到顶部"), {
                val wv = tab.page.webView
                if (wv != null) {
                    // 文字放大后页面可能是内部容器在滚动；页面惯性滑动时只调用一次会被惯性带回下方。
                    // 连续约 700ms 强制归零，并同时压制 WebView 自身的 fling。
                    val js = "(function(){try{var t0=Date.now();function top(){window.scrollTo(0,0);" +
                        "document.documentElement.scrollTop=0;document.body.scrollTop=0;" +
                        "var es=document.querySelectorAll('body *');for(var i=0;i<es.length;i++){var e=es[i];" +
                        "if(e.scrollTop>0)e.scrollTop=0;}" +
                        "if(Date.now()-t0<700)requestAnimationFrame(top);}top();}catch(e){}})()"
                    val until = android.os.SystemClock.uptimeMillis() + 700
                    val pin = object : Runnable {
                        override fun run() {
                            wv.scrollTo(0, 0)
                            if (android.os.SystemClock.uptimeMillis() < until) wv.postDelayed(this, 16)
                        }
                    }
                    wv.post(pin)
                    wv.evaluateJavascript(js, null)
                }
            }, show = hasPage),
            MenuEntry(if (settings.themeMode == "dark") "sun" else "moon", if (settings.themeMode == "dark") L("切换浅色界面") else L("切换深色界面"), {
                val next = if (settings.themeMode == "dark") "light" else "dark"
                SettingsStore.update { it.copy(themeMode = next) }
                Toasts.show(if (next == "dark") L("已切换为深色界面") else L("已切换为浅色界面"))
            }, keepOpen = true),
            MenuEntry("moon", if (settings.webDarkMode) L("关闭网页深色") else L("网页深色模式"), {
                val next = !settings.webDarkMode
                SettingsStore.update { it.copy(webDarkMode = next) }
                Engine.applyRuntimeSettings()
                Toasts.show(if (next) L("网页深色模式已开启") else L("网页深色模式已关闭"))
            }, trailing = if (settings.webDarkMode) L("开") else L("关"), keepOpen = true),
            MenuEntry("image", L("页面滤镜"), {
                val next = when (settings.webFilter) {
                    "none" -> "grayscale"
                    "grayscale" -> "invert"
                    else -> "none"
                }
                SettingsStore.update { it.copy(webFilter = next) }
                tab.allPages().forEach { p ->
                    p.webView?.evaluateJavascript(PageFilter.js(next), null)
                }
                Toasts.show(
                    when (next) {
                        "grayscale" -> L("已开启页面灰度（护眼）")
                        "invert" -> L("已开启页面反色")
                        else -> L("已关闭页面滤镜")
                    }
                )
            }, trailing = filterLabel, keepOpen = true),
            MenuEntry("shield", L("指纹防护"), {
                val next = !settings.fingerprintProtect
                SettingsStore.update { it.copy(fingerprintProtect = next) }
                tab.allPages().forEach { p -> p.webView?.reload() }
                Toasts.show(if (next) L("已开启指纹防护，刷新页面后生效") else L("已关闭指纹防护"))
            }, trailing = if (settings.fingerprintProtect) L("开") else L("关"), keepOpen = true),
            MenuEntry("fullscreen", L("屏幕方向"), {
                val next = when (settings.forceOrientation) {
                    "auto" -> "portrait"
                    "portrait" -> "landscape"
                    else -> "auto"
                }
                SettingsStore.update { it.copy(forceOrientation = next) }
                MainActivityRef.get()?.applyOrientation(next)
                Toasts.show(
                    when (next) {
                        "portrait" -> L("已强制竖屏")
                        "landscape" -> L("已强制横屏")
                        else -> L("已恢复自动旋转")
                    }
                )
            }, trailing = orientationLabel, keepOpen = true),
            MenuEntry("sun", L("屏幕常亮"), {
                val next = !settings.keepScreenOn
                SettingsStore.update { it.copy(keepScreenOn = next) }
                MainActivityRef.get()?.syncKeepScreenOn()
                Toasts.show(if (next) L("已开启屏幕常亮") else L("已关闭屏幕常亮"))
            }, trailing = if (settings.keepScreenOn) L("开") else L("关"), keepOpen = true),
            MenuEntry("text_size", L("文字大小"), { textSize = true }, keepOpen = true),
            MenuEntry("source", L("阅读模式"), {
                BrowserUi.menu.value = false
                Router.push("reader_view", mapOf("tabId" to tab.id.toString(), "url" to page.url))
            }, show = hasPage),
            MenuEntry("audio", L("当音频听"), { Listen.start(tab) }, show = hasPage),
            MenuEntry(
                if (settings.desktopMode || settings.userAgentMode == "desktop") "mobile" else "desktop",
                if (settings.desktopMode || settings.userAgentMode == "desktop") L("切换为手机模式") else L("切换为电脑模式"),
                {
                    val next = !(settings.desktopMode || settings.userAgentMode == "desktop")
                    SettingsStore.update { it.copy(desktopMode = next, userAgentMode = if (next) "desktop" else "mobile") }
                    Engine.applyRuntimeSettings()
                    Toasts.show(if (next) L("已切换为电脑模式") else L("已切换为手机模式"))
                    BrowserUi.menu.value = false
                },
                keepOpen = true,
                onLongClick = { uaQuick = true },
            ),
            MenuEntry("adblock", L("广告拦截"), {
                val next = !settings.blockAds
                SettingsStore.update { it.copy(blockAds = next) }
                Toasts.show(if (next) L("广告拦截已开启") else L("广告拦截已关闭"))
            }, trailing = if (settings.blockAds) L("开") else L("关")),
            MenuEntry("image", L("加载图片"), {
                val next = !settings.loadImages
                SettingsStore.update { it.copy(loadImages = next) }
                // 省流量开关必须立刻作用到已经打开的 WebView，否则用户看到的是“打开了但图片仍不加载”。
                Engine.applyRuntimeSettings()
                tab.allPages().forEach { it.webView?.reload() }
                Toasts.show(if (next) L("已恢复加载图片") else L("已开启省流量模式"))
            }, trailing = if (settings.loadImages) L("开") else L("关")),
            MenuEntry("edit", L("表单草稿"), {
                val next = !settings.formDraft
                SettingsStore.update { it.copy(formDraft = next) }
                tab.allPages().forEach { p -> p.webView?.reload() }
                Toasts.show(if (next) L("已开启表单草稿，刷新页面后生效") else L("已关闭表单草稿"))
            }, trailing = if (settings.formDraft) L("开") else L("关"), keepOpen = true),
            MenuEntry("copy", L("剪贴板读取确认"), {
                val next = !settings.clipboardPrompt
                SettingsStore.update { it.copy(clipboardPrompt = next) }
                tab.allPages().forEach { p -> p.webView?.reload() }
                Toasts.show(if (next) L("网页读取剪贴板时会先询问") else L("已允许网页静默读取剪贴板"))
            }, trailing = if (settings.clipboardPrompt) L("询问") else L("放行"), keepOpen = true),
            MenuEntry("camera", L("网页摄像头/麦克风"), {
                val next = !settings.webrtcEnabled
                SettingsStore.update { it.copy(webrtcEnabled = next) }
                Toasts.show(if (next) L("已允许网页请求摄像头/麦克风") else L("已禁止网页使用摄像头/麦克风"))
            }, trailing = if (settings.webrtcEnabled) L("开") else L("关"), keepOpen = true),
            MenuEntry("shield", L("WebSocket 连接"), {
                val next = !settings.blockWebSocket
                SettingsStore.update { it.copy(blockWebSocket = next) }
                tab.allPages().forEach { p -> p.webView?.reload() }
                Toasts.show(if (next) L("已禁止网页建立 WebSocket，刷新后生效") else L("已允许网页 WebSocket"))
            }, trailing = if (settings.blockWebSocket) L("禁止") else L("允许"), keepOpen = true),
            MenuEntry("code", L("JavaScript"), {
                val next = !settings.javaScript
                SettingsStore.update { it.copy(javaScript = next) }
                Engine.applyRuntimeSettings()
                tab.allPages().forEach { it.webView?.reload() }
                Toasts.show(if (next) L("JavaScript 已开启") else L("JavaScript 已关闭"))
            }, trailing = if (settings.javaScript) L("开") else L("关")),
            MenuEntry("zoom_in", L("强制缩放"), {
                val next = !settings.forceZoom
                SettingsStore.update { it.copy(forceZoom = next) }
                Toasts.show(if (next) L("已开启强制缩放") else L("已关闭强制缩放"))
            }, trailing = if (settings.forceZoom) L("开") else L("关")),
            MenuEntry("file", L("保存为 MHTML"), { saveMhtml(tab) }, show = hasPage),
            MenuEntry("download", L("离线保存正文"), {
                BrowserUi.menu.value = false
                com.qingfeng.browser.features.offline.OfflineArticles.save(tab.id)
            }, show = hasPage),
            MenuEntry("globe", L("离线保存网页"), {
                BrowserUi.menu.value = false
                com.qingfeng.browser.features.offline.OfflineArticles.savePage(tab.id)
            }, show = hasPage),
            MenuEntry("storage", L("离线缓存列表"), {
                BrowserUi.menu.value = false
                Router.push("offline_pages")
            }, keepOpen = true),
            MenuEntry("print", L("导出 PDF"), { exportPdf(tab) }, show = hasPage),
            MenuEntry("html", L("查看源码"), {
                Router.push("source", mapOf("url" to Uri.encode(page.url).toString(), "tabId" to tab.id.toString()))
            }, show = hasPage),
            MenuEntry("volume", L("朗读整页"), {
                BrowserUi.menu.value = false
                tab.readerActive = true
                val reader = com.qingfeng.browser.features.reader.Reader.state.value
                if (reader.tabId != tab.id || reader.selection) {
                    com.qingfeng.browser.features.reader.Reader.start(tab.id)
                }
            }, show = hasPage),
            MenuEntry("select", L("朗读选中"), {
                BrowserUi.menu.value = false
                com.qingfeng.browser.features.reader.Reader.readSelectionFromPage(tab.id)
            }, show = hasPage),
            MenuEntry("info", L("网页信息与权限"), { siteInfo = true }, show = hasPage, keepOpen = true),
            MenuEntry("globe", L("HTTP 代理"), {
                BrowserUi.menu.value = false
                Router.push("proxy_settings")
            }, trailing = if (settings.proxyEnabled) L("开") else L("关"), keepOpen = true),
            MenuEntry("settings", L("设置"), { Router.push("settings") }),
        ),
    )

    if (uaQuick) {
        val current = if (settings.userAgentMode == "custom") settings.customUA else ""
        ListMenu(
            com.qingfeng.browser.features.settings.UA_PRESETS.map { p ->
                MenuEntry(
                    if (p.desktop) "desktop" else "mobile", L(p.name),
                    { com.qingfeng.browser.features.settings.applyUaPreset(p); uaQuick = false; BrowserUi.menu.value = false },
                    trailing = if (current == p.ua) "✓" else "",
                )
            },
            onDismiss = { uaQuick = false },
            title = L("长按快捷切换浏览器标识"),
        )
    }
    if (historyQuick) {
        val items = remember(historyQuick) { com.qingfeng.browser.features.history.History.all().take(15) }
        ListMenu(
            items.map { h ->
                val shown = h.title.trim().ifBlank {
                    h.url.substringAfter("://").substringBefore("/").ifBlank { L("无标题页面") }
                }
                MenuEntry(
                    "history", shown,
                    {
                        historyQuick = false; BrowserUi.menu.value = false
                        Tabs.openUrl(h.url, newTab = false)
                    },
                    subtitle = com.qingfeng.browser.core.fmtTime(h.time),
                    leadingUrl = h.url,
                )
            } + MenuEntry("list", L("查看全部历史记录"), { historyQuick = false; BrowserUi.menu.value = false; Router.push("history") }),
            onDismiss = { historyQuick = false },
            title = L("最近的历史记录"),
        )
    }
    if (captureMenu) {
        ListMenu(
            listOf(
                MenuEntry("image", L("可视区域截图"), {
                    captureMenu = false
                    BrowserUi.menu.value = false
                    PageCapture.capture(tab.id, false)
                }),
                MenuEntry("fullscreen", L("整页长截图"), {
                    captureMenu = false
                    BrowserUi.menu.value = false
                    PageCapture.capture(tab.id, true)
                }),
            ),
            onDismiss = { captureMenu = false },
            title = L("网页截图"),
        )
    }
    if (videoSniff.isNotEmpty()) {
        val items = ArrayList<MenuEntry>()
        videoSniff.take(20).forEachIndexed { i, item ->
            val kindLabel = when (item.kind) {
                "video" -> L("视频")
                "audio" -> L("音频")
                "hls" -> "HLS"
                "dash" -> "DASH"
                "segment" -> L("分片")
                "blob" -> "blob"
                else -> L("媒体")
            }
            val ctx = item.name.ifBlank { VideoSniffer.label(item.url) }
            val label = "$kindLabel ${i + 1} · " + ctx
            if (item.url.startsWith("http://", true) || item.url.startsWith("https://", true)) {
                items += MenuEntry("play", L("播放/预览：%s").format(label), {
                    videoSniff = emptyList()
                    BrowserUi.menu.value = false
                    Router.push("media_viewer", mapOf(
                        "url" to item.url,
                        "name" to (item.name.ifBlank { VideoSniffer.label(item.url) }),
                        "video" to if (item.kind == "audio") "0" else "1",
                        "referer" to item.referer.ifBlank { page.url },
                        "cover" to item.cover,
                    ))
                }, subtitle = item.url.take(120), leadingUrl = item.referer.ifBlank { page.url })
            }
            items += MenuEntry("copy", L("复制地址：%s").format(label), {
                copyToClipboard(App.ctx, item.url)
                videoSniff = emptyList()
            }, subtitle = item.url.take(120), leadingUrl = item.referer.ifBlank { page.url })
            if (item.url.startsWith("http://", true) || item.url.startsWith("https://", true)) {
                items += MenuEntry("download", L("下载：%s").format(label), {
                    Downloads.submit(
                        item.url, com.qingfeng.browser.core.Http.ua(), null,
                        if (item.kind == "audio") "audio/mpeg" else "video/mp4",
                        item.referer.ifBlank { page.url },
                    )
                    videoSniff = emptyList()
                }, subtitle = item.url.take(120), leadingUrl = item.referer.ifBlank { page.url })
            }
            items += MenuEntry("open_in_new", L("新标签打开：%s").format(label), {
                Tabs.openUrl(item.url, newTab = true)
                videoSniff = emptyList()
            }, subtitle = item.url.take(120), leadingUrl = item.referer.ifBlank { page.url })
        }
        items += MenuEntry("close", L("关闭"), { videoSniff = emptyList() })
        ListMenu(items, onDismiss = { videoSniff = emptyList() }, title = L("嗅探到 %d 个视频/音频").format(videoSniff.size))
    }
    pageMeta?.let { info ->
        val rows = info.rows()
        val dump = rows.joinToString("\n") { (k, v) -> "$k：$v" }
        ListMenu(
            listOf(
                MenuEntry("copy", L("复制全部信息"), {
                    copyToClipboard(App.ctx, dump)
                    Toasts.show(L("已复制页面元信息"))
                }),
            ) + rows.map { (k, v) ->
                MenuEntry("copy", k, {
                    copyToClipboard(App.ctx, v)
                    Toasts.show(L("已复制") + k)
                }, subtitle = v.take(300))
            },
            onDismiss = { pageMeta = null },
            title = L("页面元信息"),
        )
    }

    wsLogs?.let { logs ->
        ListMenu(
            listOf(
                MenuEntry("trash", L("清空日志"), {
                    WebSocketMonitor.clear(tab.id)
                    wsLogs = null
                    Toasts.show(L("已清空 WebSocket 日志"))
                }),
            ) + logs.takeLast(20).map { e ->
                MenuEntry(
                    "code",
                    e.type + " · " + e.url.take(60),
                    {
                        copyToClipboard(App.ctx, e.data.ifBlank { e.url })
                        Toasts.show(L("已复制 WebSocket 内容"))
                    },
                    subtitle = e.data.ifBlank { e.url },
                )
            },
            onDismiss = { wsLogs = null },
            title = L("WebSocket 日志（最近 20 条）"),
        )
    }

    if (bookmarkQuick) {
        val items = remember(bookmarkQuick) { Bookmarks.all().filter { it.isFolder == 0 }.take(15) }
        ListMenu(
            items.map { b ->
                MenuEntry("bookmark", b.title.ifBlank { b.url }, {
                    bookmarkQuick = false; BrowserUi.menu.value = false
                    Tabs.openUrl(b.url, newTab = false)
                })
            } + MenuEntry("list", L("管理全部书签"), { bookmarkQuick = false; BrowserUi.menu.value = false; Router.push("bookmarks") }),
            onDismiss = { bookmarkQuick = false },
            title = L("书签"),
        )
    }
    if (downloadQuick) {
        val active = downloadTasks.filter { it.active && !Downloads.isConfirming(it.id) }.take(8)
        val done = downloadTasks.filter { it.status == com.qingfeng.browser.features.downloads.DownloadTask.STATUS_DONE }.take(8)
        QDialog(
            onDismiss = { downloadQuick = false },
            title = L("下载任务"),
            buttons = {
                QButton(L("打开下载管理"), { downloadQuick = false; BrowserUi.menu.value = false; Router.push("downloads") }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Primary)
            },
        ) {
            Column(Modifier.fillMaxWidth()) {
                if (active.isEmpty() && done.isEmpty()) QText(L("还没有下载任务"), color = c.sub, fontSize = 13.sp)
                (active + done).take(10).forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp).tap {
                            downloadQuick = false; BrowserUi.menu.value = false
                            if (t.status == com.qingfeng.browser.features.downloads.DownloadTask.STATUS_DONE && t.filePath.isNotBlank()) {
                                Router.push("preview", mapOf("path" to t.filePath, "name" to t.fileName))
                            } else Router.push("downloads")
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        com.qingfeng.browser.features.preview.FileThumb(t.filePath, t.fileName, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            QText(t.fileName, fontSize = 13.sp, maxLines = 1)
                            QText(
                                if (t.status == com.qingfeng.browser.features.downloads.DownloadTask.STATUS_DONE) L("已完成")
                                else L("下载中") + " " + (if (t.totalBytes > 0) "${(t.receivedBytes * 100 / t.totalBytes)}%" else com.qingfeng.browser.core.fmtSize(t.receivedBytes)),
                                color = c.sub, fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
        }
    }
    if (quickSiteDialog) {
        var qsName by remember(page.url) { mutableStateOf(page.title.ifBlank { page.host() }) }
        var qsUrl by remember(page.url) { mutableStateOf(page.url) }
        QDialog(
            onDismiss = { quickSiteDialog = false },
            title = L("添加到首页快捷网站"),
            buttons = {
                QButton(L("取消"), { quickSiteDialog = false }, Modifier.weight(1f), style = com.qingfeng.browser.ui.BtnStyle.Outline)
                QButton(L("添加"), {
                    val ok = com.qingfeng.browser.core.QuickSites.add(qsName, qsUrl)
                    Toasts.show(if (ok) L("已添加到首页快捷网站") else L("该网站已在首页快捷网站"))
                    if (ok) { quickSiteDialog = false; BrowserUi.menu.value = false }
                }, Modifier.weight(1f), style = com.qingfeng.browser.ui.BtnStyle.Primary, enabled = qsUrl.trim().startsWith("http"))
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.qingfeng.browser.browser.SiteIcon(qsUrl.trim(), 44.dp, radius = 10.dp, placeholder = "star")
                Spacer(Modifier.width(12.dp))
                QText(L("确认名称和地址后添加；图标会自动抓取，抓不到时显示首字母。"), color = c.sub, fontSize = 12.sp, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            QTextField(qsName, { qsName = it }, Modifier.fillMaxWidth(), placeholder = L("网站名称"), singleLine = true)
            Spacer(Modifier.height(8.dp))
            QTextField(qsUrl, { qsUrl = it }, Modifier.fillMaxWidth(), placeholder = "https://example.com", singleLine = true)
        }
    }
    if (bookmarkDialog) {
        val existing = Bookmarks.titleOf(page.url)
        if (existing != null) {
            ListMenu(
                listOf(
                    MenuEntry("edit", L("编辑书签"), {
                        Router.push("bookmarks", mapOf("url" to Uri.encode(page.url).toString(), "title" to Uri.encode(existing).toString()))
                    }),
                    MenuEntry("trash", L("移除书签"), { Bookmarks.remove(page.url) }, danger = true),
                ),
                onDismiss = { bookmarkDialog = false },
                title = existing,
            )
        } else {
            InputDialog(
                title = L("收藏书签"), initial = page.title.ifBlank { page.url }, hint = page.url,
                onConfirm = { title -> Bookmarks.add(page.url, title); bookmarkDialog = false },
                onDismiss = { bookmarkDialog = false },
            )
        }
    }
    if (textSize) {
        com.qingfeng.browser.ui.QDialog(
            onDismiss = { textSize = false },
            title = L("网页文字大小") + " " + (zoom * 100).toInt() + "%",
            buttons = {
                com.qingfeng.browser.ui.QButton(L("恢复默认"), { zoom = 1f; SettingsStore.update { it.copy(textZoom = 100) } })
                com.qingfeng.browser.ui.QButton(L("完成"), { textSize = false }, style = com.qingfeng.browser.ui.BtnStyle.Primary)
            },
        ) {
            QSlider(
                zoom,
                { z -> zoom = z },
                valueRange = 0.5f..3f,
                onValueChangeFinished = { SettingsStore.update { it.copy(textZoom = (zoom * 100).toInt()) } },
            )
            Spacer(Modifier.height(8.dp))
            QText(L("青枫浏览器 网页文字大小预览 1234567890"), fontSize = (15 * zoom).sp)
        }
    }
    if (siteInfo) SiteInfoDialog(tab) { siteInfo = false }
    if (splitChoice) {
        com.qingfeng.browser.ui.QDialog(
            onDismiss = { splitChoice = false },
            title = L("选择分屏方式"),
            buttons = {
                com.qingfeng.browser.ui.QButton(L("取消"), { splitChoice = false }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Outline)
            },
        ) {
            QText(L("两个页面可拖动中间分隔条调整比例，底栏还能切换方向或交换位置。"), color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            com.qingfeng.browser.ui.QButton(L("左右分屏"), {
                splitChoice = false
                BrowserUi.menu.value = false
                Tabs.openSplit(tab, vertical = false)
            }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Primary, icon = "split")
            Spacer(Modifier.height(8.dp))
            com.qingfeng.browser.ui.QButton(L("上下分屏"), {
                splitChoice = false
                BrowserUi.menu.value = false
                Tabs.openSplit(tab, vertical = true)
            }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Outline, icon = "split")
        }
    }
}

private fun saveMhtml(tab: Tab) {
    val page = tab.page
    if ((page.webView == null)) return
    if (page.webView is GeckoWebView) {
        Toasts.show(L("满天星内核暂不支持 MHTML；可改用“导出 PDF”或“离线保存网页”"))
        return
    }
    val dir = File(com.qingfeng.browser.core.Files.tmp(App.ctx), "mhtml").apply { mkdirs() }
    val base = (page.title.ifBlank { page.host() }).replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).ifBlank { "page" }
    val target = File(dir, "$base.mhtml")
    try {
        // saveWebArchive 直接写入给定路径的 .mhtml 文件
        val method = android.webkit.WebView::class.java.getMethod("saveWebArchive", String::class.java)
        method.invoke(page.webView!!, target.absolutePath)
        AppScope.launch(Dispatchers.IO) {
            var waited = 0
            while (!target.exists() && waited < 8000) { Thread.sleep(200); waited += 200 }
            Thread.sleep(400)
            if (target.exists() && target.length() > 0) {
                val id = Downloads.saveLocalFile(target, target.name, "multipart/related")
                val saved = (if (id > 0) Downloads.task(id)?.filePath else null) ?: target.absolutePath
                withContext(Dispatchers.Main) {
                    Toasts.show(if (id > 0) L("已保存为 MHTML 文件") else L("文件已保存，但下载记录写入失败"))
                    if (id > 0) Router.push("preview", mapOf("path" to saved, "name" to target.name, "mime" to "multipart/related"))
                }
            } else {
                withContext(Dispatchers.Main) { Toasts.show(L("保存失败")) }
            }
        }
    } catch (e: Exception) {
        Toasts.show(L("保存失败") + ": " + e.message)
    }
}

private fun exportPdf(tab: Tab) {
    val page = tab.page
    val wv = page.webView
    if (wv == null) {
        Toasts.show(L("当前页面无法导出"))
        return
    }
    val title = page.title.ifBlank { page.host() }.replace(Regex("[\\/:*?\"<>|]"), "_").take(60).ifBlank { "page" }
    if (wv is GeckoWebView) {
        exportGeckoPdf(tab, wv, title)
        return
    }
    Toasts.show(L("正在生成 PDF…"))
    // 直接使用系统 PrintManager 在部分设备上会把宿主 Activity 一起结束；
    // 这里改为把网页内容绘制成本地 PDF，生成后直接进入下载管理，可立即打开。
    AppScope.launch(Dispatchers.IO) {
        val dir = File(com.qingfeng.browser.core.Files.tmp(App.ctx), "pdf").apply { mkdirs() }
        val target = File(dir, "$title-${System.currentTimeMillis()}.pdf")
        // WebView 的 capturePicture 必须在主线程调用；临时切到软件层，避免硬件层导致空白。
        val picture = withContext(Dispatchers.Main) {
            val old = wv.layerType
            try {
                wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                wv.capturePicture()
            } catch (_: Exception) {
                null
            } finally {
                try { wv.setLayerType(old, null) } catch (_: Exception) { }
            }
        }
        if (picture == null || picture.width <= 0 || picture.height <= 0) {
            withContext(Dispatchers.Main) { Toasts.show(L("当前页面暂时无法生成 PDF")) }
            return@launch
        }
        try {
            val pdf = android.graphics.pdf.PdfDocument()
            val pageW = 595
            val pageH = 842
            val margin = 20f
            val usableW = pageW - margin * 2
            val usableH = pageH - margin * 2
            val scale = usableW / picture.width.toFloat()
            val totalH = picture.height * scale
            var top = 0f
            var index = 1
            while (top < totalH && index <= 200) {
                val info = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageW, pageH, index).create()
                val p = pdf.startPage(info)
                val canvas = p.canvas
                canvas.drawColor(android.graphics.Color.WHITE)
                canvas.save()
                canvas.translate(margin, margin - top)
                canvas.scale(scale, scale)
                picture.draw(canvas)
                canvas.restore()
                pdf.finishPage(p)
                top += usableH
                index++
            }
            target.outputStream().use { pdf.writeTo(it) }
            pdf.close()
            withContext(Dispatchers.Main) {
                if (target.length() > 0) {
                    val id = Downloads.saveLocalFile(target, target.name, "application/pdf")
                    val saved = (if (id > 0) Downloads.task(id)?.filePath else null) ?: target.absolutePath
                    Toasts.show(if (id > 0) L("PDF 已保存") else L("PDF 已生成，但下载记录写入失败"))
                    Router.push("preview", mapOf("path" to saved))
                } else {
                    Toasts.show(L("导出 PDF 失败"))
                }
            }
        } catch (e: Exception) {
            target.delete()
            withContext(Dispatchers.Main) { Toasts.show(L("无法导出 PDF") + ": " + (e.message ?: "")) }
        }
    }
}

private fun exportGeckoPdf(tab: Tab, wv: GeckoWebView, title: String) {
    Toasts.show(L("正在生成 PDF…"))
    AppScope.launch(Dispatchers.IO) {
        val dir = File(com.qingfeng.browser.core.Files.tmp(App.ctx), "pdf").apply { mkdirs() }
        val target = File(dir, "$title-${System.currentTimeMillis()}.pdf")
        val generated = suspendCancellableCoroutine<File?> { cont ->
            wv.savePdf(target) { file ->
                if (cont.isActive) cont.resume(file)
            }
        }
        withContext(Dispatchers.Main) {
            if (generated != null && generated.length() > 0) {
                val id = Downloads.saveLocalFile(generated, generated.name, "application/pdf")
                val saved = (if (id > 0) Downloads.task(id)?.filePath else null) ?: generated.absolutePath
                Toasts.show(if (id > 0) L("PDF 已保存") else L("PDF 已生成，但下载记录写入失败"))
                Router.push("preview", mapOf("path" to saved))
            } else {
                Toasts.show(L("当前页面暂时无法生成 PDF"))
            }
        }
    }
}

@Composable
private fun SiteInfoDialog(tab: Tab, onDismiss: () -> Unit) {
    val page = tab.page
    val host = page.host()
    val c = colors()
    val settings by App.settings.collectAsState()
    var permsVersion by remember { mutableStateOf(0L) }
    com.qingfeng.browser.ui.QDialog(onDismiss = onDismiss, title = L("网页信息")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SiteIcon(page.url, 36.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                QText(host, fontSize = 15.sp)
                QText(
                    when (page.security) {
                        Security.HTTPS -> L("HTTPS 加密连接")
                        Security.HTTP -> L("HTTP 不安全连接")
                        Security.INSECURE -> L("证书错误")
                        Security.NONE -> L("本地页面")
                    },
                    fontSize = 12.sp,
                    color = when (page.security) { Security.HTTPS -> c.success; Security.HTTP -> c.warn; Security.INSECURE -> c.danger; else -> c.sub },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        QText(page.url, fontSize = 12.sp, color = c.sub)
        Spacer(Modifier.height(12.dp))
        key(permsVersion) {
            for ((kind, label) in listOf(
                com.qingfeng.browser.features.permissions.SitePermissions.KIND_LOCATION to L("位置信息"),
                com.qingfeng.browser.features.permissions.SitePermissions.KIND_CAMERA to L("摄像头"),
                com.qingfeng.browser.features.permissions.SitePermissions.KIND_MIC to L("麦克风"),
                com.qingfeng.browser.features.permissions.SitePermissions.KIND_NOTIFICATIONS to L("通知"),
            )) {
                val cur = com.qingfeng.browser.features.permissions.SitePermissions.get(host, kind)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    QText(label, Modifier.weight(1f), fontSize = 14.sp)
                    com.qingfeng.browser.ui.Segmented(
                        listOf(L("询问"), L("允许"), L("拒绝")),
                        when (cur) { "allow" -> 1; "deny" -> 2; else -> 0 },
                        { i ->
                            com.qingfeng.browser.features.permissions.SitePermissions.set(host, kind, when (i) { 1 -> "allow"; 2 -> "deny"; else -> "ask" })
                            permsVersion++
                        },
                        Modifier.width(200.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        com.qingfeng.browser.ui.QButton(L("更多网站权限设置"), { onDismiss(); Router.push("site_permissions") }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Outline)
    }
}
