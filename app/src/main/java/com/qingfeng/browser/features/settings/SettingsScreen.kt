package com.qingfeng.browser.features.settings

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.DeviceRegion
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.LanguageSwitch
import com.qingfeng.browser.core.RegionPresets
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Settings
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.Strings
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.features.ads.AdBlocker
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.ChoiceDialog
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.festival.FestivalState
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.theme.colors
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.roundToInt
import java.io.File

private fun upd(block: (Settings) -> Settings) = SettingsStore.update(block)

/** 设置首页（route "settings"） */
@Composable
fun SettingsScreen() {
    val s by SettingsStore.settings.collectAsState()
    val c = colors()
    val ctx = LocalContext.current
    val debuggable = (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    BackHandler { Router.pop() }
    var repoEdit by remember { mutableStateOf(false) }
    var resetAsk by remember { mutableStateOf(false) }
    var uaCustom by remember(s.customUA) { mutableStateOf(s.customUA) }
    var downloaderPicker by remember { mutableStateOf(false) }
    var countryPicker by remember { mutableStateOf(false) }
    var regionPicker by remember { mutableStateOf(false) }
    var oneHandDialog by remember { mutableStateOf(false) }
    var dialogStyleDialog by remember { mutableStateOf(false) }

    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val dest = File(ctx.filesDir, "home_background.img")
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                }
                upd { it.copy(homeBackground = dest.absolutePath) }
                FestivalState.refresh(false)
                Toasts.show(L("已设置首页背景"))
            } catch (_: Exception) {
                Toasts.show(L("背景图片读取失败"))
            }
        }
    }

    val dirPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                com.qingfeng.browser.core.App.ctx.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) { }
            upd { it.copy(downloadDir = uri.toString()) }
            Toasts.show(L("已设置下载目录"))
        }
    }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("设置"), { Router.pop() }) {
            QIconButton("search", { Router.push("settings_search") })
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // ---- 帐号与个人 ----
            SettingGroup(title = L("帐号与个人")) {
                SettingRow(
                    title = s.profileName.ifBlank { L("未登录 / 未设置昵称") },
                    summary = if (s.profileName.isBlank()) L("点击设置头像与昵称") else L("个人资料"),
                    onClick = { Router.push("profile") },
                    leading = {
                        if (s.profileAvatar.isNotBlank() && File(s.profileAvatar).exists()) {
                            val bmp = remember(s.profileAvatar) { android.graphics.BitmapFactory.decodeFile(s.profileAvatar) }
                            Box(Modifier.size(40.dp).clip(CircleShape).background(c.chip)) {
                                if (bmp != null) androidx.compose.foundation.Image(
                                    bmp.asImageBitmap(),
                                    contentDescription = null, modifier = Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                )
                            }
                        } else {
                            Box(Modifier.size(40.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                                Icon("user", tint = c.onPrimary, size = 20.dp)
                            }
                        }
                    },
                    trailing = { Icon("chevron_right", tint = c.sub, size = 18.dp) },
                )
                Divider()
                SettingRow(L("意见反馈"), onClick = { Router.pushUnderSettings("feedback") }, leading = { Icon("feedback", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("关于青枫浏览器"), onClick = { Router.pushUnderSettings("about") }, leading = { Icon("info", tint = c.primary, size = 22.dp) })
            }

            // ---- 搜索与浏览 ----
            SettingGroup(title = L("搜索与浏览")) {
                SettingRow(
                    L("搜索引擎"), summary = String.format(L("当前：%s"), s.engine().displayName()), onClick = { Router.push("search_engines") },
                    leading = { Icon("search", tint = c.primary, size = 22.dp) },
                )
                Divider()
                SettingRow(
                    L("所在地区"),
                    summary = if (s.regionCode == "auto") L("自动识别") + " · " + RegionPresets.regionName(DeviceRegion.country())
                        else RegionPresets.regionName(s.regionCode),
                    onClick = { regionPicker = true },
                    leading = { Icon("globe", tint = c.primary, size = 22.dp) },
                )
                Divider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    var zoomSlider by remember { mutableFloatStateOf(s.textZoom.toFloat()) }
                    LaunchedEffect(s.textZoom) { zoomSlider = s.textZoom.toFloat() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QText(L("网页文字大小"), fontSize = 15.sp, modifier = Modifier.weight(1f))
                        QText("${zoomSlider.roundToInt()}%", color = c.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    QSlider(
                        value = zoomSlider,
                        onValueChange = { v -> zoomSlider = ((v / 5f).roundToInt() * 5).coerceIn(50, 300).toFloat() },
                        valueRange = 50f..300f,
                        onValueChangeFinished = { upd { it.copy(textZoom = zoomSlider.roundToInt()) } },
                    )
                    Box(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(c.field).padding(14.dp)) {
                        QText(L("青枫浏览器，轻快上网"), fontSize = (15 * zoomSlider / 100f).sp, color = c.text, maxLines = 2)
                    }
                }
                Divider()
                SwitchRow(L("允许网页缩放"), s.forceZoom, { v -> upd { it.copy(forceZoom = v) } }, summary = L("双指缩放网页内容"))
                Divider()
                SwitchRow(L("启用 JavaScript"), s.javaScript, { v -> upd { it.copy(javaScript = v) } })
                Divider()
                SegRow(
                    L("浏览器内核"), listOf(L("系统 WebView"), L("满天星（实验）")),
                    if (s.browserEngine == "gecko") 1 else 0,
                    { i ->
                        val target = if (i == 1) "gecko" else "webview"
                        if (s.browserEngine != target) {
                            upd { it.copy(browserEngine = target) }
                            Toasts.show(if (target == "gecko") L("已切换到满天星内测内核，关闭旧标签后新开标签生效") else L("已切回系统 WebView，关闭旧标签后新开标签生效"))
                        }
                    },
                )
                Divider()
                SwitchRow(L("加载图片（省流量模式关闭时加载）"), s.loadImages, { v -> upd { it.copy(loadImages = v) } }, summary = L("关闭后不加载图片以节省流量"))
                Divider()
                SwitchRow(L("下拉刷新"), s.pullToRefresh, { v -> upd { it.copy(pullToRefresh = v) } })
                Divider()
                SegRow(
                    L("网页模式"), listOf(L("手机模式"), L("电脑模式")), if (s.desktopMode) 1 else 0,
                    { i -> upd { it.copy(desktopMode = i == 1) } },
                )
                Divider()
                SegRow(
                    L("浏览器标识"), listOf(L("手机"), L("电脑"), L("自定义")),
                    listOf("mobile", "desktop", "custom").indexOf(s.userAgentMode).coerceAtLeast(0),
                    { i -> upd { it.copy(userAgentMode = listOf("mobile", "desktop", "custom")[i]) } },
                )
                Divider()
                SettingRow(
                    L("高级 UA 预设"),
                    summary = L("iPhone / Android / Windows / macOS 多套浏览器标识"),
                    onClick = { Router.push("ua_presets") },
                    leading = { Icon("mobile", tint = c.primary, size = 22.dp) },
                )
                if (s.userAgentMode == "custom") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        com.qingfeng.browser.ui.QTextField(
                            uaCustom, { uaCustom = it }, placeholder = L("自定义 User-Agent"),
                            onDone = { upd { it.copy(customUA = uaCustom.trim()) } },
                        )
                        Spacer(Modifier.height(8.dp))
                        Row {
                            QButton(L("保存"), { upd { it.copy(customUA = uaCustom.trim()) }; Toasts.show(L("已保存")) }, height = 34.dp, style = com.qingfeng.browser.ui.BtnStyle.Primary)
                            Spacer(Modifier.width(10.dp))
                            QButton(L("恢复默认"), {
                                uaCustom = ""; upd { it.copy(userAgentMode = "mobile", customUA = "") }
                            }, height = 34.dp)
                        }
                        Spacer(Modifier.height(8.dp))
                        QText(String.format(L("当前生效：%s"), Http.ua()), color = c.sub, fontSize = 12.sp)
                    }
                }
                Divider()
                SwitchRow(L("网页深色模式"), s.webDarkMode, { v -> upd { it.copy(webDarkMode = v) } }, summary = L("强制网页使用深色背景显示"))
                Divider()
                SwitchRow(
                    L("屏幕常亮"), s.keepScreenOn,
                    { v -> upd { it.copy(keepScreenOn = v) }; com.qingfeng.browser.browser.MainActivityRef.get()?.syncKeepScreenOn() },
                    summary = L("浏览网页时不自动熄屏，视频播放结束后仍保持亮屏"),
                )
                Divider()
                SettingRow(
                    L("HTTP 代理"),
                    summary = if (s.proxyEnabled && s.proxyHost.isNotBlank()) "%s:%d".format(s.proxyHost, s.proxyPort) else L("未启用（仅浏览器 HTTP 代理）"),
                    onClick = { Router.push("proxy_settings") },
                    leading = { Icon("globe", tint = c.primary, size = 22.dp) },
                )
            }

            // ---- 通用 ----
            SettingGroup(title = L("通用")) {
                SegRow(
                    L("语言"), listOf(L("跟随系统"), L("简体中文"), L("English")), listOf("system", "zh", "en").indexOf(s.language).coerceAtLeast(0),
                    { i -> LanguageSwitch.apply(listOf("system", "zh", "en")[i]) },
                    summary = if (Strings.usingPack()) String.format(L("正在使用：%s"), Strings.activePackName().orEmpty()) else null,
                )
                Divider()
                SettingRow(
                    L("自定义语言包"),
                    summary = Strings.activePackName() ?: L("导入语言包，任意语言都能覆盖界面文字"),
                    onClick = { Router.push("language_packs") },
                    leading = { Icon("language", tint = c.primary, size = 22.dp) },
                )
                Divider()
                SegRow(L("外观"), listOf(L("浅色"), L("深色"), L("跟随系统")), listOf("light", "dark", "system").indexOf(s.themeMode).coerceAtLeast(0),
                    { i -> upd { it.copy(themeMode = listOf("light", "dark", "system")[i]) } })
                Divider()
                SettingRow(
                    L("弹窗样式"),
                    summary = when (s.dialogStyle) {
                        "native_sharp" -> L("系统直角：接近系统原生弹窗，直角、实色背景")
                        "native_round" -> L("系统圆角：实色背景、适中圆角")
                        "compact" -> L("紧凑卡片：小圆角、轻阴影")
                        else -> L("玻璃卡片：当前默认的悬浮圆角样式")
                    },
                    onClick = { dialogStyleDialog = true },
                    leading = { Icon("layers", tint = c.primary, size = 22.dp) },
                )
                Divider()
                SegRow(L("地址栏位置"), listOf(L("顶部"), L("底部")), if (s.addressBarPosition == "bottom") 1 else 0,
                    { i -> upd { it.copy(addressBarPosition = if (i == 1) "bottom" else "top") } })
                SettingRow(
                    L("单手模式"),
                    summary = when (s.oneHandMode) { "left" -> L("左手：界面靠左"); "right" -> L("右手：界面靠右"); else -> L("关闭") },
                    onClick = { oneHandDialog = true },
                    leading = { Icon("chevron_left", tint = c.primary, size = 22.dp) },
                )
                Divider()
                SegRow(L("首页模式"), listOf(L("空白页"), L("快捷网站")), if (s.homepageMode == "blank") 0 else 1,
                    { i -> upd { it.copy(homepageMode = if (i == 0) "blank" else "grid") } })
                Divider()
                SegRow(L("首页搜索框位置"), listOf(L("靠上"), L("居中"), L("靠下")), listOf("top", "center", "bottom").indexOf(s.homeSearchBoxPosition).coerceAtLeast(0),
                    { i -> upd { it.copy(homeSearchBoxPosition = listOf("top", "center", "bottom")[i]) } })
                Divider()
                SwitchRow(L("滚动时自动隐藏工具栏"), s.autoHideToolbar, { v -> upd { it.copy(autoHideToolbar = v) } })
                Divider()
                SettingRow(L("工具栏自定义"), summary = L("选择显示在工具栏上的按钮"), onClick = { Router.push("toolbar_edit") })
                Divider()
                SegRow(L("退出应用时"), listOf(L("保留全部标签"), L("关闭所有标签")), if (s.exitPolicy == "close") 1 else 0,
                    { i -> upd { it.copy(exitPolicy = if (i == 1) "close" else "keep") } })
                Divider()
                SegRow(L("启动时"), listOf(L("恢复上次页面"), L("打开新标签页")), if (s.startupPolicy == "home") 1 else 0,
                    { i -> upd { it.copy(startupPolicy = if (i == 1) "home" else "restore") } })
                Divider()
                SegRow(L("新链接打开方式"), listOf(L("当前标签"), L("新前台标签"), L("后台新标签")), listOf("current", "foreground", "background").indexOf(s.newLinkBehavior).coerceAtLeast(0),
                    { i -> upd { it.copy(newLinkBehavior = listOf("current", "foreground", "background")[i]) } })
                Divider()
                SwitchRow(L("显示天气"), s.showWeather, { v -> upd { it.copy(showWeather = v) } })
                Divider()
                SettingRow(L("天气设置"), onClick = { Router.push("weather") })
            }

            // ---- 首页背景与节日 ----
            SettingGroup(title = L("首页背景与节日")) {
                SettingRow(
                    L("首页背景"),
                    summary = if (s.homeBackground.isNotBlank() && File(s.homeBackground).exists()) L("自定义图片（自动裁剪适配屏幕）") else L("跟随节日自动更换；也可以上传自己的图片"),
                    onClick = { bgPicker.launch(arrayOf("image/*")) },
                    leading = { Icon("image", tint = c.primary, size = 22.dp) },
                )
                if (s.homeBackground.isNotBlank()) {
                    Divider()
                    SettingRow(L("恢复默认背景"), summary = L("删除已上传的背景图"), onClick = {
                        try { File(s.homeBackground).delete() } catch (_: Exception) { }
                        upd { it.copy(homeBackground = "") }
                    }, leading = { Icon("trash", tint = c.danger, size = 22.dp) })
                }
                Divider()
                SwitchRow(L("节日祝福与节日皮肤"), s.festivalEnabled, { v ->
                    upd { it.copy(festivalEnabled = v) }
                    FestivalState.refresh(v)
                }, summary = L("节日当天自动更换背景、配色、图标并显示祝福"))
                Divider()
                if (debuggable) {
                    Divider()
                    SettingRow(
                        L("节日效果测试（仅测试版）"),
                        summary = L("强制预览任意节日的背景、皮肤、图标和祝福"),
                        onClick = {
                            try {
                                ctx.startActivity(Intent().setClassName(ctx.packageName, "com.qingfeng.browser.debug.HolidayTestActivity"))
                            } catch (_: Exception) {
                                Toasts.show(L("测试页只随私有测试版提供"))
                            }
                        },
                        leading = { Icon("star", tint = c.primary, size = 22.dp) },
                    )
                }
                SettingRow(
                    L("节日地区"),
                    summary = if (s.festivalCountry == "auto") L("自动识别") + " · " + FestivalState.countryName(FestivalState.country()) else FestivalState.countryName(s.festivalCountry),
                    onClick = { countryPicker = true },
                    leading = { Icon("globe", tint = c.primary, size = 22.dp) },
                )
            }

            // ---- 隐私与安全 ----
            SettingGroup(title = L("隐私与安全")) {
                SwitchRow(L("允许第三方 Cookie"), s.thirdPartyCookies, { v -> upd { it.copy(thirdPartyCookies = v) } }, summary = L("关闭后部分网站的登录状态可能无法保持"))
                Divider()
                SwitchRow(
                    L("退出无痕时删除无痕下载"),
                    s.incognitoDownloadAutoDelete,
                    { v -> upd { it.copy(incognitoDownloadAutoDelete = v) } },
                    summary = L("关闭后，无痕里下载的文件会保留在普通下载列表"),
                )
                Divider()
                SwitchRow(
                    L("表单草稿"), s.formDraft,
                    { v -> upd { it.copy(formDraft = v) } },
                    summary = L("网页表单输入自动保存，刷新后恢复；密码框永不保存"),
                )
                Divider()
                SwitchRow(
                    L("剪贴板读取确认"), s.clipboardPrompt,
                    { v -> upd { it.copy(clipboardPrompt = v) } },
                    summary = L("网页读取剪贴板时先弹出确认，不静默放行"),
                )
                Divider()
                SwitchRow(
                    L("网页摄像头/麦克风"), s.webrtcEnabled,
                    { v -> upd { it.copy(webrtcEnabled = v) } },
                    summary = L("关闭后网页无法请求摄像头或麦克风"),
                )
                Divider()
                SwitchRow(
                    L("网页 WebSocket"), !s.blockWebSocket,
                    { v -> upd { it.copy(blockWebSocket = !v) } },
                    summary = L("关闭后网页无法建立 WebSocket 连接"),
                )
                Divider()
                SettingRow(
                    L("离线缓存列表"), summary = L("查看已保存的离线正文"),
                    onClick = { Router.push("offline_pages") },
                    leading = { Icon("storage", tint = c.primary, size = 22.dp) },
                )
                Divider()
                SettingRow(L("清除浏览数据"), onClick = { Router.push("clear_data") }, leading = { Icon("clear", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("网站权限管理"), onClick = { Router.push("site_permissions") }, leading = { Icon("permission", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("密码管理"), onClick = { Router.push("passwords") }, leading = { Icon("key", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("网页通知"), summary = L("查看网页发来的通知记录"), onClick = { Router.push("web_notifications") }, leading = { Icon("notification", tint = c.primary, size = 22.dp) })
                Divider()
                SwitchRow(L("保存并自动填充密码"), s.autoFillPasswords, { v -> upd { it.copy(autoFillPasswords = v) } }, summary = L("登录后询问是否保存，下次自动填入"))
                Divider()
                SwitchRow(L("自动填充表单信息"), s.autoFillForms, { v -> upd { it.copy(autoFillForms = v) } }, summary = L("姓名、电话、邮箱、地址等"))
                Divider()
                SwitchRow(L("退出应用时清空历史记录"), s.clearHistoryOnExit, { v -> upd { it.copy(clearHistoryOnExit = v) } })
                Divider()
                SwitchRow(L("退出时清空 Cookie"), s.clearCookiesOnExit, { v -> upd { it.copy(clearCookiesOnExit = v) } }, summary = L("会退出所有网站的登录状态"))
                Divider()
                SwitchRow(L("退出时清空缓存"), s.clearCacheOnExit, { v -> upd { it.copy(clearCacheOnExit = v) } }, summary = L("缓存的图片、网页和临时文件"))
                Divider()
                SwitchRow(L("退出时删除已下载文件"), s.clearDownloadsOnExit, { v -> upd { it.copy(clearDownloadsOnExit = v) } }, summary = L("危险：同时删除下载记录和本地文件"))
                Divider()
                val blocked by AdBlocker.blockedTotal.collectAsState()
                SwitchRow(L("广告拦截"), s.blockAds, { v -> upd { it.copy(blockAds = v) } }, summary = String.format(L("已拦截 %d 条广告"), blocked))
                SettingRow(L("广告拦截规则"), onClick = { Router.push("ad_rules") }, leading = { Icon("adblock", tint = c.primary, size = 22.dp) })
                Divider()
                SwitchRow(L("恶意网址拦截"), s.blockMalware, { v -> upd { it.copy(blockMalware = v) } })
                Divider()
                SwitchRow(L("页面内识别邮箱"), s.telMailLinkify, { v -> upd { it.copy(telMailLinkify = v) } })
                Divider()
                SwitchRow(L("打开外部应用前询问"), s.openExternalConfirm, { v -> upd { it.copy(openExternalConfirm = v) } })
                Divider()
                SwitchRow(L("跳转陌生网站前提示"), s.domainWarn, { v -> upd { it.copy(domainWarn = v) } }, summary = L("防止从当前网站误点进入钓鱼网站"))
                Divider()
                SwitchRow(L("边缘滑动前进/后退"), s.swipeNav, { v -> upd { it.copy(swipeNav = v) } }, summary = L("左右屏幕边缘滑动；可关闭避免看小说/表格误触"))
            }

            // ---- 下载 ----
            SettingGroup(title = L("下载")) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    QText(L("下载保存位置"), fontSize = 15.sp)
                    Spacer(Modifier.height(4.dp))
                    val dirLabel = if (s.downloadDir.isBlank()) L("应用默认目录") else try {
                        Uri.parse(s.downloadDir).lastPathSegment?.substringAfterLast(':') ?: s.downloadDir
                    } catch (_: Exception) { s.downloadDir }
                    QText(dirLabel, color = c.sub, fontSize = 13.sp, maxLines = 2)
                    Spacer(Modifier.height(10.dp))
                    Row {
                        QButton(L("选择目录"), {
                            dirPicker.launch(s.downloadDir.takeIf { it.isNotBlank() }?.let { Uri.parse(it) })
                        }, height = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        QButton(L("恢复默认"), {
                            releaseDirPermission(s.downloadDir)
                            upd { it.copy(downloadDir = "") }
                        }, height = 34.dp, enabled = s.downloadDir.isNotBlank())
                    }
                }
                Divider()
                SwitchRow(L("下载前询问保存位置"), s.askDownloadLocation, { v -> upd { it.copy(askDownloadLocation = v) } })
                Divider()
                SwitchRow(L("移动数据下载提示"), s.mobileDataWarn, { v -> upd { it.copy(mobileDataWarn = v, mobileDataWarned = false) } })
                Divider()
                SettingRow(
                    L("下载方式"),
                    summary = if (s.externalDownloader.isBlank()) L("内置下载器（推荐）") else AppLabel(s.externalDownloader),
                    onClick = { downloaderPicker = true },
                )
            }

            // ---- 扩展与高级 ----
            SettingGroup(title = L("扩展与高级")) {
                SettingRow(L("用户脚本"), onClick = { Router.push("userscripts") }, leading = { Icon("script", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("网页打包"), onClick = { Router.push("app_packer") }, leading = { Icon("apk", tint = c.primary, size = 22.dp) })
                Divider()
                SwitchRow(L("RSS 订阅"), s.rssEnabled, { v -> upd { it.copy(rssEnabled = v) } })
                SettingRow(L("RSS 订阅源管理"), onClick = { Router.push("rss") }, leading = { Icon("rss", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("AI 调试接口（MCP）"), onClick = { Router.push("mcp") }, leading = { Icon("robot", tint = c.primary, size = 22.dp) })
                Divider()
                SwitchRow(L("网页视频悬浮窗"), s.videoFloating, { v -> upd { it.copy(videoFloating = v) } })
                Divider()
                SettingRow(L("字体"), onClick = { Router.push("fonts") }, leading = { Icon("font", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("恢复默认设置"), onClick = { resetAsk = true }, leading = { Icon("reset", tint = c.primary, size = 22.dp) })
            }

            // ---- 更新 ----
            SettingGroup(title = L("更新")) {
                SwitchRow(L("自动检查更新"), s.autoCheckUpdate, { v -> upd { it.copy(autoCheckUpdate = v) } })
                Divider()
                SettingRow(L("检查更新"), onClick = { Router.pushUnderSettings("update") })
                Divider()
                SettingRow(L("开源仓库地址"), summary = s.updateRepo, onClick = { repoEdit = true })
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (oneHandDialog) {
        ListMenu(
            items = listOf(
                MenuEntry(if (s.oneHandMode == "off") "check" else "close", L("关闭"), {
                    oneHandDialog = false
                    upd { it.copy(oneHandMode = "off") }
                }),
                MenuEntry(if (s.oneHandMode == "left") "check" else "chevron_left", L("左手模式（界面靠左）"), {
                    oneHandDialog = false
                    upd { it.copy(oneHandMode = "left") }
                }),
                MenuEntry(if (s.oneHandMode == "right") "check" else "arrow_right", L("右手模式（界面靠右）"), {
                    oneHandDialog = false
                    upd { it.copy(oneHandMode = "right") }
                }),
            ),
            onDismiss = { oneHandDialog = false },
            title = L("单手模式"),
        )
    }
    if (repoEdit) {
        InputDialog(
            title = L("开源仓库地址"), initial = s.updateRepo,
            onConfirm = { v -> upd { it.copy(updateRepo = v.trim()) }; repoEdit = false },
            onDismiss = { repoEdit = false }, hint = L("格式：用户名/仓库名"),
        )
    }
    if (countryPicker) {
        val options = listOf("auto" to L("自动识别"), "CN" to L("中国"), "US" to L("美国"), "GB" to L("英国"),
            "IN" to L("印度"), "JP" to L("日本"), "KR" to L("韩国"), "DE" to L("德国"), "FR" to L("法国"),
            "CA" to L("加拿大"), "AU" to L("澳大利亚"), "BR" to L("巴西"), "RU" to L("俄罗斯"))
        ListMenu(
            items = options.map { (code, label) ->
                MenuEntry(if (s.festivalCountry == code) "check" else "globe", label, {
                    countryPicker = false
                    upd { it.copy(festivalCountry = code) }
                    FestivalState.refresh(true)
                })
            },
            onDismiss = { countryPicker = false },
            title = L("只显示所选国家/地区的节日"),
        )
    }

    if (regionPicker) {
        val codes = listOf("auto") + listOf("CN", "US", "GB", "JP", "KR", "IN", "DE", "FR", "RU", "CA", "AU", "BR",
            "SG", "MY", "TH", "VN", "ID", "PH", "MX", "AE", "SA", "TR", "IT", "ES", "NL", "SE", "NO", "DK", "FI", "PL", "CH", "AT", "BE", "IE", "NZ", "ZA",
            "NG", "KE", "EG", "HK", "MO", "TW")
        ListMenu(
            items = codes.map { code ->
                val label = if (code == "auto") L("自动识别") + " · " + RegionPresets.regionName(DeviceRegion.country())
                    else RegionPresets.regionName(code)
                MenuEntry(if (s.regionCode == code) "check" else "globe", label, {
                    regionPicker = false
                    upd { it.copy(regionCode = code) }
                    DeviceRegion.reset()
                })
            },
            onDismiss = { regionPicker = false },
            title = L("首页快捷站点和默认搜索引擎会跟随所在地区"),
        )
    }
    if (resetAsk) {
        ConfirmDialog(
            title = L("恢复默认设置"), message = L("所有设置将恢复为默认值，书签、历史记录与密码不受影响。"),
            onConfirm = {
                resetAsk = false
                releaseDirPermission(s.downloadDir)
                SettingsStore.replace(Settings())
                Strings.init()
                DeviceRegion.reset()
                com.qingfeng.browser.features.shortcuts.AppShortcuts.refresh(ctx)
                com.qingfeng.browser.festival.HolidayIconSync.apply(ctx)
                Toasts.show(L("已恢复默认设置"))
                Router.clear()
            },
            onDismiss = { resetAsk = false }, danger = true, confirmText = L("恢复默认"),
        )
    }
    if (dialogStyleDialog) {
        ChoiceDialog(
            title = L("弹窗样式"),
            options = listOf(
                "native_sharp" to L("系统直角"),
                "native_round" to L("系统圆角"),
                "glass" to L("玻璃卡片"),
                "compact" to L("紧凑卡片"),
            ),
            selected = s.dialogStyle,
            onSelect = { v ->
                upd { it.copy(dialogStyle = v) }
                dialogStyleDialog = false
                Toasts.show(L("弹窗样式已更新"))
            },
            onDismiss = { dialogStyleDialog = false },
        )
    }

    if (downloaderPicker) {
        val ctx = LocalContext.current
        val apps = remember(downloaderPicker) {
            try {
                // 只查 https 会让 IDM、ADM、1DM 等多线程下载器不出现；把 http/file/content/安装包等入口一起查。
                val probes = listOf(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
                    Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
                    Intent(Intent.ACTION_VIEW, Uri.parse("file:///sdcard/test.zip")),
                    Intent(Intent.ACTION_VIEW, Uri.parse("content://media/external/file/1")),
                    Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://example/app.apk"), "application/vnd.android.package-archive"),
                    Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://example/file.bin"), "application/octet-stream"),
                )
                probes.flatMap { p -> ctx.packageManager.queryIntentActivities(p, PackageManager.MATCH_ALL) }
                    .map { ExternalApp(it.activityInfo.packageName, it.loadLabel(ctx.packageManager).toString()) }
                    .filter { it.pkg != ctx.packageName }
                    .distinctBy { it.pkg }
                    .sortedBy { it.label.lowercase() }
            } catch (_: Exception) { emptyList<ExternalApp>() }
        }
        QDialog(
            onDismiss = { downloaderPicker = false },
            title = L("选择下载方式"),
            buttons = {
                QButton(L("关闭"), { downloaderPicker = false }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Outline)
            },
        ) {
            QText(L("默认使用内置下载器。选择其他应用后，网页下载会交给它处理。"), color = colors().sub, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            SettingRow(
                L("内置下载器"), summary = if (s.externalDownloader.isBlank()) L("当前使用") else "",
                onClick = { upd { it.copy(externalDownloader = "") }; downloaderPicker = false; Toasts.show(L("已切换为内置下载器")) },
            )
            apps.forEach { app ->
                Divider()
                SettingRow(
                    app.label, summary = if (s.externalDownloader == app.pkg) L("当前使用") else app.pkg,
                    leading = { AppIcon(app.pkg) },
                    onClick = {
                        upd { it.copy(externalDownloader = app.pkg) }
                        downloaderPicker = false
                        Toasts.show(L("已选择 %s").format(app.label))
                    },
                )
            }
            if (apps.isEmpty()) {
                Divider()
                QText(L("没有找到可以处理下载链接的其他应用。"), color = colors().sub, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
            }
        }
    }
}

private data class ExternalApp(val pkg: String, val label: String)

@Composable
private fun AppIcon(pkg: String) {
    val ctx = LocalContext.current
    val bmp = remember(pkg) {
        try { ctx.packageManager.getApplicationIcon(pkg).toBitmap(48, 48) } catch (_: Exception) { null }
    }
    if (bmp != null) {
        androidx.compose.foundation.Image(
            bmp.asImageBitmap(), null,
            modifier = Modifier.size(28.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(7.dp)),
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
        )
    } else {
        com.qingfeng.browser.ui.Icon("download", tint = colors().sub, size = 24.dp)
    }
}

@Composable
private fun AppLabel(pkg: String): String {
    val ctx = LocalContext.current
    return try {
        val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
        ctx.packageManager.getApplicationLabel(ai).toString()
    } catch (_: Exception) { pkg }
}

private fun releaseDirPermission(dir: String) {
    if (dir.isBlank()) return
    try {
        com.qingfeng.browser.core.App.ctx.contentResolver.releasePersistableUriPermission(Uri.parse(dir), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    } catch (_: Exception) { }
}
