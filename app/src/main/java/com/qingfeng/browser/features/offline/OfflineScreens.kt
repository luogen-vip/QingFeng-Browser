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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.ui.ActionBar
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

/** 离线缓存列表：只列已保存的正文，可断网打开。 */
@Composable
fun OfflinePagesScreen() {
    val c = colors()
    var items by remember { mutableStateOf(OfflineArticles.all()) }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("离线缓存"), { Router.pop() }) {
            if (items.isNotEmpty()) QIconButton("trash", {
                OfflineArticles.clear()
                items = emptyList()
            }, tint = c.sub)
        }
        if (items.isEmpty()) {
            EmptyView(L("还没有离线文章，在网页“更多”里选择“离线保存正文”"), icon = "storage")
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                items(items, key = { it.id }) { item ->
                    SettingGroup {
                        Row(Modifier.fillMaxWidth().tap {
                            Router.push("offline_reader", mapOf("id" to item.id.toString()))
                        }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon("file_text", tint = c.primary, size = 24.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                QText(item.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2)
                                Spacer(Modifier.height(3.dp))
                                QText(item.url, color = c.sub, fontSize = 11.sp, maxLines = 1)
                                QText(fmtTime(item.time) + " · " + L("%d 段").format(item.paragraphs.size), color = c.sub, fontSize = 11.sp)
                            }
                            QIconButton("trash", {
                                OfflineArticles.remove(item.id)
                                items = OfflineArticles.all()
                            }, size = 34.dp, iconSize = 18.dp)
                        }
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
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
