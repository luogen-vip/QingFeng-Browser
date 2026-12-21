package com.qingfeng.browser.features.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.LanguagePack
import com.qingfeng.browser.core.LanguagePackStore
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Strings
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun displayName(ctx: Context, uri: Uri): String {
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0).orEmpty()
        }
    }
    return uri.lastPathSegment.orEmpty()
}

/** 语言包管理（route "language_packs"）。 */
@Composable
fun LanguagePacksScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val packs = remember(version) { LanguagePackStore.list() }
    var busy by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LanguagePack?>(null) }
    var deleteTarget by remember { mutableStateOf<LanguagePack?>(null) }
    var exportTarget by remember { mutableStateOf<Pair<LanguagePack, Boolean>?>(null) }
    var exportDialog by remember { mutableStateOf<LanguagePack?>(null) }
    BackHandler { Router.pop() }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val target = exportTarget
        exportTarget = null
        if (uri != null && target != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(LanguagePackStore.export(target.first, target.second).toByteArray(Charsets.UTF_8))
                        }
                    }.isSuccess
                }
                Toasts.show(if (ok) L("已导出语言包") else L("导出失败"))
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(ctx, uri).substringBeforeLast('.')
                    val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalArgumentException(L("无法读取文件"))
                    LanguagePackStore.parse(bytes ?: ByteArray(0), name.ifBlank { "Language pack" })
                }
            }
            busy = false
            result.onSuccess { preview ->
                val pack = LanguagePackStore.create(preview)
                com.qingfeng.browser.core.LanguageSwitch.activatePack(pack.id)
                version++
                Toasts.show(String.format(L("已导入并启用：覆盖 %1\$d/%2\$d 条界面文字"), preview.covered, preview.total))
            }.onFailure { e ->
                Toasts.show(e.message ?: L("导入失败"))
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("自定义语言包"), { Router.pop() }) {
            QIconButton("plus", {
                if (!busy) importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                SettingGroup(
                    title = L("用任意语言覆盖界面文字"),
                    footer = L("支持 JSON 语言包（name、language、entries），也可直接使用原文到译文的平面 JSON。导入后立即生效，无需重启。"),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        QButton(if (busy) L("正在读取…") else L("导入语言包"), {
                            if (!busy) importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Primary)
                    }
                    Divider()
                    QText(
                        String.format(L("当前界面可替换文字共 %d 条；未覆盖的会自动回退到中文或英文。"), Strings.catalog.size),
                        color = colors().sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    Divider()
                    QText(
                        L("桌面应用名称目前支持中文和英文；其他语言包在桌面上显示 QingFeng Browser。"),
                        color = colors().sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                if (packs.isEmpty()) {
                    EmptyView(L("还没有导入语言包"))
                }
            }
            items(packs, key = { it.id }) { p ->
                LanguagePackRow(
                    pack = p,
                    active = Strings.activePackId == p.id,
                    onActivate = {
                        if (Strings.activePackId == p.id) com.qingfeng.browser.core.LanguageSwitch.activatePack(null) else com.qingfeng.browser.core.LanguageSwitch.activatePack(p.id)
                        version++
                    },
                    onOpen = { Router.push("language_pack_detail", mapOf("id" to p.id)) },
                    onRename = { renameTarget = p },
                    onDelete = { deleteTarget = p },
                    onExport = { exportDialog = p },
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    renameTarget?.let { p ->
        InputDialog(
            title = L("语言包名称"), initial = p.name,
            onConfirm = { n ->
                LanguagePackStore.rename(p.id, n)
                if (Strings.activePackId == p.id) Strings.reloadPack()
                renameTarget = null
                version++
            },
            onDismiss = { renameTarget = null },
        )
    }
    deleteTarget?.let { p ->
        ConfirmDialog(
            title = L("删除语言包"), message = p.name,
            onConfirm = {
                val wasActive = Strings.activePackId == p.id
                LanguagePackStore.delete(p.id)
                if (wasActive) com.qingfeng.browser.core.LanguageSwitch.activatePack(null)
                deleteTarget = null
                version++
            },
            onDismiss = { deleteTarget = null }, danger = true, confirmText = L("删除"),
        )
    }
    exportDialog?.let { p ->
        QDialog(
            title = L("导出语言包"),
            onDismiss = { exportDialog = null },
            buttons = {
                QButton(L("取消"), { exportDialog = null }, Modifier.weight(1f), style = com.qingfeng.browser.ui.BtnStyle.Outline)
            },
        ) {
            QText(L("选择导出内容"), color = colors().sub, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            QButton(L("导出原始上传版本"), {
                exportDialog = null
                exportTarget = p to false
                exportLauncher.launch(LanguagePackStore.fileName(p))
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            QButton(L("导出编辑后的完整版本"), {
                exportDialog = null
                exportTarget = p to true
                exportLauncher.launch(LanguagePackStore.fileName(p))
            }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Primary)
        }
    }
}

@Composable
private fun LanguagePackRow(
    pack: LanguagePack,
    active: Boolean,
    onActivate: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
) {
    val c = colors()
    val covered = pack.entries.size.coerceAtMost(Strings.catalog.size)
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), onClick = onOpen, contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                QText(pack.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                QText(
                    (if (pack.language.isBlank()) L("自定义语言") else pack.language) + String.format(L(" · 覆盖 %1\$d/%2\$d 条"), covered, Strings.catalog.size),
                    color = c.sub, fontSize = 12.sp,
                )
                if (active) {
                    Spacer(Modifier.height(4.dp))
                    QText(L("正在使用"), color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                QIconButton("edit", onRename, iconSize = 18.dp)
                QIconButton("download", onExport, iconSize = 18.dp)
                QIconButton("trash", onDelete, iconSize = 18.dp, tint = c.danger)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row {
            QButton(if (active) L("停用") else L("启用"), onActivate, Modifier.weight(1f), height = 34.dp,
                style = if (active) com.qingfeng.browser.ui.BtnStyle.Outline else com.qingfeng.browser.ui.BtnStyle.Primary)
            Spacer(Modifier.width(8.dp))
            QButton(L("查看与编辑"), onOpen, Modifier.weight(1f), height = 34.dp)
        }
    }
}

/** 单套语言包详情：搜索原文、逐条编辑译文（route "language_pack_detail"）。 */
@Composable
fun LanguagePackDetailScreen(args: Map<String, String>) {
    val id = args["id"].orEmpty()
    var pack by remember(id) { mutableStateOf(LanguagePackStore.pack(id)) }
    var query by remember { mutableStateOf("") }
    var onlyMissing by remember { mutableStateOf(false) }
    var editSource by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf(false) }
    var editLang by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var exportEdited by remember { mutableStateOf<Boolean?>(null) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    BackHandler { Router.pop() }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val p = pack
        val edited = exportEdited
        exportEdited = null
        if (uri != null && p != null && edited != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(LanguagePackStore.export(p, edited).toByteArray(Charsets.UTF_8))
                        }
                    }.isSuccess
                }
                Toasts.show(if (ok) L("已导出语言包") else L("导出失败"))
            }
        }
    }

    if (pack == null) {
        EmptyView(L("语言包不存在"))
        return
    }
    val p = pack!!
    val allSources = Strings.catalog.keys.sorted()
    val sources = remember(query, onlyMissing, p) {
        allSources.filter { src ->
            (!onlyMissing || p.entries[src].isNullOrBlank()) &&
                (query.isBlank() || src.contains(query, true) || (p.entries[src] ?: "").contains(query, true))
        }
    }
    val missing = Strings.coverage(p.entries).second.size

    Column(Modifier.fillMaxSize()) {
        ActionBar(p.name, { Router.pop() }) {
            QIconButton("globe", { editLang = true })
            QIconButton("edit", { rename = true })
            QIconButton("download", { exportDialog = true })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                SettingGroup(
                    title = L("覆盖情况"),
                    footer = String.format(L("已覆盖 %1\$d 条，未覆盖 %2\$d 条。未覆盖的文字会回退到中文或英文；点任意一行可直接补译。"), p.entries.size, missing),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        QTextField(query, { query = it }, Modifier.weight(1f), placeholder = L("搜索原文或译文"), trailing = {
                            if (query.isNotBlank()) QIconButton("close", { query = "" }, iconSize = 16.dp)
                        })
                    }
                    Divider()
                    SwitchRow(L("只看未翻译"), onlyMissing, { onlyMissing = it })
                    Divider()
                    QText(String.format(L("共 %d 条界面文字"), allSources.size), color = colors().sub, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
            }
            items(sources, key = { it }) { src ->
                val target = p.entries[src].orEmpty()
                Column(Modifier.fillMaxWidth().tap { editSource = src }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    QText(src, fontSize = 13.sp, color = colors().sub, maxLines = 2)
                    Spacer(Modifier.height(3.dp))
                    QText(target.ifBlank { L("未翻译") }, fontSize = 15.sp, color = if (target.isBlank()) colors().danger else colors().text, maxLines = 3)
                }
                Divider()
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (rename) {
        InputDialog(
            title = L("语言包名称"), initial = p.name,
            onConfirm = { n ->
                pack = LanguagePackStore.rename(id, n)
                if (Strings.activePackId == id) Strings.reloadPack()
                rename = false
            },
            onDismiss = { rename = false },
        )
    }
    if (editLang) {
        InputDialog(
            title = L("语言标签"), initial = p.language,
            onConfirm = { tag ->
                pack = LanguagePackStore.updateLanguage(id, tag)
                if (Strings.activePackId == id) com.qingfeng.browser.core.LanguageSwitch.activatePack(id)
                editLang = false
            },
            onDismiss = { editLang = false },
            hint = L("例如：ja、ko、fr；留空按英文处理"),
        )
    }
    editSource?.let { src ->
        InputDialog(
            title = L("编辑译文"),
            initial = p.entries[src].orEmpty(),
            onConfirm = { target ->
                pack = LanguagePackStore.updateEntry(id, src, target)
                if (Strings.activePackId == id) Strings.reloadPack()
                editSource = null
            },
            onDismiss = { editSource = null },
            hint = String.format(L("原文：%s"), src),
            allowEmpty = true,
        )
    }
    if (exportDialog) {
        QDialog(
            title = L("导出语言包"), onDismiss = { exportDialog = false },
            buttons = { QButton(L("取消"), { exportDialog = false }, Modifier.weight(1f), style = com.qingfeng.browser.ui.BtnStyle.Outline) },
        ) {
            QButton(L("导出原始上传版本"), {
                exportDialog = false; exportEdited = false; exportLauncher.launch(LanguagePackStore.fileName(p))
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            QButton(L("导出编辑后的完整版本"), {
                exportDialog = false; exportEdited = true; exportLauncher.launch(LanguagePackStore.fileName(p))
            }, Modifier.fillMaxWidth(), style = com.qingfeng.browser.ui.BtnStyle.Primary)
        }
    }
}
