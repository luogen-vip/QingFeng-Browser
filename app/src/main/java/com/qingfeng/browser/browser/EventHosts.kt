package com.qingfeng.browser.browser

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.View
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.fmtSize
import com.qingfeng.browser.core.fmt
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.features.downloads.Downloads
import com.qingfeng.browser.features.permissions.SitePermissions
import com.qingfeng.browser.features.update.UpdateChecker
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap

/** 网页长按菜单 */
fun handleLongClick(tab: Tab, page: PageState, wv: WebView): Boolean {
    val hit = wv.hitTestResult
    val kind = when (hit.type) {
        android.webkit.WebView.HitTestResult.IMAGE_TYPE -> "image"
        android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> "imagelink"
        android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE -> "link"
        android.webkit.WebView.HitTestResult.PHONE_TYPE -> "tel"
        android.webkit.WebView.HitTestResult.EMAIL_TYPE -> "mail"
        else -> return false
    }
    val msg = Message.obtain()
    msg.target = object : android.os.Handler(android.os.Looper.getMainLooper()) {
        override fun handleMessage(m: Message) {
            val b = m.data ?: return
            val url = b.getString("url") ?: ""
            val src = b.getString("src") ?: hit.extra ?: ""
            val title = b.getString("title") ?: ""
            UiEvents.contextMenu.value = UiEvents.ContextReq(tab.id, kind, url, src, title.ifBlank { hit.extra ?: "" }, title)
        }
    }
    wv.requestFocusNodeHref(msg)
    return true
}

@Composable
fun EventHosts(tab: Tab) {
    val c = colors()
    val js by UiEvents.jsDialog.collectAsState()
    val perm by UiEvents.permission.collectAsState()
    val ext by UiEvents.external.collectAsState()
    val scriptInstall by UiEvents.scriptInstall.collectAsState()
    val domainWarn by UiEvents.domainWarn.collectAsState()
    val copyLink by UiEvents.copyLink.collectAsState()
    val ctxMenu by UiEvents.contextMenu.collectAsState()
    val videoMenu by UiEvents.videoMenu.collectAsState()
    val clipboardReq by UiEvents.clipboard.collectAsState()
    val chooser by UiEvents.chooser.collectAsState()
    val pending by Tabs.pendingDownload.collectAsState()
    val context = LocalContext.current
    var pendingPerm by remember { mutableStateOf<UiEvents.PermReq?>(null) }
    var pendingRemember by remember { mutableStateOf(false) }
    var imageSearchSrc by remember { mutableStateOf<String?>(null) }
    var previewUrl by remember { mutableStateOf<String?>(null) }
    val runtimePermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val p = pendingPerm
        pendingPerm = null
        if (p != null) {
            val granted = result.values.any { it }
            resolvePerm(p, if (granted) "allow" else "deny", pendingRemember)
        }
    }

    fun askPerm(p: UiEvents.PermReq, rememberChoice: Boolean) {
        val needed = runtimePermissions(p).filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) {
            resolvePerm(p, "allow", rememberChoice)
        } else {
            pendingPerm = p
            pendingRemember = rememberChoice
            runtimePermLauncher.launch(needed.toTypedArray())
        }
    }

    js?.let { d ->
        var value by remember(d) { mutableStateOf(d.defaultValue ?: "") }
        QDialog(
            onDismiss = { UiEvents.resolveJs(false) },
            title = d.title.ifBlank { L("青枫浏览器") },
            dismissOnClickOutside = d.kind == "alert",
            buttons = {
                if (d.kind != "alert") QButton(L("取消"), { UiEvents.resolveJs(false) }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("确定"), { UiEvents.resolveJs(true, value) }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            QText(d.message.ifBlank { d.title }, fontSize = 14.sp)
            if (d.kind == "prompt") {
                Spacer(Modifier.height(12.dp))
                com.qingfeng.browser.ui.QTextField(value, { value = it }, singleLine = true, onDone = { UiEvents.resolveJs(true, value) })
            }
            QText(fmt(L("来自 %s 的页面显示"), host(d)), fontSize = 11.sp, color = c.sub, modifier = Modifier.padding(top = 10.dp))
        }
    }

    perm?.let { p ->
        val what = when (p.kind) { "location" -> L("位置信息"); "camera" -> L("摄像头"); "microphone" -> L("麦克风"); "camera_mic" -> L("摄像头和麦克风"); else -> L("发送通知") }
        QDialog(
            onDismiss = { resolvePerm(p, "deny", false) },
            title = L("网页权限请求"),
            buttons = {
                Column(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth()) {
                        QButton(L("拒绝"), { resolvePerm(p, "deny", true) }, Modifier.weight(1f), style = BtnStyle.Outline)
                        Spacer(Modifier.width(10.dp))
                        QButton(L("允许"), { askPerm(p, true) }, Modifier.weight(1f), style = BtnStyle.Primary)
                    }
                    Spacer(Modifier.height(10.dp))
                    QButton(L("仅允许这一次"), { askPerm(p, false) }, Modifier.fillMaxWidth(), style = BtnStyle.Text)
                }
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SiteIcon(p.url, 36.dp)
                Spacer(Modifier.width(10.dp))
                QText(fmt(L("%s 想要使用您的%s"), p.host, what), fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            QText(L("选择“允许”或“拒绝”会为该网站记住此设置，可随时在 网页信息 → 网站权限 中修改。"), fontSize = 12.sp, color = c.sub)
        }
    }

    copyLink?.let { req ->
        QDialog(
            onDismiss = { UiEvents.copyLink.value = null },
            title = L("链接已复制"),
            buttons = {
                QButton(L("关闭"), { UiEvents.copyLink.value = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("快速分享"), {
                    com.qingfeng.browser.core.shareText(App.ctx, req.url, req.title)
                    UiEvents.copyLink.value = null
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            QText(req.title, fontSize = 14.sp, maxLines = 2)
            Spacer(Modifier.height(6.dp))
            QText(req.url, fontSize = 11.sp, color = c.sub, maxLines = 3)
        }
    }

    domainWarn?.let { req ->
        QDialog(
            onDismiss = { UiEvents.domainWarn.value = null },
            title = L("即将离开当前网站"),
            buttons = {
                QButton(L("返回"), { UiEvents.domainWarn.value = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("继续访问"), {
                    UiEvents.domainWarn.value = null
                    req.onContinue()
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            QText(fmt(L("从 %s 跳转到陌生域名"), hostOf(req.from)), fontSize = 13.sp, color = c.sub)
            Spacer(Modifier.height(6.dp))
            QText(hostOf(req.to), fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            QText(req.to, fontSize = 11.sp, color = c.sub, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }

    scriptInstall?.let { req ->
        QDialog(
            onDismiss = { UiEvents.scriptInstall.value = null },
            title = L("安装用户脚本？"),
            buttons = {
                QButton(L("取消"), { UiEvents.scriptInstall.value = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("安装"), {
                    val result = com.qingfeng.browser.features.userscripts.Userscripts.add(req.source)
                    UiEvents.scriptInstall.value = null
                    if (result.isSuccess) {
                        com.qingfeng.browser.core.Toasts.show(L("脚本已安装，可在功能菜单 → 用户脚本里启用/关闭"))
                    } else {
                        com.qingfeng.browser.core.Toasts.show(result.exceptionOrNull()?.message ?: L("脚本安装失败"))
                    }
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            QText(req.name, fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            if (req.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                QText(req.description, fontSize = 13.sp, color = c.sub)
            }
            Spacer(Modifier.height(8.dp))
            QText(L("匹配站点：") + req.matches.take(4).joinToString("、").ifBlank { L("未声明") }, fontSize = 12.sp, color = c.sub)
            Spacer(Modifier.height(6.dp))
            QText(L("脚本只会在匹配的网页里运行；安装后可在脚本管理里随时关闭或卸载。"), fontSize = 12.sp, color = c.sub)
        }
    }

    clipboardReq?.let { req ->
        fun finish(text: String?, ok: Boolean) {
            UiEvents.clipboard.value = null
            req.result(text, ok)
        }
        QDialog(
            onDismiss = { finish(null, false) },
            title = L("网页想读取剪贴板"),
            buttons = {
                QButton(L("拒绝"), { finish(null, false) }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("仅本次允许"), {
                    val text = try {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val clip = cm.primaryClip
                        if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context).toString() else ""
                    } catch (_: Exception) { "" }
                    finish(text, true)
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SiteIcon(req.url, 36.dp)
                Spacer(Modifier.width(10.dp))
                QText(fmt(L("%s 想要读取你复制的内容"), req.host), fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            QText(L("允许后网页才能拿到剪贴板文字，本次授权只在当前页面有效。"), fontSize = 12.sp, color = c.sub)
        }
    }

    ext?.let { e ->
        QDialog(
            onDismiss = { UiEvents.external.value = null },
            title = L("打开其他应用"),
            buttons = {
                QButton(L("取消"), { UiEvents.external.value = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("打开"), {
                    UiEvents.external.value = null
                    // 必须复用 handleNavigation 解析出的 Intent。intent:// 链接的 scheme/package
                    // 都在 Intent 里，拿原始 URL 重新构造 ACTION_VIEW 会丢掉这些信息。
                    val fallback = try { Intent(Intent.ACTION_VIEW, Uri.parse(e.url)) } catch (_: Exception) { null }
                    val target = e.intent?.let { Intent(it) } ?: fallback
                    var ok = false
                    if (target != null) {
                        if (target.component == null && target.`package` == null && !e.pkg.isNullOrBlank()) {
                            // 系统给出了明确的应用时优先打开它；失败后 launchExternalIntent 会去掉包名重试。
                            target.setPackage(e.pkg)
                        }
                        ok = com.qingfeng.browser.core.launchExternalIntent(App.ctx, target, e.url)
                    }
                    if (!ok) com.qingfeng.browser.core.Toasts.show(L("没有可打开此链接的应用"))
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(e)
                Spacer(Modifier.width(10.dp))
                QText(if (e.label.isBlank()) L("是否打开此链接？") else fmt(L("要用 %s 打开吗？"), e.label), fontSize = 15.sp)
            }
            Spacer(Modifier.height(8.dp))
            QText(e.url, fontSize = 12.sp, color = c.sub)
        }
    }

    ctxMenu?.let { m ->
        val url = m.url.ifBlank { m.src }
        val items = when (m.kind) {
            "image", "imagelink" -> listOf(
                MenuEntry("download", L("保存图片"), { Downloads.saveImage(m.src, com.qingfeng.browser.core.Http.ua(), tab.page.url, tab.page.incognito && com.qingfeng.browser.core.App.settings.value.incognitoDownloadAutoDelete) }),
                MenuEntry("image", L("查看图片"), { com.qingfeng.browser.features.preview.ImageViewer.open(m.src, tab.page.url) }),
                MenuEntry("image", L("看图模式"), { tab.page.webView?.let { openWebGallery(it, m.src) } }),
                MenuEntry("search", L("以图搜图"), { imageSearchSrc = m.src }),
                MenuEntry("copy", L("复制图片链接"), { copyToClipboard(App.ctx, m.src) }),
                MenuEntry("share", L("分享图片链接"), { shareText(App.ctx, m.src) }),
            ) + if (m.url.isNotBlank()) listOf(MenuEntry("open_in_new", L("打开链接"), {
                // 从图片/视频长按打开链接时留在当前标签页，让 WebView 历史保留来源页；
                // 原先强制新标签会导致返回直接掉回浏览器首页，看不到刚才的图片/视频。
                Tabs.openUrl(m.url, newTab = false)
            })) else emptyList()
            "link" -> listOf(
                MenuEntry("link", L("预览链接"), {
                    previewUrl = url
                    UiEvents.contextMenu.value = null
                }),
                MenuEntry("open_in_new", L("新标签打开"), { Tabs.openUrl(url, newTab = true) }),
                MenuEntry("tabs", L("后台打开"), { Tabs.newTab(url, background = true) }),
                MenuEntry("copy", L("复制链接"), { copyToClipboard(App.ctx, url) }),
                MenuEntry("share", L("分享链接"), { shareText(App.ctx, url) }),
                MenuEntry("bookmark", L("收藏书签"), { com.qingfeng.browser.features.bookmarks.Bookmarks.add(url, m.title.ifBlank { url }) }),
            )
            "tel" -> listOf(MenuEntry("phone", L("拨打电话") + " " + url, {
                try { App.ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + url))) } catch (_: Exception) { }
            }))
            "mail" -> listOf(MenuEntry("mail", L("发送邮件") + " " + url, {
                try { App.ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + url))) } catch (_: Exception) { }
            }))
            else -> listOf(MenuEntry("copy", L("复制"), { copyToClipboard(App.ctx, m.text) }))
        }
        ListMenu(items, onDismiss = { UiEvents.contextMenu.value = null }, title = m.title.ifBlank { m.text.ifBlank { m.src.ifBlank { m.url } } })
    }

    previewUrl?.let { u ->
        com.qingfeng.browser.features.preview.LinkPreviewDialog(
            url = u,
            onDismiss = { previewUrl = null },
            onOpen = { target ->
                previewUrl = null
                UiEvents.contextMenu.value = null
                Tabs.openUrl(target, newTab = true)
            },
        )
    }

    videoMenu?.let { m ->
        val canDownload = m.url.startsWith("http://", true) || m.url.startsWith("https://", true)
        ListMenu(
            listOf(
                MenuEntry("copy", L("复制视频地址"), {
                    UiEvents.videoMenu.value = null
                    copyToClipboard(App.ctx, m.url)
                }),
                MenuEntry("download", L("下载视频"), {
                    UiEvents.videoMenu.value = null
                    if (canDownload) {
                        Downloads.submit(m.url, com.qingfeng.browser.core.Http.ua(), null, null, m.pageUrl)
                    } else {
                        com.qingfeng.browser.core.Toasts.show(L("这是 blob/data 流，当前无法直接下载；先复制地址"))
                    }
                }),
                MenuEntry("open_in_new", L("在新标签打开"), {
                    UiEvents.videoMenu.value = null
                    Tabs.openUrl(m.url, newTab = true)
                }),
            ),
            onDismiss = { UiEvents.videoMenu.value = null },
            title = m.title.ifBlank { L("视频") },
        )
    }

    imageSearchSrc?.let { src ->
        val encoded = Uri.encode(src)
        val engines = listOf(
            L("Google Lens") to "https://lens.google.com/uploadbyurl?url=$encoded",
            L("百度识图") to "https://graph.baidu.com/upload?image=$encoded&tn=pc&from=pc",
            L("Bing 以图搜图") to "https://www.bing.com/images/searchbyimage/upload?cbir=sbi&imgurl=$encoded",
            L("Yandex 以图搜图") to "https://yandex.com/images/search?rpt=imageview&url=$encoded",
        )
        QDialog(
            onDismiss = { imageSearchSrc = null },
            title = L("以图搜图"),
            buttons = {
                QButton(L("取消"), { imageSearchSrc = null }, Modifier.fillMaxWidth(), style = BtnStyle.Outline)
            },
        ) {
            QText(L("选择搜索引擎，用这张图片搜索相似内容。"), color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            engines.forEach { (name, url) ->
                QButton(name, {
                    imageSearchSrc = null
                    com.qingfeng.browser.core.ImageSearch.open(name, src, tab.page.url)
                }, Modifier.fillMaxWidth(), style = BtnStyle.Outline, height = 40.dp, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // 文件选择
    val single = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        UiEvents.chooser.value?.let { it.cb.onReceiveValue(if (uri == null) null else arrayOf(uri)) }
        UiEvents.chooser.value = null
    }
    val multi = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        UiEvents.chooser.value?.let { it.cb.onReceiveValue(if (uris.isNullOrEmpty()) null else uris.toTypedArray()) }
        UiEvents.chooser.value = null
    }
    // 网页 accept 为 */* 时不能再走 OpenDocument：部分 ROM 的 DocumentsUI 会把
    // apk/压缩包/未知 MIME 全部画成灰色且点不了，必须用 GET_CONTENT 的契约。
    val anySingle = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        UiEvents.chooser.value?.let { it.cb.onReceiveValue(if (uri == null) null else arrayOf(uri)) }
        UiEvents.chooser.value = null
    }
    val anyMulti = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        UiEvents.chooser.value?.let { it.cb.onReceiveValue(if (uris.isNullOrEmpty()) null else uris.toTypedArray()) }
        UiEvents.chooser.value = null
    }
    LaunchedEffect(chooser) {
        val req = chooser ?: return@LaunchedEffect
        val mimes = acceptToMimes(req.acceptTypes)
        if (mimes.size == 1 && mimes[0] == "*/*") {
            if (req.multiple) anyMulti.launch("*/*") else anySingle.launch("*/*")
        } else if (req.multiple) multi.launch(mimes) else single.launch(mimes)
    }

    // 下载确认
    pending?.let { d ->
        val name = com.qingfeng.browser.core.guessFileName(d.url, d.disposition, d.mime)
        ConfirmDialog(
            title = L("下载文件"),
            message = name + "\n" + hostOf(d.url),
            confirmText = L("下载"),
            onConfirm = {
                Tabs.pendingDownload.value = null
                Downloads.submit(
                    d.url, d.ua, d.disposition, d.mime, d.referer,
                    skipConfirm = true,
                    source = if (d.incognito) com.qingfeng.browser.features.downloads.DownloadTask.SOURCE_INCOGNITO else 0,
                )
            },
            onDismiss = { Tabs.pendingDownload.value = null },
        )
    }
}

private fun host(d: UiEvents.JsDialogReq): String = try { android.net.Uri.parse(Tabs.byId(d.tabId)?.page?.url ?: "").host ?: "" } catch (_: Exception) { "" }
private fun hostOf(u: String) = com.qingfeng.browser.core.hostOf(u)

@Composable
private fun AppIcon(e: UiEvents.ExternalReq) {
    val c = colors()
    Box(Modifier.size(40.dp).clip(CircleShape).background(c.field), contentAlignment = Alignment.Center) {
        val bmp: Bitmap? = e.icon
        if (bmp != null) Image(bmp.asImageBitmap(), null, modifier = Modifier.size(40.dp).clip(CircleShape))
        else Icon("mobile", tint = c.primary, size = 22.dp)
    }
}

private fun runtimePermissions(p: UiEvents.PermReq): List<String> {
    val out = ArrayList<String>()
    when (p.kind) {
        "location" -> {
            out.add(Manifest.permission.ACCESS_FINE_LOCATION)
            out.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        "camera" -> {
            out.add(Manifest.permission.CAMERA)
            if (p.request?.resources?.contains(android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE) == true) {
                out.add(Manifest.permission.RECORD_AUDIO)
            }
        }
        "microphone" -> out.add(Manifest.permission.RECORD_AUDIO)
        "camera_mic" -> {
            out.add(Manifest.permission.CAMERA)
            out.add(Manifest.permission.RECORD_AUDIO)
        }
        "notifications" -> if (Build.VERSION.SDK_INT >= 33) out.add(Manifest.permission.POST_NOTIFICATIONS)
    }
    return out
}

private fun resolvePerm(p: UiEvents.PermReq, value: String, remember: Boolean) {
    UiEvents.permission.value = null
    when (p.kind) {
        "location" -> {
            if (remember) SitePermissions.set(p.host, p.kind, value)
            // 必须把结果回给内核；否则网页的定位请求永远悬挂，天气/地图页面会一直转圈。
            if (p.gecko != null) p.gecko.accept(value)
            else p.geo?.invoke(p.url, value == "allow", remember)
        }
        "notifications" -> {
            if (remember) SitePermissions.set(p.host, p.kind, value)
            if (p.gecko != null) p.gecko.accept(value) else p.onNotifResult?.invoke(value)
        }
        else -> {
            if (remember) {
                if (p.kind == "camera_mic") {
                    SitePermissions.set(p.host, SitePermissions.KIND_CAMERA, value)
                    SitePermissions.set(p.host, SitePermissions.KIND_MIC, value)
                } else SitePermissions.set(p.host, p.kind, value)
            }
            if (p.gecko != null) {
                p.gecko.accept(value)
                return
            }
            val req = p.request ?: return
            if (value == "allow") {
                val ctx = App.ctx
                val cam = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                val mic = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                val res = req.resources.filter {
                    (it == android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE && cam) ||
                        (it == android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE && mic)
                }
                if (res.isEmpty()) req.deny() else req.grant(res.toTypedArray())
            } else req.deny()
        }
    }
}

/** 自动检查更新发现新版本时的提醒 */
@Composable
fun UpdatePromptHost() {
    val info by UpdateChecker.pendingPrompt.collectAsState()
    info?.let { i ->
        QDialog(
            onDismiss = { UpdateChecker.later(i) },
            title = fmt(L("发现新版本 %s"), i.versionName.ifBlank { i.tag.removePrefix("v") }),
            buttons = {
                QButton(L("稍后"), { UpdateChecker.later(i) }, Modifier.weight(1f), style = BtnStyle.Outline, fontSize = 14.sp)
                QButton(L("下载"), { UpdateChecker.pendingPrompt.value = null; UpdateChecker.download(App.ctx, i) }, Modifier.weight(1f), style = BtnStyle.Primary, fontSize = 14.sp)
            },
        ) {
            QText(UpdateChecker.plainNotes(i.notes).take(600).ifBlank { L("修复已知问题并优化体验") }, fontSize = 13.sp, color = colors().sub)
            Spacer(Modifier.height(8.dp))
            QText(if (i.sizeBytes > 0) fmt(L("安装包大小：%s"), fmtSize(i.sizeBytes)) else "", fontSize = 12.sp, color = colors().sub)
            QText(L("下载在后台进行，不影响继续浏览网页"), fontSize = 12.sp, color = colors().sub)
            Spacer(Modifier.height(6.dp))
            com.qingfeng.browser.ui.QText(
                L("查看发行说明"), fontSize = 13.sp, color = colors().primary, modifier = Modifier.tap { UpdateChecker.later(i); UpdateChecker.openReleasePage(i) },
            )
        }
    }
}

/** 把网页 accept 里的扩展名转成 MIME；Android 文件选择器只认 MIME，直接传 ".pdf" 会选不到文件。 */
private fun acceptToMimes(accept: String): Array<String> {
    val raw = accept.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
    if (raw.isEmpty() || raw.contains("*/*")) return arrayOf("*/*")
    val out = LinkedHashSet<String>()
    for (t in raw) {
        if (t.contains("/")) { out.add(t); continue }
        val ext = t.removePrefix(".")
        val mime = when (ext) {
            "jpg", "jpeg", "jpe" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "ico", "cur" -> "image/x-icon"
            "svg", "svgz" -> "image/svg+xml"
            "avif" -> "image/avif"
            "heic", "heif" -> "image/heic"
            "tif", "tiff" -> "image/tiff"
            "pdf" -> "application/pdf"
            "txt", "log", "md" -> "text/plain"
            "html", "htm", "mhtml", "mht" -> "text/html"
            "css" -> "text/css"
            "csv" -> "text/csv"
            "xml" -> "application/xml"
            "json" -> "application/json"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"
            "ppt", "pptx" -> "application/vnd.ms-powerpoint"
            "zip" -> "application/zip"
            "rar" -> "application/x-rar-compressed"
            "7z" -> "application/x-7z-compressed"
            "tar" -> "application/x-tar"
            "gz", "tgz" -> "application/gzip"
            "apk" -> "application/vnd.android.package-archive"
            "xapk", "apks", "apkm" -> "application/octet-stream"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "oga" -> "audio/ogg"
            "flac" -> "audio/flac"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "epub" -> "application/epub+zip"
            else -> "application/octet-stream"
        }
        out.add(mime)
    }
    return out.toTypedArray()
}
