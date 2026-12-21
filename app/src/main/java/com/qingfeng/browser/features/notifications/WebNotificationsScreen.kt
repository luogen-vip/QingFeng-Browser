package com.qingfeng.browser.features.notifications

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.browser.WebNotifier
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.theme.colors

/** 网页通知记录（route "web_notifications"） */
@Composable
fun WebNotificationsScreen() {
    BackHandler { Router.pop() }
    val list by WebNotifier.history.collectAsState()
    val c = colors()
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("网页通知"), { Router.pop() }) {
            if (list.isNotEmpty()) QIconButton("trash", { WebNotifier.clearHistory() })
        }
        if (list.isEmpty()) {
            EmptyView(L("暂无网页通知"))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { n ->
                    SettingRow(
                        title = n.title.ifBlank { n.host },
                        summary = n.body.ifBlank { fmtTime(n.time) },
                        onClick = {
                            if (n.url.isNotBlank()) {
                                Router.clear()
                                Tabs.openUrl(n.url)
                            }
                        },
                        trailing = { QText(fmtTime(n.time), color = c.sub, fontSize = 12.sp) },
                    )
                    Divider()
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}
