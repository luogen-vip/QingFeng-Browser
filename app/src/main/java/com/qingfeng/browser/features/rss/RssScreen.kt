package com.qingfeng.browser.features.rss

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.rememberPullRefreshState
import com.qingfeng.browser.ui.PullRefreshBox
import kotlinx.coroutines.launch

/** 首页入口卡片 */
@Composable
fun RssEntry(onClick: () -> Unit) {
    val c = colors()
    val sources by Rss.sources.collectAsState()
    val items by Rss.items.collectAsState()
    val titles = remember(items) { Rss.merged().take(3).map { it.title } }
    Card(Modifier.fillMaxWidth(), onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.qingfeng.browser.ui.Icon("rss", tint = c.primary, size = 20.dp)
            Spacer(Modifier.width(8.dp))
            QText(L("RSS 订阅"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            com.qingfeng.browser.ui.Icon("chevron_right", tint = c.sub, size = 16.dp)
        }
        Spacer(Modifier.height(8.dp))
        if (sources.isEmpty()) {
            QText(L("添加订阅源"), color = c.sub, fontSize = 13.sp)
        } else if (titles.isEmpty()) {
            QText(String.format(L("已订阅 %d 个源，点击刷新"), sources.size), color = c.sub, fontSize = 13.sp)
        } else {
            titles.forEach { t ->
                QText(t, color = c.sub, fontSize = 13.sp, maxLines = 1)
                Spacer(Modifier.height(3.dp))
            }
        }
    }
}

/** RSS 管理与阅读页 */
@Composable
fun RssScreen(args: Map<String, String>) {
    val c = colors()
    val sources by Rss.sources.collectAsState()
    val itemsMap by Rss.items.collectAsState()
    val errors by Rss.errors.collectAsState()
    val refreshing by Rss.refreshing.collectAsState()
    val merged = remember(itemsMap) { Rss.merged() }
    var showAdd by remember { mutableStateOf(false) }
    var addBusy by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<RssSource?>(null) }
    var renameTarget by remember { mutableStateOf<RssSource?>(null) }

    LaunchedEffect(Unit) { Rss.refreshAll() }
    BackHandler { Router.pop() }

    fun open(link: String) {
        if (link.isBlank()) return
        Router.clear()
        Tabs.openUrl(link, newTab = true)
    }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("RSS 订阅"), onBack = { Router.pop() }) {
            QIconButton("refresh", { AppScope.launch { Rss.refreshAll() } })
            QIconButton("plus", { showAdd = true })
        }

        val pr = rememberPullRefreshState()
        PullRefreshBox(state = pr, enabled = true, onRefresh = {
            AppScope.launch {
                try { Rss.refreshAll() } finally { pr.refreshing = false }
            }
        }) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                if (sources.isEmpty()) {
                    EmptyView(L("还没有订阅源，点击右上角 + 添加"))
                } else {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        QText(
                            if (refreshing) L("正在刷新…") else String.format(L("共 %d 个订阅源，%d 篇文章"), sources.size, merged.size),
                            color = c.sub, fontSize = 12.sp,
                        )
                    }
                }
            }
            if (sources.isNotEmpty()) {
                items(sources, key = { it.id }) { s ->
                    val n = itemsMap[s.id]?.size ?: 0
                    SettingRow(
                        title = s.title,
                        summary = errors[s.id]?.let { errorText(it) } ?: s.url,
                        onClick = { open(s.url) },
                        trailing = {
                            QText(n.toString(), color = c.sub, fontSize = 13.sp)
                            QIconButton("edit", { renameTarget = s }, size = 36.dp, iconSize = 18.dp)
                            QIconButton("trash", { deleteTarget = s }, size = 36.dp, iconSize = 18.dp, tint = c.danger)
                        },
                    )
                }
            }
            items(merged, key = { "${it.sourceId}:${it.link}:${it.time}" }) { it ->
                val src = sources.firstOrNull { s -> s.id == it.sourceId }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp)).background(c.card)
                        .tap { open(it.link) }
                        .padding(14.dp),
                ) {
                    QText(it.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                    if (it.description.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        QText(it.description, color = c.sub, fontSize = 13.sp, maxLines = 2)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QText(src?.title ?: "", color = c.primary, fontSize = 12.sp, maxLines = 1)
                        Spacer(Modifier.width(8.dp))
                        if (it.time > 0) QText(fmtTime(it.time), color = c.sub, fontSize = 12.sp)
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
        }

    }

    if (showAdd) {
        InputDialog(
            title = L("添加订阅源"),
            initial = "",
            onConfirm = { url ->
                showAdd = false
                addBusy = true
                AppScope.launch {
                    val err = Rss.add("", url)
                    addBusy = false
                    if (err == null) {
                        Toasts.show(L("已添加订阅源"))
                        Rss.refreshAll()
                    } else {
                        Toasts.show(errorText(err))
                    }
                }
            },
            onDismiss = { showAdd = false },
            placeholder = L("RSS / Atom 地址或网站地址"),
            hint = L("填写网站首页地址时会自动查找订阅链接；名称在首次读取后自动填写。"),
        )
    }
    if (addBusy) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(c.card).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Loading()
                Spacer(Modifier.width(10.dp))
                QText(L("正在读取…"), fontSize = 14.sp)
            }
        }
    }
    renameTarget?.let { s ->
        InputDialog(
            title = L("重命名订阅源"),
            initial = s.title,
            onConfirm = { renameTarget = null; Rss.rename(s.id, it) },
            onDismiss = { renameTarget = null },
        )
    }
    deleteTarget?.let { s ->
        ConfirmDialog(
            title = L("移除订阅源"),
            message = String.format(L("确定移除“%s”吗？"), s.title),
            onConfirm = { deleteTarget = null; Rss.remove(s.url) },
            onDismiss = { deleteTarget = null },
            danger = true,
        )
    }
}

internal fun errorText(code: String): String = when (code) {
    "url" -> L("请输入 http:// 或 https:// 开头的地址")
    "network" -> L("无法连接到该地址，或网页中没有找到订阅链接")
    "parse" -> L("内容不是有效的 RSS / Atom 订阅")
    "empty" -> L("订阅源中没有文章")
    "db" -> L("保存失败")
    else -> L("读取失败")
}
