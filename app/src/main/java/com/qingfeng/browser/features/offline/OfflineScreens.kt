package com.qingfeng.browser.features.offline

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.browser.SiteIcon
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors
import java.io.File

/** 离线缓存列表：阅读模式正文和整页静态快照，可断网打开。 */
@Composable
fun OfflinePagesScreen() {
    val c = colors()
    var items by remember { mutableStateOf(OfflineArticles.all()) }
    var clearAsk by remember { mutableStateOf(false) }
    var deleteAsk by remember { mutableStateOf<OfflineArticles.Item?>(null) }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("离线正文 / 网页缓存"), { Router.pop() }) {
            if (items.isNotEmpty()) QIconButton("trash", { clearAsk = true }, tint = c.sub)
        }
        if (items.isEmpty()) {
            EmptyView(L("还没有离线缓存；在网页“更多”里选择“离线保存正文”或“离线保存网页”"), icon = "storage")
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                items(items, key = { it.id }) { item ->
                    SettingGroup {
                        Row(Modifier.fillMaxWidth().tap {
                            if (item.kind == "page") {
                                Router.push("offline_page", mapOf("id" to item.id.toString()))
                            } else {
                                Router.push("offline_reader", mapOf("id" to item.id.toString()))
                            }
                        }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            // 站点头像 + 类型图标：一眼区分是哪个网站、缓存的是正文还是整页网页。
                            SiteIcon(item.url, 30.dp, radius = 8.dp)
                            Spacer(Modifier.width(8.dp))
                            Icon(if (item.kind == "page") "globe" else "file_text", tint = c.primary, size = 20.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                QText(item.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                                Spacer(Modifier.height(3.dp))
                                QText(item.url, color = c.sub, fontSize = 11.sp, maxLines = 1)
                                QText(
                                    if (item.kind == "page") L("网页快照") + " · " + fmtTime(item.time)
                                    else L("正文") + " · " + L("%d 段").format(item.paragraphs.size) + " · " + fmtTime(item.time),
                                    color = c.sub, fontSize = 11.sp,
                                )
                            }
                            QIconButton("trash", { deleteAsk = item }, size = 34.dp, iconSize = 18.dp)
                        }
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
    if (clearAsk) ConfirmDialog(
        title = L("清空离线缓存"),
        message = L("会删除全部离线正文和网页快照，删除后不可恢复。确定清空吗？"),
        confirmText = L("清空"),
        danger = true,
        onConfirm = {
            OfflineArticles.clear()
            items = emptyList()
            clearAsk = false
        },
        onDismiss = { clearAsk = false },
    )
    deleteAsk?.let { item ->
        ConfirmDialog(
            title = L("删除离线缓存"),
            message = item.title + "\n" + L("删除后不可恢复。"),
            confirmText = L("删除"),
            danger = true,
            onConfirm = {
                OfflineArticles.remove(item.id)
                items = OfflineArticles.all()
                deleteAsk = null
            },
            onDismiss = { deleteAsk = null },
        )
    }
}

/** 离线正文阅读：完全不联网。 */
@Composable
fun OfflineReaderScreen(args: Map<String, String>) {
    val c = colors()
    val id = args["id"]?.toLongOrNull()
    val item = remember(id) { id?.let { OfflineArticles.get(it) } }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(item?.title ?: L("离线文章"), { Router.pop() }) {
            item?.let { it ->
                QIconButton("share", {
                    shareText(com.qingfeng.browser.core.App.ctx, buildString {
                        append(it.title).append("\n\n")
                        if (it.url.isNotBlank()) append(it.url).append("\n\n")
                        it.paragraphs.forEach { p -> append(p).append("\n\n") }
                    })
                })
            }
        }
        if (item == null) {
            EmptyView(L("这篇离线文章已被删除"), icon = "file_text")
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp)) {
                QText(item.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                QText(item.url, color = c.sub, fontSize = 11.sp, maxLines = 2)
                Spacer(Modifier.height(14.dp))
                Divider()
                Spacer(Modifier.height(14.dp))
                item.paragraphs.forEach { p ->
                    QText(p, fontSize = 16.sp, modifier = Modifier.padding(bottom = 12.dp))
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
}

/** 离线网页快照：读取保存到本地的 index.html 及资源，完全不联网。 */
@Composable
fun OfflinePageScreen(args: Map<String, String>) {
    val ctx = LocalContext.current
    val id = args["id"]?.toLongOrNull()
    val item = remember(id) { id?.let { OfflineArticles.get(it) } }
    BackHandler { Router.pop() }
    val file = remember(item?.file) { item?.file?.takeIf { it.isNotBlank() }?.let { File(App.ctx.filesDir, it) } }
    val web = remember(id) {
        WebView(ctx).apply {
            // 离线快照保存的是已经渲染完成的 DOM，关闭脚本避免站点脚本把内容清空或重新请求网络。
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowFileAccessFromFileURLs = true
            settings.allowUniversalAccessFromFileURLs = false
            settings.loadsImagesAutomatically = true
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url.toString()
                    if (u.startsWith("file:", true) || u.startsWith("about:", true)) return false
                    Tabs.openUrl(u, newTab = true)
                    Router.clear()
                    return true
                }
            }
        }
    }
    DisposableEffect(web) {
        onDispose { runCatching { web.destroy() } }
    }
    LaunchedEffect(file) {
        file?.takeIf { it.exists() }?.let { web.loadUrl(it.toURI().toString()) }
    }
    Column(Modifier.fillMaxSize()) {
        ActionBar(item?.title ?: L("离线网页"), { Router.pop() }) {
            item?.let { it ->
                QIconButton("share", {
                    shareText(App.ctx, buildString {
                        append(it.title).append("\n\n")
                        if (it.url.isNotBlank()) append(it.url)
                    })
                })
            }
        }
        if (file == null || !file.exists()) {
            EmptyView(L("这个网页快照已被删除"), icon = "globe")
        } else {
            AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
        }
    }
}
