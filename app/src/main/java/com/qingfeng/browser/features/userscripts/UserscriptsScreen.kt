package com.qingfeng.browser.features.userscripts

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.launch

/** 用户脚本列表页 */
@Composable
fun UserscriptsScreen(args: Map<String, String>) {
    val c = colors()
    val ctx = LocalContext.current
    val list by Userscripts.installed.collectAsState()
    var deleteTarget by remember { mutableStateOf<UserScript?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        AppScope.launch {
            val r = kotlin.runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { ins ->
                    val bytes = ins.readBytes()
                    if (bytes.size > 4_000_000) throw IllegalStateException(L("文件过大"))
                    String(bytes, Charsets.UTF_8)
                } ?: throw IllegalStateException(L("无法读取文件"))
            }
            val res = r.fold(
                onSuccess = { Userscripts.add(it) },
                onFailure = { Result.failure(it) },
            )
            res.fold(
                onSuccess = { Toasts.show(L("已安装脚本")) },
                onFailure = { Toasts.show(L("安装失败：") + (it.message ?: "")) },
            )
        }
    }

    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("用户脚本"), onBack = { Router.pop() }) {
            QIconButton("import", { picker.launch(arrayOf("*/*")) })
            QIconButton("plus", { Router.push("userscript_edit", mapOf("id" to "0")) })
        }
        if (list.isEmpty()) {
            EmptyView(L("还没有用户脚本，点击右上角 + 粘贴脚本，或导入 .user.js 文件"))
            Column(Modifier.padding(horizontal = 24.dp)) {
                QButton(L("新建脚本"), { Router.push("userscript_edit", mapOf("id" to "0")) }, Modifier.fillMaxWidth(), style = BtnStyle.Primary)
                Spacer(Modifier.height(10.dp))
                QButton(L("从文件导入"), { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), icon = "import")
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { s ->
                    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                QText(s.name, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, maxLines = 1)
                                if (s.description.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    QText(s.description, color = c.sub, fontSize = 12.sp, maxLines = 2)
                                }
                                Spacer(Modifier.height(4.dp))
                                val where = if (s.runAt == "start") L("页面开始加载时") else L("页面加载完成时")
                                QText(
                                    "v${s.version.ifBlank { "-" }} · " + String.format(L("匹配 %d 条规则"), s.matches.size + s.includes.size) + " · " + where,
                                    color = c.sub, fontSize = 12.sp, maxLines = 2,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            com.qingfeng.browser.ui.QSwitch(s.enabled, { Userscripts.setEnabled(s.id, it) })
                        }
                        Row {
                            QButton(L("编辑"), { Router.push("userscript_edit", mapOf("id" to s.id.toString())) }, height = 34.dp, fontSize = 13.sp)
                            Spacer(Modifier.width(10.dp))
                            QButton(L("删除"), { deleteTarget = s }, height = 34.dp, fontSize = 13.sp, style = BtnStyle.Danger)
                        }
                    }
                }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        QText(
                            L("兼容 Tampermonkey / Greasemonkey 的基本写法。支持：@name @namespace @version @description @author @homepageURL @icon @match @include @exclude @run-at @grant @require；GM_setValue / GM_getValue / GM_deleteValue / GM_listValues / GM_addStyle / GM_openInTab / GM_setClipboard / GM_notification / GM_addValueChangeListener / GM_removeValueChangeListener / GM_registerMenuCommand / GM_xmlhttpRequest 与 unsafeWindow。脚本仅在本地运行，@require 地址首次使用需要联网。"),
                            color = c.sub, fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        QButton(L("从文件导入"), { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), icon = "import")
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    deleteTarget?.let { s ->
        ConfirmDialog(
            title = L("删除脚本"),
            message = String.format(L("确定删除“%s”吗？"), s.name),
            onConfirm = { Userscripts.remove(s.id); deleteTarget = null },
            onDismiss = { deleteTarget = null },
            danger = true,
        )
    }
}
