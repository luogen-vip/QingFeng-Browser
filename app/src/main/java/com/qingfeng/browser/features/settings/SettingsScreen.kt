package com.qingfeng.browser.features.settings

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Settings
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.Strings
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.features.ads.AdBlocker
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.theme.colors
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt
import java.io.File

private fun upd(block: (Settings) -> Settings) = SettingsStore.update(block)

/** 设置首页（route "settings"） */
@Composable
fun SettingsScreen() {
    val s by SettingsStore.settings.collectAsState()
    val c = colors()
    BackHandler { Router.pop() }
    var repoEdit by remember { mutableStateOf(false) }
    var resetAsk by remember { mutableStateOf(false) }
    var uaCustom by remember(s.customUA) { mutableStateOf(s.customUA) }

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
        ActionBar(L("设置"), { Router.pop() })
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
                SettingRow(L("意见反馈"), onClick = { Router.push("feedback") }, leading = { Icon("feedback", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("关于青枫浏览器"), onClick = { Router.push("about") }, leading = { Icon("info", tint = c.primary, size = 22.dp) })
            }

            // ---- 搜索与浏览 ----
            SettingGroup(title = L("搜索与浏览")) {
                SettingRow(
                    L("搜索引擎"), summary = String.format(L("当前：%s"), s.engine().name), onClick = { Router.push("search_engines") },
                    leading = { Icon("search", tint = c.primary, size = 22.dp) },
                )
                Divider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    var zoomSlider by remember(s.textZoom) { mutableFloatStateOf(s.textZoom.toFloat()) }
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
            }

            // ---- 通用 ----
            SettingGroup(title = L("通用")) {
                SegRow(L("语言"), listOf(L("跟随系统"), L("简体中文"), L("English")), listOf("system", "zh", "en").indexOf(s.language).coerceAtLeast(0),
                    { i -> upd { it.copy(language = listOf("system", "zh", "en")[i]) }; Strings.init() })
                Divider()
                SegRow(L("外观"), listOf(L("浅色"), L("深色"), L("跟随系统")), listOf("light", "dark", "system").indexOf(s.themeMode).coerceAtLeast(0),
                    { i -> upd { it.copy(themeMode = listOf("light", "dark", "system")[i]) } })
                Divider()
                SegRow(L("地址栏位置"), listOf(L("顶部"), L("底部")), if (s.addressBarPosition == "bottom") 1 else 0,
                    { i -> upd { it.copy(addressBarPosition = if (i == 1) "bottom" else "top") } })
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

            // ---- 隐私与安全 ----
            SettingGroup(title = L("隐私与安全")) {
                SwitchRow(L("允许第三方 Cookie"), s.thirdPartyCookies, { v -> upd { it.copy(thirdPartyCookies = v) } }, summary = L("关闭后部分网站的登录状态可能无法保持"))
                Divider()
                SettingRow(L("清除浏览数据"), onClick = { Router.push("clear_data") }, leading = { Icon("clear", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("网站权限管理"), onClick = { Router.push("site_permissions") }, leading = { Icon("permission", tint = c.primary, size = 22.dp) })
                Divider()
                SettingRow(L("密码管理"), onClick = { Router.push("passwords") }, leading = { Icon("key", tint = c.primary, size = 22.dp) })
                Divider()
                SwitchRow(L("保存并自动填充密码"), s.autoFillPasswords, { v -> upd { it.copy(autoFillPasswords = v) } }, summary = L("登录后询问是否保存，下次自动填入"))
                Divider()
                SwitchRow(L("自动填充表单信息"), s.autoFillForms, { v -> upd { it.copy(autoFillForms = v) } }, summary = L("姓名、电话、邮箱、地址等"))
                Divider()
                SwitchRow(L("退出应用时清空历史记录"), s.clearHistoryOnExit, { v -> upd { it.copy(clearHistoryOnExit = v) } })
                Divider()
                val blocked by AdBlocker.blockedTotal.collectAsState()
                SwitchRow(L("广告拦截"), s.blockAds, { v -> upd { it.copy(blockAds = v) } }, summary = String.format(L("已拦截 %d 条广告"), blocked))
                SettingRow(L("广告拦截规则"), onClick = { Router.push("ad_rules") }, leading = { Icon("adblock", tint = c.primary, size = 22.dp) })
                Divider()
                SwitchRow(L("恶意网址拦截"), s.blockMalware, { v -> upd { it.copy(blockMalware = v) } })
                Divider()
                SwitchRow(L("页面内识别电话与邮箱"), s.telMailLinkify, { v -> upd { it.copy(telMailLinkify = v) } })
                Divider()
                SwitchRow(L("打开外部应用前询问"), s.openExternalConfirm, { v -> upd { it.copy(openExternalConfirm = v) } })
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
            }

            // ---- 扩展与高级 ----
            SettingGroup(title = L("扩展与高级")) {
                SettingRow(L("用户脚本"), onClick = { Router.push("userscripts") }, leading = { Icon("script", tint = c.primary, size = 22.dp) })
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
                SettingRow(L("检查更新"), onClick = { Router.push("about") })
                Divider()
                SettingRow(L("开源仓库地址"), summary = s.updateRepo, onClick = { repoEdit = true })
            }

            SettingGroup(title = L("关于")) {
                SettingRow(L("关于青枫浏览器"), onClick = { Router.push("about") }, leading = { Icon("info", tint = c.primary, size = 22.dp) })
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (repoEdit) {
        InputDialog(
            title = L("开源仓库地址"), initial = s.updateRepo,
            onConfirm = { v -> upd { it.copy(updateRepo = v.trim()) }; repoEdit = false },
            onDismiss = { repoEdit = false }, hint = L("格式：用户名/仓库名"),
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
                Toasts.show(L("已恢复默认设置"))
                Router.clear()
            },
            onDismiss = { resetAsk = false }, danger = true, confirmText = L("恢复默认"),
        )
    }
}

private fun releaseDirPermission(dir: String) {
    if (dir.isBlank()) return
    try {
        com.qingfeng.browser.core.App.ctx.contentResolver.releasePersistableUriPermission(Uri.parse(dir), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    } catch (_: Exception) { }
}
