package com.qingfeng.browser.features.userscripts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.theme.colors

/** 用户脚本编辑器；args[id] 为 0 表示新建 */
@Composable
fun UserscriptEditScreen(args: Map<String, String>) {
    val c = colors()
    val id = (args["id"] ?: "0").toLongOrNull() ?: 0L
    val list by Userscripts.installed.collectAsState()
    val existing = list.firstOrNull { it.id == id }
    var text by remember(id) { mutableStateOf(existing?.source ?: UserScriptGm.TEMPLATE) }
    var error by remember { mutableStateOf<String?>(null) }
    val meta = remember(text) { Userscripts.parse(text) }

    LaunchedEffect(id, list.isNotEmpty()) {
        if (text == UserScriptGm.TEMPLATE && existing != null) text = existing.source
    }
    BackHandler { Router.pop() }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("编辑脚本"), onBack = { Router.pop() }) {
            com.qingfeng.browser.ui.QIconButton("check", {
                val r = if (id == 0L) Userscripts.add(text) else Userscripts.update(id, text)
                r.fold(
                    onSuccess = {
                        Toasts.show(if (id == 0L) L("已安装脚本") else L("已保存脚本"))
                        Router.pop()
                    },
                    onFailure = { error = it.message ?: L("保存失败") },
                )
            })
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Card(Modifier.fillMaxWidth().padding(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                if (meta == null) {
                    QText(L("未识别到有效的脚本头：需要 // ==UserScript== 与 // ==/UserScript== 之间包含 @name 以及 @match 或 @include。"), color = c.warn, fontSize = 12.sp)
                } else {
                    QText(meta.name, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    val where = if (meta.runAt == "start") L("页面开始加载时") else L("页面加载完成时")
                    QText(
                        "v${meta.version.ifBlank { "-" }} · " + String.format(L("匹配 %d 条规则"), meta.matches.size + meta.includes.size) + " · " + where,
                        color = c.sub, fontSize = 12.sp,
                    )
                    if (meta.description.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        QText(meta.description, color = c.sub, fontSize = 12.sp)
                    }
                    if (meta.requires.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        QText(L("依赖 %d 个外部脚本").format(meta.requires.size), color = c.sub, fontSize = 12.sp)
                    }
                }
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    QText(error!!, color = c.danger, fontSize = 12.sp)
                }
            }
            QTextField(
                text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                singleLine = false, maxLines = Int.MAX_VALUE, fontSize = 12.sp,
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.padding(horizontal = 12.dp)) {
                QButton(L("取消"), { Router.pop() }, Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                QButton(L("保存"), {
                    val r = if (id == 0L) Userscripts.add(text) else Userscripts.update(id, text)
                    r.fold(
                        onSuccess = {
                            Toasts.show(if (id == 0L) L("已安装脚本") else L("已保存脚本"))
                            Router.pop()
                        },
                        onFailure = { error = it.message ?: L("保存失败") },
                    )
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
