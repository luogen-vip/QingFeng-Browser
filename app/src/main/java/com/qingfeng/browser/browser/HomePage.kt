package com.qingfeng.browser.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.DeviceRegion
import com.qingfeng.browser.core.QuickSites
import com.qingfeng.browser.core.RegionPresets
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.features.bookmarks.Bookmarks
import com.qingfeng.browser.features.profile.Avatar
import com.qingfeng.browser.ui.AppIcon
import com.qingfeng.browser.ui.glassSurface
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.ChoiceDialog
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap

/** 搜索历史（纯本地） */
object SearchHistory {
    fun all(limit: Int = 20): List<String> {
        val out = ArrayList<String>()
        try {
            App.db.q("SELECT term FROM search_history ORDER BY time DESC LIMIT $limit").use { c ->
                while (c.moveToNext()) out.add(c.getString(0))
            }
        } catch (_: Exception) { }
        return out
    }

    fun add(term: String) {
        if (term.isBlank()) return
        try {
            App.db.insert("search_history", android.content.ContentValues().apply {
                put("term", term.trim()); put("time", System.currentTimeMillis())
            }, "REPLACE")
        } catch (_: Exception) { }
    }

    fun clear() { try { App.db.delete("search_history", "1=1") } catch (_: Exception) { } }
}

@Composable
fun HomePage(tab: Tab, onSearch: () -> Unit, onOpen: (String) -> Unit) {
    val settings by App.settings.collectAsState()
    val c = colors()
    val festival by com.qingfeng.browser.festival.FestivalState.active.collectAsState()
    val bookmarksVersion by Bookmarks.changed.collectAsState()
    var historyVersion by remember { mutableIntStateOf(0) }
    val history = remember(tab.id, historyVersion) { SearchHistory.all(10) }
    var editing by rememberSaveable("home-edit") { mutableStateOf(false) }
    var addDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<com.qingfeng.browser.core.QuickSite?>(null) }
    var actionSite by remember { mutableStateOf<com.qingfeng.browser.core.QuickSite?>(null) }
    var editSite by remember { mutableStateOf<com.qingfeng.browser.core.QuickSite?>(null) }
    // 手动选择的地区必须立即生效，不能继续沿用 DeviceRegion 的旧缓存。
    val regionCountry = remember(settings.regionCode) {
        DeviceRegion.reset()
        if (settings.regionCode == "auto" || settings.regionCode.isBlank()) DeviceRegion.country()
        else settings.regionCode.uppercase()
    }
    val sites = if (settings.quickSitesCustomized) settings.quickSites
        else remember(regionCountry) { QuickSites.base(settings) }

    // 编辑快捷网站时，系统返回应该先退出编辑态，而不是直接退出应用。
    BackHandler(enabled = editing) { editing = false }

    val name = settings.profileName.ifBlank { L("朋友") }
    var hour by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        }
    }
    val timeGreeting = when (hour) {
        in 5..10 -> L("早上好")
        in 11..12 -> L("中午好")
        in 13..17 -> L("下午好")
        in 18..22 -> L("晚上好")
        else -> L("夜深了")
    }
    val greeting = festival?.greeting() ?: timeGreeting

    Box(Modifier.fillMaxSize()) {
        com.qingfeng.browser.festival.FestivalBackdrop()
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        // 个人问候：头像、昵称与时间问候都来自本地设置，修改后立即生效。
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).tap { Router.push("profile") }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(name, settings.profileAvatar, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                QText(greeting + (if (java.util.Locale.getDefault().language.startsWith("zh")) "，" else ", ") + name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                QText(
                    if (festival != null) timeGreeting + " · " + festival!!.name() else L("干净、快速的浏览体验"),
                    color = c.sub, fontSize = 12.sp, maxLines = 1,
                )
            }
            Icon("chevron_right", tint = c.sub, size = 18.dp)
        }
        if (tab.incognito) {
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (c.isDark) androidx.compose.ui.graphics.Color(0xFF2A2440) else androidx.compose.ui.graphics.Color(0xFFEDE9FE))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon("incognito", tint = c.primary, size = 22.dp)
                Spacer(Modifier.width(10.dp))
                QText(L("无痕模式：不会保存历史记录、搜索记录与表单数据"), fontSize = 13.sp, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(22.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(92.dp).glassSurface(c, 46.dp, 22.dp),
                    contentAlignment = Alignment.Center,
                ) { AppIcon(size = 64.dp) }
                Spacer(Modifier.height(12.dp))
                QText(L("青枫浏览器"), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        val searchTopSpace = when (settings.homeSearchBoxPosition) {
            "center" -> 54.dp
            "bottom" -> 110.dp
            else -> 22.dp
        }
        Spacer(Modifier.height(searchTopSpace))

        // 搜索框
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .glassSurface(c, 26.dp, if (c.isDark) 12.dp else 18.dp)
                .tap { onSearch() }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QText(settings.engine().displayName(), fontSize = 14.sp, color = c.text)
            Icon("expand_more", tint = c.sub, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(1.dp).height(18.dp).background(c.divider))
            Spacer(Modifier.width(10.dp))
            Icon("search", tint = c.sub, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            QText(L("搜索或输入网址"), color = c.sub, fontSize = 15.sp, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        if (festival != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card.copy(alpha = 0.92f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon("star", tint = c.primary, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                QText(festival!!.name(), color = c.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                QText(festival!!.festival.note(), color = c.sub, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
        }
        // 搜索历史
        if (history.isNotEmpty()) {
            FlowChips(history, onClear = { SearchHistory.clear(); historyVersion++ }) { term ->
                SearchHistory.add(term)
                onOpen(settings.engine().url.replace("{q}", android.net.Uri.encode(term)))
            }
            Spacer(Modifier.height(8.dp))
        }

        // 网页打包不是“只有打开网页才能用”的功能：首页也给出固定入口，
        // 用户可以直接输入网址开始打包，不必先随便打开一个页面再从菜单进入。
        Row(
            Modifier.fillMaxWidth()
                .glassSurface(c, 16.dp, if (c.isDark) 6.dp else 10.dp)
                .tap { Router.push("app_packer") }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(c.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) { Icon("apk", tint = c.primary, size = 20.dp) }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                QText(L("网页打包"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                QText(L("把网页或网址做成真正的 APK，本地生成、签名与预览"), color = c.sub, fontSize = 11.5.sp, maxLines = 2)
            }
            Spacer(Modifier.width(8.dp))
            QText(L("进入"), color = c.primary, fontSize = 12.sp)
            Icon("chevron_right", tint = c.primary, size = 15.dp)
        }
        Spacer(Modifier.height(10.dp))

        // 天气放在快捷网站之前，打开首页就能看到，而不是藏在页面最底部。
        if (settings.showWeather) {
            com.qingfeng.browser.features.weather.WeatherCard(onRefresh = { com.qingfeng.browser.features.weather.Weather.refresh() })
            Spacer(Modifier.height(10.dp))
        }

        if (settings.homepageMode == "grid") {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                QText(L("快捷网站"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                QText(if (editing) L("完成") else L("编辑"), color = c.primary, fontSize = 14.sp, modifier = Modifier.tap { editing = !editing })
            }
            val columns = 4
            val rows = sites.chunked(columns)
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { site ->
                        Column(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 3.dp, vertical = 5.dp)
                                .glassSurface(c, 18.dp, if (c.isDark) 10.dp else 14.dp)
                                .pointerInput(site.url) {
                                    detectTapGestures(
                                        onTap = { if (editing) actionSite = site else onOpen(site.url) },
                                        onLongPress = { actionSite = site },
                                    )
                                }
                                .padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box {
                                SiteIcon(site.url, 44.dp)
                                if (editing) {
                                    Box(
                                        Modifier.size(18.dp).clip(CircleShape).background(c.danger).align(Alignment.TopEnd),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon("close", tint = c.onPrimary, size = 12.dp, strokeWidth = 2.4.dp) }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            QText(RegionPresets.titleFor(site), fontSize = 12.sp, color = c.text, maxLines = 1, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
                        }
                    }
                    if (rows.last() == row && row.size < columns) {
                        Column(
                            Modifier
                                .weight(1f)
                                .padding(horizontal = 3.dp, vertical = 5.dp)
                                .glassSurface(c, 18.dp, if (c.isDark) 10.dp else 14.dp)
                                .tap { addDialog = true }
                                .padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(c.field, c.chip))),
                                contentAlignment = Alignment.Center,
                            ) { Icon("plus", tint = c.sub, size = 24.dp) }
                            Spacer(Modifier.height(6.dp))
                            QText(L("添加"), fontSize = 12.sp, color = c.sub, maxLines = 1, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
                        }
                    } else if (rows.last() == row) {
                        // 满行时另起一行放“添加”
                    }
                    repeat(columns - row.size - (if (rows.last() == row) 1 else 0).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (sites.size % columns == 0) {
                Row(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 3.dp, vertical = 5.dp)
                            .glassSurface(c, 18.dp, if (c.isDark) 10.dp else 14.dp)
                            .tap { addDialog = true }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(c.field, c.chip))), contentAlignment = Alignment.Center) {
                            Icon("plus", tint = c.sub, size = 24.dp)
                        }
                        Spacer(Modifier.height(6.dp))
                        QText(L("添加"), fontSize = 12.sp, color = c.sub)
                    }
                    repeat(columns - 1) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (editing) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QText(L("点按网站可编辑、复制、分享、排序或删除；“添加”可新增"), color = c.sub, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    QText(L("恢复地区推荐"), color = c.primary, fontSize = 12.sp, modifier = Modifier.tap { QuickSites.restoreRegional() })
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // RSS
        if (settings.rssEnabled) {
            com.qingfeng.browser.features.rss.RssEntry(onClick = { com.qingfeng.browser.core.Router.push("rss") })
            Spacer(Modifier.height(10.dp))
        }
        // 常用书签
        val bookmarks = remember(bookmarksVersion) { runCatching { Bookmarks.all().filter { it.url.isNotBlank() }.take(8) }.getOrDefault(emptyList()) }
        if (bookmarks.isNotEmpty() && !tab.incognito) {
            Card(contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                QText(L("书签"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                bookmarks.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { b ->
                            Column(
                                Modifier.weight(1f).padding(vertical = 6.dp).tap { onOpen(b.url) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                SiteIcon(b.url, 40.dp)
                                Spacer(Modifier.height(4.dp))
                                QText(b.title.ifBlank { b.url }, fontSize = 11.sp, maxLines = 1, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(80.dp))
    }
    }

    if (addDialog) {
        InputDialog(
            title = L("添加快捷网站"), initial = "https://", placeholder = L("输入网址"), hint = L("例如：https://www.example.com"),
            onConfirm = { url ->
                addDialog = false
                val u = url.trim()
                if (u.startsWith("http")) {
                    val title = com.qingfeng.browser.core.hostOf(u).removePrefix("www.")
                    if (!QuickSites.add(title, u)) com.qingfeng.browser.core.Toasts.show(L("该网站已在首页快捷网站"))
                }
            },
            onDismiss = { addDialog = false },
        )
    }
    deleteTarget?.let { site ->
        ConfirmDialog(
            title = L("删除快捷网站"), message = site.title + "\n" + site.url, danger = true, confirmText = L("删除"),
            onConfirm = {
                QuickSites.remove(site)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
        )
    }
    actionSite?.let { site ->
        ListMenu(
            items = listOf(
                MenuEntry("open_in_new", L("打开"), { actionSite = null; onOpen(site.url) }),
                MenuEntry("edit", L("编辑快捷网站"), { actionSite = null; editSite = site }),
                MenuEntry("copy", L("复制链接"), { actionSite = null; copyToClipboard(App.ctx, site.url, L("快捷网站链接")) }),
                MenuEntry("share", L("分享"), { actionSite = null; shareText(App.ctx, site.url) }),
                MenuEntry("arrow_up", L("上移"), { actionSite = null; QuickSites.move(site, -1) }),
                MenuEntry("arrow_down", L("下移"), { actionSite = null; QuickSites.move(site, 1) }),
                MenuEntry("trash", L("删除"), { actionSite = null; deleteTarget = site }, danger = true),
            ),
            onDismiss = { actionSite = null },
            title = RegionPresets.titleFor(site),
        )
    }
    editSite?.let { site ->
        QuickSiteEditDialog(site, onDismiss = { editSite = null }, onSave = { title, url ->
            if (QuickSites.update(site, title, url)) {
                editSite = null
                com.qingfeng.browser.core.Toasts.show(L("已更新快捷网站"))
            } else {
                com.qingfeng.browser.core.Toasts.show(L("请输入以 http 开头的网址"))
            }
        })
    }
}

@Composable
private fun QuickSiteEditDialog(
    site: com.qingfeng.browser.core.QuickSite,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var title by remember(site) { mutableStateOf(site.title) }
    var url by remember(site) { mutableStateOf(site.url) }
    val valid = url.trim().startsWith("http")
    QDialog(
        onDismiss = onDismiss,
        title = L("编辑快捷网站"),
        buttons = {
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(L("保存"), { onSave(title, url) }, Modifier.weight(1f), style = BtnStyle.Primary, enabled = valid)
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            SiteIcon(url, 56.dp, radius = 12.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                QText(L("名称"), color = colors().sub, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                QTextField(title, { title = it }, placeholder = L("快捷网站名称"))
            }
        }
        Spacer(Modifier.height(12.dp))
        QText(L("网址"), color = colors().sub, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        QTextField(url, { url = it }, placeholder = "https://example.com")
        if (!valid) {
            Spacer(Modifier.height(6.dp))
            QText(L("请输入以 http 开头的网址"), color = colors().danger, fontSize = 12.sp)
        }
    }
}

@Composable
fun FlowChips(items: List<String>, onClear: (() -> Unit)? = null, onClick: (String) -> Unit) {
    val c = colors()
    androidx.compose.foundation.layout.FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { item ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.chip)
                    .border(1.dp, c.stroke.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .tap { onClick(item) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon("clock", tint = c.sub, size = 13.dp)
                Spacer(Modifier.width(5.dp))
                QText(item, fontSize = 13.sp, maxLines = 1, modifier = Modifier.widthIn(max = 180.dp))
            }
        }
        if (onClear != null) {
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).tap { onClear() }.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon("trash", tint = c.primary, size = 14.dp)
                Spacer(Modifier.width(4.dp))
                QText(L("清除"), fontSize = 13.sp, color = c.primary)
            }
        }
    }
}
