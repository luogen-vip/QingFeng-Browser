package com.qingfeng.browser.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.ProgressLine
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QButton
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
    // 必须读取 collectAsState().value，而不是只调用 collectAsState()。
    // 后者不会把当前标签/标签列表登记为组合依赖，切换标签后界面可能仍停在旧页面，
    // 表现为“反馈提交后回到首页”“查看图片没反应”等。
    val normalTabs by Tabs.normal.collectAsState()
    val incognitoTabs by Tabs.incognito.collectAsState()
    val currentId by Tabs.currentId.collectAsState()
    val routerStack by Router.stack.collectAsState()
    Tabs.fullscreen.collectAsState()
    if (normalTabs.isEmpty() && incognitoTabs.isEmpty()) return
    val tab = Tabs.byId(currentId) ?: return
    val c = colors()
    val addressing by BrowserUi.addressing.collectAsState()
    val overview by BrowserUi.overview.collectAsState()
    val menu by BrowserUi.menu.collectAsState()
    val finding by BrowserUi.finding.collectAsState()
    val hidden by BrowserUi.toolbarHidden.collectAsState()
    val listenActive by Listen.active.collectAsState()
    val listenPanel by Listen.panelVisible.collectAsState()
    val pull by BrowserUi.pullOffset.collectAsState()
    val refreshing by BrowserUi.pullRefreshing.collectAsState()
    val ctx = LocalContext.current
    var findQuery by remember(tab.id) { mutableStateOf("") }

    LaunchedEffect(
        settings.textZoom, settings.javaScript, settings.loadImages, settings.thirdPartyCookies,
        settings.forceZoom, settings.webFont, settings.webDarkMode, settings.telMailLinkify,
        settings.desktopMode, settings.userAgentMode, settings.customUA,
    ) { Tabs.onSettingsChanged() }
    // 前台每 10 分钟静默检查一次更新。仓库刚发布新版本时无需重启 App 也能弹提示。
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(10 * 60_000L)
            if (App.foreground.value) com.qingfeng.browser.features.update.UpdateChecker.autoCheck()
        }
    }
    LaunchedEffect(tab.page.loading, refreshing) {
        if (!tab.page.loading && refreshing) { BrowserUi.pullRefreshing.value = false; BrowserUi.pullContainer?.finishRefresh() }
    }
    // 个别页面/服务器会长时间不回调 onPageFinished，刷新圈不能一直转；最多等 8 秒后强制收起。
    LaunchedEffect(refreshing) {
        if (!refreshing) return@LaunchedEffect
        kotlinx.coroutines.delay(8_000)
        if (BrowserUi.pullRefreshing.value) {
            BrowserUi.pullRefreshing.value = false
            BrowserUi.pullContainer?.finishRefresh()
        }
    }
    DisposableEffect(Unit) {
        onDispose { }
    }

    // 只要有二级页覆盖，返回键就交给 Router/子页面处理。
    // 否则浏览器会把“网页资源页里点视频后”的返回直接当成浏览器后退，甚至回到首页。
    BackHandler(enabled = routerStack.isEmpty()) {
        // 收听播放页只收起，不停止音频；返回键继续按网页历史/首页逻辑处理。
        if (Listen.active.value && Listen.panelVisible.value) { Listen.minimize(); return@BackHandler }
        val fs = Tabs.fullscreen.value
        if (fs != -1) { MainActivityRef.get()?.exitFullscreen(fs); return@BackHandler }
        if (addressing) { BrowserUi.addressing.value = false; return@BackHandler }
        if (overview) { BrowserUi.overview.value = false; return@BackHandler }
        if (menu) { BrowserUi.menu.value = false; return@BackHandler }
        if (finding) { BrowserUi.finding.value = false; Tabs.find(tab, ""); return@BackHandler }
        if (UiEvents.anyOpen()) { UiEvents.dismissAll(); return@BackHandler }
        // 返回键只收起朗读面板，朗读继续；关掉面板后底部会出现常驻朗读条。
        if (tab.readerActive) { tab.readerActive = false; return@BackHandler }
        if (tab.split != null) { Tabs.closeSplit(tab); return@BackHandler }
        if (!tab.showHome && tab.page.webView?.canGoBack() == true) {
            tab.page.webView!!.stopLoading()
            tab.page.webView!!.goBack()
        } else if (!tab.showHome && com.qingfeng.browser.features.rss.RssReturn.consume(tab.id)) {
            // 从 RSS 文章打开网页后，返回先回到订阅列表，不直接掉回浏览器首页。
            // 同时关闭这篇文章标签页：否则回到订阅列表后再按一次返回，底下还是同一篇文章，
            // 会出现“文章页又闪一遍”的重复返回栈。
            tab.page.webView?.stopLoading()
            Tabs.closeTab(tab.id)
            com.qingfeng.browser.core.Router.push("rss")
        } else if (!tab.showHome) {
            // 关闭分屏面板或回到首页
            tab.page.webView?.stopLoading()
            tab.showHome = true
        } else {
            MainActivityRef.get()?.exitBrowser()
        }
    }

    val top = settings.addressBarPosition == "top"
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.bg, c.bg2)))) {
        val handShift = when (settings.oneHandMode) {
            "left" -> Modifier.padding(end = 36.dp)
            "right" -> Modifier.padding(start = 36.dp)
            else -> Modifier
        }
        Column(Modifier.fillMaxSize().then(handShift)) {
            // 地址栏位置在布局层面真正生效：底部模式把工具栏放到网页区域之后。
            if (top) ToolbarSlot(tab, hidden && !tab.showHome && tab.split == null, top = true)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (tab.showHome) {
                    HomePage(tab, onSearch = { BrowserUi.addressInitial.value = ""; BrowserUi.addressing.value = true }, onOpen = { Tabs.load(tab, it) })
                } else {
                    WebArea(tab, settings.pullToRefresh, pull, refreshing)
                    if (tab.page.errorPage != null) ErrorOverlay(tab)
                    if (tab.page.errorPage == null) {
                        SearchSwitchChip(
                            tab,
                            Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 10.dp),
                        )
                        if (!settings.loadImages) {
                            ImageOffBanner(tab, Modifier.align(Alignment.TopStart).padding(top = 12.dp, start = 10.dp))
                        }
                    }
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
        com.qingfeng.browser.festival.FestivalGreetingHost()
        ListenModeOverlay()
        if (tab.readerActive) com.qingfeng.browser.features.reader.ReaderSheet(tab.id) { tab.readerActive = false }
        // 返回键收起收听播放页后，底部保留常驻播放条，点按可重新进入播放页。
        if (listenActive && !listenPanel) {
            ListenMiniBar(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 74.dp, start = 16.dp, end = 16.dp),
            ) { Listen.expand() }
        }
        // 关掉朗读面板后仍有一个常驻小条，随时暂停/继续，不用重新进菜单
        if (!tab.showHome && !tab.readerActive && !listenActive && tab.page.errorPage == null) {
            com.qingfeng.browser.features.reader.ReaderMiniBar(
                tab.id,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 74.dp, start = 16.dp, end = 16.dp),
            ) { tab.readerActive = true }
        }
        UpdatePromptHost()
    }
}

/** 屏幕边缘滑动导航：左边缘向右滑后退，右边缘向左滑前进。 */
@Composable
private fun BoxScope.SwipeNavEdge(tab: Tab, left: Boolean) {
    var dx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) }
    Box(
        Modifier
            .align(if (left) Alignment.CenterStart else Alignment.CenterEnd)
            .fillMaxHeight()
            .width(16.dp)
            .pointerInput(tab.id, left) {
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onHorizontalDrag = { change: PointerInputChange, amount: Float ->
                        dx += amount
                        change.consume()
                    },
                    onDragEnd = {
                        val wv = tab.page.webView ?: return@detectHorizontalDragGestures
                        if (left && dx > 64f && wv.canGoBack()) wv.goBack()
                        else if (!left && dx < -64f && wv.canGoForward()) wv.goForward()
                    },
                )
            },
    )
}

/** 内置错误页覆盖层：不写入 WebView 历史，前进/后退不会被错误页污染。 */
@Composable
private fun ErrorOverlay(tab: Tab) {
    val page = tab.page
    val c = colors()
    val kind = page.errorPage ?: return
    val (title, msg) = when (kind) {
        "offline" -> L("网络未连接") to L("请检查网络连接后重试")
        "timeout" -> L("网页加载超时") to L("服务器响应时间过长，请稍后重试")
        "notfound" -> L("页面不存在") to L("服务器找不到请求的页面")
        "connect" -> L("无法连接服务器") to L("请检查网络或稍后重试")
        "dns" -> L("找不到该网站") to L("请检查网址是否正确")
        "ssl" -> L("您的连接不是私密连接") to L("该网站的证书无效，攻击者可能会尝试窃取您的信息。")
        "malware" -> L("已拦截危险网站") to L("该网址已被识别为钓鱼/恶意网站，为保护您的设备与隐私，已停止访问。")
        "http" -> L("无法打开网页") to L("服务器返回了错误，请稍后重试。")
        else -> L("无法打开网页") to L("网页加载失败，请检查网址或网络后重试。")
    }
    Column(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.bg, c.bg2))).verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(36.dp))
        Box(Modifier.size(72.dp).clip(CircleShape).background(if (kind == "malware") c.chip else c.card), contentAlignment = Alignment.Center) {
            Icon(if (kind == "ssl") "warning" else if (kind == "malware") "shield" else "warning", tint = c.danger, size = 34.dp)
        }
        Spacer(Modifier.height(16.dp))
        QText(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, align = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        QText(msg, color = c.sub, fontSize = 14.sp, align = androidx.compose.ui.text.style.TextAlign.Center)
        if (page.failedUrl.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            QText(page.failedUrl, color = c.sub, fontSize = 11.sp, maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
        }
        Spacer(Modifier.height(22.dp))
        if (page.errorLoading) {
            Loading(size = 22.dp)
            Spacer(Modifier.height(10.dp))
        }
        QButton(
            if (page.errorLoading) L("正在重新加载…") else L("重新加载"),
            { Tabs.retry(page) },
            Modifier.fillMaxWidth(),
            style = BtnStyle.Primary,
            icon = if (page.errorLoading) null else "refresh",
            enabled = !page.errorLoading,
        )
        Spacer(Modifier.height(10.dp))
        if (kind == "ssl" || kind == "malware") {
            QButton(
                if (kind == "malware") L("仍要继续访问（风险自负）") else L("仍要继续访问（不安全）"),
                { Tabs.pendingProceed.remove(page.proceedKey())?.invoke() ?: Tabs.retry(page) },
                Modifier.fillMaxWidth(), style = BtnStyle.Danger,
            )
            Spacer(Modifier.height(10.dp))
        }
        if (page.canBack) {
            QButton(L("返回上一页"), {
                page.errorPage = null
                page.webView?.stopLoading()
                page.webView?.goBack()
            }, Modifier.fillMaxWidth(), style = BtnStyle.Outline, icon = "back")
            Spacer(Modifier.height(10.dp))
        }
        QButton(L("返回首页"), {
            page.errorPage = null
            page.errorLoading = false
            tab.showHome = true
        }, Modifier.fillMaxWidth(), style = BtnStyle.Outline, icon = "home")
        Spacer(Modifier.height(24.dp))
    }
}

/** 省流量模式误开时给出显眼恢复入口；否则用户会以为网页图片全部坏了。 */
@Composable
private fun ImageOffBanner(tab: Tab, modifier: Modifier = Modifier) {
    val c = colors()
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .border(1.dp, c.stroke, RoundedCornerShape(16.dp))
            .tap {
                SettingsStore.update { it.copy(loadImages = true) }
                Tabs.onSettingsChanged()
                tab.page.webView?.reload()
                com.qingfeng.browser.core.Toasts.show(L("已恢复加载图片"))
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon("image", tint = c.primary, size = 14.dp)
        QText(L("图片加载已关闭 · 点此恢复"), color = c.text, fontSize = 11.sp, modifier = Modifier.padding(start = 5.dp))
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
    val normalTabs by Tabs.normal.collectAsState()
    val incognitoTabs by Tabs.incognito.collectAsState()
    val incognitoMode by Tabs.incognitoMode.collectAsState()
    val tabCount = if (incognitoMode) incognitoTabs.size else normalTabs.size
    val c = colors()
    val page = tab.page
    val fav by Bookmarks.changed.collectAsState()
    val bookmarked = remember(page.url, fav) { page.url.isNotBlank() && com.qingfeng.browser.features.bookmarks.Bookmarks.isBookmarked(page.url) }
    val adBlockOn = settings.blockAds
    val capsule = RoundedCornerShape(26.dp)
    val shell = if (top) {
        modifier.fillMaxWidth().background(c.bar).border(0.6.dp, c.divider.copy(alpha = 0.55f))
    } else {
        modifier
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .fillMaxWidth()
            .shadow(
                if (c.isDark) 14.dp else 22.dp,
                capsule,
                ambientColor = c.primary.copy(alpha = if (c.isDark) 0.30f else 0.20f),
                spotColor = c.primary.copy(alpha = 0.16f),
            )
            .clip(capsule)
            .background(
                Brush.verticalGradient(
                    listOf(c.bar.copy(alpha = if (c.isDark) 0.97f else 0.98f), c.bar.copy(alpha = 0.91f)),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = if (c.isDark) 0.13f else 0.85f), capsule)
            .border(1.dp, c.stroke.copy(alpha = 0.48f), capsule)
    }
    Row(
        shell.padding(horizontal = if (top) 0.dp else 2.dp, vertical = if (top) 0.dp else 3.dp),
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
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .shadow(4.dp, RoundedCornerShape(20.dp), ambientColor = c.primary.copy(alpha = 0.12f))
                .background(
                    Brush.verticalGradient(
                        listOf(c.field.copy(alpha = 0.98f), c.field.copy(alpha = 0.82f)),
                    ),
                )
                .border(1.dp, Color.White.copy(alpha = if (c.isDark) 0.10f else 0.75f), RoundedCornerShape(20.dp))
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
                modeLabel, fontSize = 10.sp, color = if (desktop) c.primary else c.sub,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (desktop) c.primary.copy(alpha = 0.12f) else c.chip)
                    .border(0.7.dp, if (desktop) c.primary.copy(alpha = 0.35f) else c.stroke.copy(alpha = 0.4f), RoundedCornerShape(50))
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
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                // 点一下仍然进标签总览；长按直接在当前页面上弹出标签总览，
                // 松开前就能看到卡片并直接切换，不用先“进入标签页”再点一次。
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { BrowserUi.overview.value = true },
                        onLongPress = { BrowserUi.overview.value = true },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon("tabs", tint = c.icon, size = 22.dp)
            QText(
                tabCount.toString(), fontSize = 9.sp, color = c.onPrimary, fontWeight = FontWeight.Bold,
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
        // 不能把 split 是否打开放进 key：关闭分屏会让整个 AndroidView 容器被销毁重建，
        // 主 WebView 在迁移过程中容易挂到已销毁的旧容器，表现为关分屏后整页白。
        // 只按标签 id / 首页状态重建，分屏结构变化交给 Tabs.attachCurrent 在原容器里重排。
        androidx.compose.runtime.key(tab.id, tab.showHome) {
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
        if (App.settings.value.swipeNav && !tab.showHome) {
            SwipeNavEdge(tab, true)
            SwipeNavEdge(tab, false)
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
        QText(if (tab.splitVertical) L("上下分屏") else L("左右分屏"), fontSize = 13.sp, color = c.sub)
        Spacer(Modifier.weight(1f))
        QIconButton("split", { tab.splitVertical = !tab.splitVertical; tab.splitRatio = 0.5f }, size = 36.dp, iconSize = 18.dp)
        QIconButton("swap", { Tabs.swapSplit(tab) }, size = 36.dp, iconSize = 18.dp)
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
