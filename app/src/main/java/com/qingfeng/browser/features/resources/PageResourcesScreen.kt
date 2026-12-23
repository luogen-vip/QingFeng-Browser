package com.qingfeng.browser.features.resources

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.PageResources
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.browser.SiteIcon
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.features.downloads.Downloads
import com.qingfeng.browser.features.preview.ImageViewer
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.launch
import java.io.File

/** 网页资源提取结果页：图片、链接、视频、音频、文字，全部来自当前页面 DOM。 */
@Composable
fun PageResourcesScreen(args: Map<String, String>) {
    val c = colors()
    val tabId = args["tabId"]?.toIntOrNull() ?: Tabs.current?.id
    var data by remember { mutableStateOf<PageResources.Data?>(null) }
    var loading by remember { mutableStateOf(true) }
    // 从图片/视频预览返回时 Composable 会重新创建，remember 会丢；按 tabId 持久化分类，
    // 保证用户从哪个分类点进去，返回还停在哪个分类。
    val savedTab = ResourceViewState.selected[tabId ?: -1] ?: 0
    var tab by remember(tabId) { mutableStateOf(savedTab) }
    var pendingBatch by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    BackHandler { Router.pop() }

    fun load() {
        if (tabId == null) {
            loading = false
            data = null
            return
        }
        scope.launch {
            loading = true
            data = try { PageResources.load(tabId) } catch (_: Exception) { null }
            loading = false
        }
    }
    LaunchedEffect(tabId) { load() }
    LaunchedEffect(tab) { ResourceViewState.selected[tabId ?: -1] = tab }

    fun copyAll() {
        val d = data ?: return
        val text = when (tab) {
            0 -> d.images.joinToString("\n") { it.url }
            1 -> d.links.joinToString("\n") { it.url }
            2 -> d.videos.joinToString("\n") { it.url }
            3 -> d.audios.joinToString("\n") { it.url }
            else -> d.text
        }
        if (text.isBlank()) {
            Toasts.show(L("没有可复制的内容"))
            return
        }
        copyToClipboard(App.ctx, text)
        Toasts.show(L("已复制到剪贴板"))
    }

    fun batchDownload() {
        val d = data ?: return
        val list = when (tab) {
            0 -> d.images
            2 -> d.videos
            3 -> d.audios
            else -> emptyList()
        }.filter { PageResources.downloadable(it.url) && !it.url.contains(".m3u8", true) }.take(20)
        if (list.isEmpty()) {
            Toasts.show(L("没有可直接下载的资源"))
            return
        }
        list.forEach { item ->
            if (tab == 0) Downloads.saveImage(item.url, Http.ua(), d.url, quiet = true)
            else Downloads.submit(
                item.url, Http.ua(), null,
                if (tab == 3) Downloads.mediaMime(item.url, true) else Downloads.mediaMime(item.url),
                d.url, skipConfirm = true, allowExternal = false, quiet = true,
            )
        }
        Toasts.show(L("已开始下载 %d 个文件").format(list.size))
    }

    fun exportText() {
        val d = data ?: return
        if (d.text.isBlank()) {
            Toasts.show(L("当前页面没有可导出的文字"))
            return
        }
        val name = safeName(d.title) + ".txt"
        val body = buildString {
            append(d.title.ifBlank { L("网页文字") }).append("\n")
            if (d.url.isNotBlank()) append(d.url).append("\n\n")
            append(d.text)
        }
        try {
            val file = File(Files.cacheDir(App.ctx), "page-text-${System.currentTimeMillis()}.txt")
            file.writeText(body)
            Downloads.saveLocalFile(file, name, "text/plain")
        } catch (e: Exception) {
            Toasts.show(L("导出文字失败：%s").format(e.message ?: ""))
        }
    }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("页面资源"), { Router.pop() }) {
            if (data?.text?.isNotBlank() == true) {
                QIconButton("share", {
                    shareText(App.ctx, data!!.text.take(120000))
                }, tint = c.sub)
            }
            QIconButton("refresh", { load() }, tint = c.sub)
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                QText(L("正在读取页面资源…"), color = c.sub)
            }
            data == null -> EmptyView(L("没有读取到页面资源，页面可能还未加载完成"), icon = "search")
            else -> {
                val d = data!!
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            QText(d.title.ifBlank { L("未命名页面") }, fontWeight = FontWeight.Medium, maxLines = 2)
                            QText(PageResources.shortUrl(d.url), color = c.sub, fontSize = 11.sp, maxLines = 1)
                        }
                        QText(
                            L("图片 %d · 链接 %d · 视频 %d · 音频 %d")
                                .format(d.images.size, d.links.size, d.videos.size, d.audios.size),
                            color = c.sub, fontSize = 11.sp, maxLines = 1,
                        )
                    }
                    QTextField(
                        query,
                        { query = it },
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        placeholder = L("搜索名称、地址或说明"),
                        leadingIcon = "search",
                    )
                    val needle = query.trim().lowercase()
                    fun hit(item: PageResources.Item): Boolean {
                        if (needle.isBlank()) return true
                        return (item.name + " " + item.text + " " + item.url).lowercase().contains(needle)
                    }
                    val images = d.images.filter(::hit)
                    val links = d.links.filter(::hit)
                    val videos = d.videos.filter(::hit)
                    val audios = d.audios.filter(::hit)
                    Segmented(
                        listOf(
                            L("图片 %d").format(d.images.size),
                            L("链接 %d").format(d.links.size),
                            L("视频 %d").format(d.videos.size),
                            L("音频 %d").format(d.audios.size),
                            L("文字"),
                        ),
                        tab,
                        { tab = it },
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.weight(1f)) {
                        when (tab) {
                            0 -> ImageList(d, images)
                            1 -> LinkList(d, links)
                            2 -> MediaList(d, videos, "video", true)
                            3 -> MediaList(d, audios, "volume", false)
                            else -> TextPanel(d, query.trim())
                        }
                    }
                    Divider()
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QButton(L("复制全部"), { copyAll() }, Modifier.weight(1f), style = BtnStyle.Outline)
                        QButton(
                            if (tab == 4) L("导出 TXT") else L("下载前 20 个"),
                            {
                                if (tab == 4) exportText() else pendingBatch = true
                            },
                            Modifier.weight(1f),
                            style = BtnStyle.Primary,
                        )
                    }
                }
            }
        }
    }

    if (pendingBatch) {
        QDialog(
            onDismiss = { pendingBatch = false },
            title = L("下载页面资源"),
            buttons = {
                QButton(L("取消"), { pendingBatch = false }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("开始下载"), { pendingBatch = false; batchDownload() }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            QText(
                L("将下载当前分类里最多 20 个可直链的资源，保存到下载目录；blob/data 资源只能复制地址。"),
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun ImageList(d: PageResources.Data, list: List<PageResources.Item>) {
    val c = colors()
    if (list.isEmpty()) {
        EmptyView(L("没有匹配的图片；可以清空搜索或重新读取"), icon = "image")
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        items(list, key = { it.url }) { item ->
            SettingGroup {
                Row(
                    Modifier.fillMaxWidth().tap {
                        if (PageResources.downloadable(item.url)) {
                            val gallery = list.map { it.url }.filter { PageResources.downloadable(it) }
                            ImageViewer.openGallery(gallery, d.url, gallery.indexOf(item.url).coerceAtLeast(0))
                        } else Toasts.show(L("内嵌图片不能单独预览，可复制地址"))
                    }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ResourceThumb(item.cover.ifBlank { item.url }, d.url, 52.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        QText(item.name.ifBlank { item.text.ifBlank { PageResources.shortUrl(item.url) } }, maxLines = 2, fontSize = 14.sp)
                        QText(
                            listOf(item.extra, item.text.takeIf { it.isNotBlank() && it != item.name } ?: "", PageResources.shortUrl(item.url))
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            color = c.sub, fontSize = 11.sp, maxLines = 1,
                        )
                    }
                    QIconButton("copy", {
                        copyToClipboard(App.ctx, item.url)
                        Toasts.show(L("已复制图片链接"))
                    }, size = 34.dp, iconSize = 18.dp)
                    QIconButton("download", {
                        if (PageResources.downloadable(item.url)) Downloads.saveImage(item.url, Http.ua(), d.url)
                        else Toasts.show(L("这个地址不能直接下载"))
                    }, size = 34.dp, iconSize = 18.dp)
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun LinkList(d: PageResources.Data, list: List<PageResources.Item>) {
    val c = colors()
    if (list.isEmpty()) {
        EmptyView(L("没有匹配的链接；可以清空搜索或重新读取"), icon = "link")
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        items(list, key = { it.url }) { item ->
            SettingGroup {
                Row(
                    Modifier.fillMaxWidth().tap {
                        Router.push("resource_link", mapOf("url" to item.url, "title" to item.name))
                    }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SiteIcon(item.url, 30.dp, radius = 8.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        QText(item.name.ifBlank { item.text.ifBlank { PageResources.shortUrl(item.url) } }, maxLines = 2, fontSize = 14.sp)
                        QText(item.url, color = c.sub, fontSize = 11.sp, maxLines = 1)
                    }
                    QIconButton("copy", {
                        copyToClipboard(App.ctx, item.url)
                        Toasts.show(L("已复制链接"))
                    }, size = 34.dp, iconSize = 18.dp)
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun MediaList(d: PageResources.Data, itemsList: List<PageResources.Item>, icon: String, video: Boolean) {
    val c = colors()
    if (itemsList.isEmpty()) {
        EmptyView(L("没有匹配的媒体资源；可以清空搜索或重新读取"), icon = icon)
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        items(itemsList, key = { it.url }) { item ->
            SettingGroup {
                fun play() {
                    if (PageResources.downloadable(item.url)) {
                        Router.push("media_viewer", mapOf(
                            "url" to item.url,
                            "name" to item.name.ifBlank { PageResources.mediaLabel(item) },
                            "video" to if (video) "1" else "0",
                            "referer" to d.url,
                            "cover" to item.cover,
                        ))
                    } else {
                        Toasts.show(L("blob/data 地址只能在原页面内播放"))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().tap { play() }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.cover.isNotBlank()) {
                        ResourceThumb(item.cover, d.url, 52.dp, fallbackIcon = icon)
                    } else {
                        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                            Icon(icon, tint = c.primary, size = 26.dp)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        QText(item.name.ifBlank { PageResources.mediaLabel(item) }, maxLines = 2, fontSize = 14.sp)
                        QText(item.url, color = c.sub, fontSize = 11.sp, maxLines = 1)
                    }
                    QIconButton("copy", {
                        copyToClipboard(App.ctx, item.url)
                        Toasts.show(L("已复制地址"))
                    }, size = 34.dp, iconSize = 18.dp)
                    QIconButton("download", {
                        if (PageResources.downloadable(item.url) && !item.url.contains(".m3u8", true)) {
                            Downloads.submit(
                                item.url, Http.ua(), null, Downloads.mediaMime(item.url),
                                d.url, skipConfirm = true,
                            )
                        } else if (item.url.contains(".m3u8", true)) {
                            Toasts.show(L("HLS 播放列表不能直接下载，可复制地址用播放器打开"))
                        } else Toasts.show(L("这个地址不能直接下载"))
                    }, size = 34.dp, iconSize = 18.dp)
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun TextPanel(d: PageResources.Data, needle: String) {
    val c = colors()
    if (d.text.isBlank()) {
        EmptyView(L("这个页面没有提取到文字"), icon = "file_text")
        return
    }
    val preview = d.text.take(60000)
    val matchCount = if (needle.isBlank()) 0 else run {
        var n = 0
        var at = 0
        while (true) {
            val i = d.text.indexOf(needle, at, ignoreCase = true)
            if (i < 0) break
            n++
            at = i + needle.length.coerceAtLeast(1)
        }
        n
    }
    val highlighted = remember(preview, needle) {
        if (needle.isBlank()) AnnotatedString(preview) else buildAnnotatedString {
            var at = 0
            while (at < preview.length) {
                val i = preview.indexOf(needle, at, ignoreCase = true)
                if (i < 0) {
                    append(preview.substring(at))
                    break
                }
                append(preview.substring(at, i))
                withStyle(SpanStyle(background = Color(0xFFFFD54F), color = Color(0xFF17202A))) {
                    append(preview.substring(i, i + needle.length))
                }
                at = i + needle.length
            }
        }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        QText(d.title.ifBlank { L("网页文字") }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        QText(
            L("%d 个字符").format(d.text.length) + if (d.text.length > 60000) L("（预览前 6 万字，复制和导出仍为全文）") else "",
            color = c.sub, fontSize = 11.sp,
        )
        if (needle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            QText(L("搜索“%s”匹配 %d 处").format(needle, matchCount), color = c.primary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Divider()
        Spacer(Modifier.height(12.dp))
        SelectionContainer {
            QText(highlighted, fontSize = 14.sp)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 页面资源页的生命周期状态：Router 返回时组合会被移除，分类不能只放在 remember 里。 */
private object ResourceViewState {
    val selected = mutableMapOf<Int, Int>()
}

private fun safeName(raw: String): String {
    val invalid = "\\/:*?\"<>|\r\n"
    val name = raw.filterNot { it in invalid }.trim().take(40)
    return name.ifBlank { "网页文字" }
}
