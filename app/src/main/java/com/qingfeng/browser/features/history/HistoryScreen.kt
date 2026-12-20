package com.qingfeng.browser.features.history

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.*
import com.qingfeng.browser.features.profile.ModulePage
import com.qingfeng.browser.ui.*
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object HistoryModule {
    fun init(ctx: Context) {
        Router.register("history") { HistoryScreen() }
    }
}

private fun open(url: String, newTab: Boolean) {
    if (url.isBlank()) return
    Tabs.openUrl(url, newTab = newTab)
    Router.clear()
}

@Composable
fun HistoryScreen() {
    val ctx = LocalContext.current
    val version by History.changed.collectAsState()
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf<List<Pair<String, List<HistoryItem>>>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var menuFor by remember { mutableStateOf<HistoryItem?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmDay by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(version, query) {
        loading = true
        val q = query.trim()
        val loaded = withContext(Dispatchers.IO) {
            val items = if (q.isEmpty()) History.all() else History.search(q)
            items to History.group(items)
        }
        total = loaded.first.size
        groups = loaded.second
        loading = false
    }

    ModulePage(
        title = if (searching) "" else L("历史记录"),
        underBar = if (searching) ({
            Row(
                Modifier.fillMaxWidth().background(colors().bar).padding(start = 12.dp, end = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QTextField(
                    query, { query = it }, Modifier.weight(1f), placeholder = L("搜索历史记录"),
                    leadingIcon = "search",
                    onDone = { },
                    trailing = if (query.isNotEmpty()) ({ QIconButton("clear", { query = "" }, size = 32.dp, iconSize = 16.dp) }) else null,
                )
                QIconButton("close", { searching = false; query = "" }, size = 36.dp, iconSize = 20.dp)
            }
        }) else null,
        actions = {
            QIconButton("search", { searching = true })
            if (!searching) QIconButton("trash", { if (total > 0) confirmClear = true else Toasts.show(L("没有历史记录")) })
        },
    ) {
        if (!loading && groups.isEmpty()) {
            item { EmptyView(if (query.isBlank()) L("还没有历史记录") else L("没有匹配的结果"), icon = "history") }
        }
        for ((day, items) in groups) {
            item(key = "h_$day") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QText(day, Modifier.weight(1f), color = colors().sub, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    QText(String.format(L("共 %d 条"), items.size), color = colors().sub, fontSize = 12.sp)
                    QIconButton("trash", { confirmDay = day }, size = 34.dp, iconSize = 18.dp)
                }
            }
            item(key = "c_$day") {
                Card(Modifier.padding(horizontal = 12.dp), contentPadding = PaddingValues(0.dp)) {
                    items.forEachIndexed { i, h ->
                        HistoryRow(h, h.time) { menuFor = h }
                        if (i < items.lastIndex) Divider(indent = 14.dp)
                    }
                }
            }
        }
        if (loading) item { Box(Modifier.fillMaxWidth().padding(30.dp), contentAlignment = Alignment.Center) { Loading() } }
        item { Spacer(Modifier.height(30.dp)) }
    }

    menuFor?.let { h ->
        val title = h.title.ifBlank { h.url }
        ListMenu(
            title = title,
            onDismiss = { menuFor = null },
            items = listOf(
                MenuEntry("open_in_new", L("在新标签页打开"), { open(h.url, true) }),
                MenuEntry("copy", L("复制链接"), { copyToClipboard(ctx, h.url); }),
                MenuEntry("bookmark", L("加入书签"), { addBookmark(ctx, h.url, h.title) }),
                MenuEntry("trash", L("删除这条记录"), { History.deleteId(h.id); Toasts.show(L("已删除")) }, danger = true),
            ),
        )
    }

    if (confirmClear) {
        ConfirmDialog(
            title = L("清空历史记录"),
            message = String.format(L("将删除全部 %d 条历史记录，此操作无法撤销。"), total),
            confirmText = L("清空"),
            danger = true,
            onConfirm = { History.clearAll(); confirmClear = false; Toasts.show(L("已清空")) },
            onDismiss = { confirmClear = false },
        )
    }
    confirmDay?.let { day ->
        val n = groups.firstOrNull { it.first == day }?.second?.size ?: 0
        ConfirmDialog(
            title = L("删除这一天"),
            message = String.format(L("将删除“%s”的 %d 条历史记录。"), day, n),
            confirmText = L("删除"),
            danger = true,
            onConfirm = {
                groups.firstOrNull { it.first == day }?.second?.firstOrNull()?.let { History.deleteBetween(History.dayStart(it.time), History.dayStart(it.time) + History.DAY_MS) }
                confirmDay = null
                Toasts.show(L("已删除"))
            },
            onDismiss = { confirmDay = null },
        )
    }
}

private fun addBookmark(ctx: Context, url: String, title: String) {
    if (com.qingfeng.browser.features.bookmarks.Bookmarks.isBookmarked(url)) {
        Toasts.show(L("已在书签中"))
        return
    }
    com.qingfeng.browser.features.bookmarks.Bookmarks.add(url, title.ifBlank { url })
    Toasts.show(L("已加入书签"))
}

@Composable
private fun HistoryRow(h: HistoryItem, timeMs: Long, onMore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tap { open(h.url, false) }.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(colors().field),
            contentAlignment = Alignment.Center,
        ) {
            com.qingfeng.browser.browser.SiteIcon(h.url, 20.dp, radius = 5.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            QText(h.title.ifBlank { h.url }, fontSize = 15.sp, maxLines = 1)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                QText(siteName(h.url).ifBlank { h.url }, Modifier.weight(1f, fill = false), color = colors().sub, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                QText(timeOfDay(timeMs), color = colors().sub, fontSize = 12.sp, maxLines = 1)
            }
        }
        QIconButton("more", onMore, size = 36.dp, iconSize = 18.dp)
    }
}

private fun timeOfDay(ms: Long): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    return String.format(java.util.Locale.getDefault(), "%02d:%02d", cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
}
