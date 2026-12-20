package com.qingfeng.browser.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import com.qingfeng.browser.features.bookmarks.Bookmarks
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import com.qingfeng.browser.MainActivity
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.ProgressLine
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap
import kotlinx.coroutines.flow.MutableStateFlow

/** 浏览主界面的临时界面状态 */
object BrowserUi {
    val addressing = MutableStateFlow(false)
    val addressInitial = MutableStateFlow("")
    val overview = MutableStateFlow(false)
    val menu = MutableStateFlow(false)
    val finding = MutableStateFlow(false)
    val toolbarHidden = MutableStateFlow(false)
    val pullOffset = MutableStateFlow(0f)
    val pullRefreshing = MutableStateFlow(false)
    var pullContainer: PullFrameLayout? = null
}

@Composable
fun BrowserScreen() {
    val settings by App.settings.collectAsState()
    Tabs.normal.collectAsState(); Tabs.incognito.collectAsState(); Tabs.currentId.collectAsState(); Tabs.incognitoMode.collectAsState()
    Tabs.fullscreen.collectAsState()
    val tab = Tabs.current ?: return
    val c = colors()
    val addressing by BrowserUi.addressing.collectAsState()
    val overview by BrowserUi.overview.collectAsState()
    val menu by BrowserUi.menu.collectAsState()
    val finding by BrowserUi.finding.collectAsState()
    val hidden by BrowserUi.toolbarHidden.collectAsState()
    val pull by BrowserUi.pullOffset.collectAsState()
    val refreshing by BrowserUi.pullRefreshing.collectAsState()
    val ctx = LocalContext.current
    var findQuery by remember(tab.id) { mutableStateOf("") }

    LaunchedEffect(
        settings.textZoom, settings.javaScript, settings.loadImages, settings.thirdPartyCookies,
        settings.forceZoom, settings.webFont, settings.webDarkMode, settings.telMailLinkify,
        settings.desktopMode, settings.userAgentMode, settings.customUA,
    ) { Tabs.onSettingsChanged() }
    LaunchedEffect(tab.page.loading, refreshing) {
        if (!tab.page.loading && refreshing) { BrowserUi.pullRefreshing.value = false; BrowserUi.pullContainer?.finishRefresh() }
    }
    DisposableEffect(Unit) {
        onDispose { }
    }

    BackHandler {
        val fs = Tabs.fullscreen.value
        if (fs != -1) { MainActivityRef.get()?.exitFullscreen(fs); return@BackHandler }
        if (addressing) { BrowserUi.addressing.value = false; return@BackHandler }
        if (overview) { BrowserUi.overview.value = false; return@BackHandler }
        if (menu) { BrowserUi.menu.value = false; return@BackHandler }
        if (finding) { BrowserUi.finding.value = false; Tabs.find(tab, ""); return@BackHandler }
        if (UiEvents.anyOpen()) { UiEvents.dismissAll(); return@BackHandler }
        if (tab.readerActive) { tab.readerActive = false; com.qingfeng.browser.features.reader.Reader.stop(); return@BackHandler }
        if (!tab.showHome && tab.page.canBack && (tab.page.webView != null)) {
            tab.page.webView!!.stopLoading()
            tab.page.webView!!.goBack()
        } else if (!tab.showHome) {
            // 关闭分屏面板或回到首页
            tab.page.webView?.stopLoading()
            if (tab.splitActive) { tab.splitActive = false } else if (tab.split != null) { Tabs.closeSplit(tab) } else tab.showHome = true
        } else {
            MainActivityRef.get()?.exitBrowser()
        }
    }

    val top = settings.addressBarPosition == "top"
    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize()) {
            // 地址栏位置在布局层面真正生效：底部模式把工具栏放到网页区域之后。
            if (top) ToolbarSlot(tab, hidden && !tab.showHome && tab.split == null, top = true)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (tab.showHome) {
                    HomePage(tab, onSearch = { BrowserUi.addressInitial.value = ""; BrowserUi.addressing.value = true }, onOpen = { Tabs.load(tab, it) })
                } else {
                    WebArea(tab, settings.pullToRefresh, pull, refreshing)
                }
                // 加载进度
                if (tab.page.loading) {
                    ProgressLine(tab.page.progress.takeIf { it > 0.02f } ?: 0.03f, Modifier.align(Alignment.TopCenter).height(2.5.dp))
                }
                // 分屏面板切换条
                if (tab.split != null) SplitBar(tab, Modifier.align(Alignment.BottomCenter))
                // 页内查找
                if (finding) FindBar(tab, findQuery, { findQuery = it }, Modifier.align(Alignment.TopCenter))
                com.qingfeng.browser.features.passwords.AutoFillHost()
                com.qingfeng.browser.features.passwords.SavePasswordHost()
            }
            // 底部模式下不自动隐藏，否则滚动时搜索框忽隐忽现反而更难用。
            if (!top) ToolbarSlot(tab, false, top = false)
        }
        if (addressing) AddressInput(tab, BrowserUi.addressInitial.value) { BrowserUi.addressing.value = false }
        if (overview) TabOverview { BrowserUi.overview.value = false }
        if (menu) BrowserMenuSheet(tab)
        EventHosts(tab)
        if (tab.readerActive) com.qingfeng.browser.features.reader.ReaderSheet(tab.id) { tab.readerActive = false }
        UpdatePromptHost()
    }
}

@Composable
private fun ToolbarSlot(tab: Tab, hidden: Boolean, top: Boolean) {
    val pad = if (top) Modifier.statusBarsPadding() else Modifier.imePadding().navigationBarsPadding()
    AnimatedVisibility(visible = !hidden, enter = expandVertically(), exit = shrinkVertically()) {
        BrowserToolbar(tab, top = top, modifier = pad)
    }
}

@Composable
fun BrowserToolbar(tab: Tab, top: Boolean, modifier: Modifier = Modifier) {
    val settings by App.settings.collectAsState()
    val c = colors()
    val page = tab.page
    val fav by Bookmarks.changed.collectAsState()
    val bookmarked = remember(page.url, fav) { page.url.isNotBlank() && com.qingfeng.browser.features.bookmarks.Bookmarks.isBookmarked(page.url) }
    val adBlockOn = settings.blockAds
    Row(
        modifier.fillMaxWidth().background(c.bar),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(2.dp))
        if (settings.toolbarEnabled("back")) QIconButton("back", enabled = page.canBack && !tab.showHome) { Tabs.nav(tab, "back") }
        if (settings.toolbarEnabled("forward")) QIconButton("forward", enabled = page.canForward && !tab.showHome) { Tabs.nav(tab, "forward") }
        if (settings.toolbarEnabled("home")) QIconButton("home") {
            tab.page.webView?.stopLoading()
            tab.showHome = true
        }
        // 地址栏
        Row(
            Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.field)
                .tap { BrowserUi.addressInitial.value = if (tab.showHome) "" else page.url; BrowserUi.addressing.value = true }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!tab.showHome) {
                val (ic, t) = when (page.security) {
                    Security.HTTPS -> "lock" to c.success
                    Security.HTTP -> "unlock" to c.warn
                    Security.INSECURE -> "warning" to c.danger
                    Security.NONE -> "globe" to c.sub
                }
                Icon(ic, tint = t, size = 15.dp)
                Spacer(Modifier.width(6.dp))
            }
            QText(
                if (tab.showHome) L("搜索或输入网址") else page.title.ifBlank { page.url },
                fontSize = 14.sp, color = if (tab.showHome) c.sub else c.text, maxLines = 1, modifier = Modifier.weight(1f),
            )
            if (!tab.showHome && adBlockOn && tab.adCount > 0) {
                Spacer(Modifier.width(4.dp))
                QText("${tab.adCount}", fontSize = 10.sp, color = c.primary, modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(c.chip).padding(horizontal = 4.dp))
            }
            if (!tab.showHome && bookmarked) Icon("star_filled", tint = c.warn, size = 15.dp)
            if (tab.split != null) Icon("split", tint = c.sub, size = 15.dp)
            // 明确显示当前网页模式，点击可直接切换。
            val desktop = settings.desktopMode || settings.userAgentMode == "desktop"
            val modeLabel = if (settings.userAgentMode == "custom") L("自定义") else if (desktop) L("电脑") else L("手机")
            QText(
                modeLabel, fontSize = 10.sp, color = c.sub,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(c.chip)
                    .tap {
                        val next = !desktop
                        SettingsStore.update { it.copy(desktopMode = next, userAgentMode = if (next) "desktop" else "mobile") }
                        Tabs.onSettingsChanged()
                        com.qingfeng.browser.core.Toasts.show(if (next) L("已切换为电脑模式") else L("已切换为手机模式"))
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        if (settings.toolbarEnabled("refresh")) QIconButton(if (page.loading) "close" else "refresh", enabled = !tab.showHome) {
            if (page.loading) Tabs.nav(tab, "stop") else Tabs.nav(tab, "reload")
        }
        Box {
            QIconButton("tabs") { BrowserUi.overview.value = true }
            QText(
                Tabs.currentList().size.toString(), fontSize = 9.sp, color = c.onPrimary, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp).clip(CircleShape).background(c.primary).padding(horizontal = 4.dp, vertical = 0.5.dp),
            )
        }
        QIconButton("more") { BrowserUi.menu.value = true }
        Spacer(Modifier.width(2.dp))
    }
}

@Composable
private fun WebArea(tab: Tab, pullEnabled: Boolean, pull: Float, refreshing: Boolean) {
    val c = colors()
    Box(Modifier.fillMaxSize()) {
        androidx.compose.runtime.key(tab.id, tab.split != null, tab.showHome) {
            AndroidView(
                modifier = Modifier.fillMaxSize().offset { IntOffset(0, pull.toInt()) },
                factory = { ctx ->
                    PullFrameLayout(ctx).also { layout ->
                        layout.pullEnabled = pullEnabled
                        layout.onPull = { BrowserUi.pullOffset.value = it }
                        layout.onRefresh = {
                            BrowserUi.pullRefreshing.value = true
                            for (p in tab.allPages()) if ((p.webView != null)) p.webView!!.reload()
                        }
                        BrowserUi.pullContainer = layout
                    }
                },
                update = { layout -> layout.pullEnabled = pullEnabled; Tabs.attachCurrent(layout) },
            )
        }
        if (pull > 2f || refreshing) {
            Box(Modifier.padding(top = 12.dp).align(Alignment.TopCenter)) {
                if (refreshing) Loading(size = 24.dp)
                else Icon("arrow_down", tint = c.sub, size = 22.dp)
            }
        }
        // 分屏右侧为空时，在右半区给出可点击的输入提示（不影响左半区操作）
        if (tab.split != null && tab.split!!.url.isBlank()) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxSize())
                Box(
                    Modifier.weight(1f).fillMaxSize()
                        .background(c.bg.copy(alpha = 0.86f))
                        .tap {
                            tab.splitActive = true
                            BrowserUi.addressInitial.value = ""
                            BrowserUi.addressing.value = true
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon("split", tint = c.primary, size = 30.dp)
                        Spacer(Modifier.height(8.dp))
                        QText(L("右侧分屏"), color = c.text, fontSize = 14.sp)
                        Spacer(Modifier.height(4.dp))
                        QText(L("点击输入网址"), color = c.sub, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitBar(tab: Tab, modifier: Modifier) {
    val c = colors()
    Row(
        modifier.fillMaxWidth().background(c.bar).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QText(L("分屏"), fontSize = 13.sp, color = c.sub)
        Spacer(Modifier.weight(1f))
        QIconButton("swap", { tab.splitActive = !tab.splitActive }, size = 36.dp, iconSize = 18.dp)
        QIconButton("close", { Tabs.closeSplit(tab) }, size = 36.dp, iconSize = 18.dp)
    }
}

@Composable
private fun FindBar(tab: Tab, query: String, onQuery: (String) -> Unit, modifier: Modifier) {
    val c = colors()
    LaunchedEffect(query) { delay50 { Tabs.find(tab, query) } }
    Row(modifier.fillMaxWidth().background(c.bar).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        QTextField(
            query, onQuery, Modifier.weight(1f), placeholder = L("页内查找"), singleLine = true, imeAction = ImeAction.Search,
            onDone = { Tabs.findNext(tab, true) },
        )
        QText(if (tab.page.findCount > 0) "${tab.page.findIndex + 1}/${tab.page.findCount}" else (if (query.isEmpty()) "" else "0/0"), fontSize = 13.sp, color = c.sub, modifier = Modifier.padding(horizontal = 8.dp))
        QIconButton("chevron_up", { Tabs.findNext(tab, false) }, enabled = query.isNotEmpty())
        QIconButton("chevron_down", { Tabs.findNext(tab, true) }, enabled = query.isNotEmpty())
        QIconButton("close", { BrowserUi.finding.value = false; Tabs.find(tab, "") })
    }
}

private fun delay50(block: () -> Unit) {
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(block, 120)
}

/** Activity 弱引用 */
object MainActivityRef {
    var ref: java.lang.ref.WeakReference<MainActivity>? = null
    fun get(): MainActivity? = ref?.get()
}
