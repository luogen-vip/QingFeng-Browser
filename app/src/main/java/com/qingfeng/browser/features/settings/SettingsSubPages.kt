package com.qingfeng.browser.features.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.ToolbarItem
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.ChoiceDialog
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.theme.colors
import java.io.File

private val TOOLBAR_KEYS = listOf("back", "forward", "home", "refresh", "tabs", "incognito", "bookmarks", "downloads", "share", "add", "split")

private fun toolbarIcon(key: String): String = when (key) {
    "bookmarks" -> "bookmark"
    "downloads" -> "download"
    "add" -> "plus"
    else -> key
}

private fun toolbarLabel(key: String): String = when (key) {
    "back" -> L("后退"); "forward" -> L("前进"); "home" -> L("主页"); "refresh" -> L("刷新"); "tabs" -> L("多标签")
    "incognito" -> L("无痕"); "bookmarks" -> L("书签"); "downloads" -> L("下载"); "share" -> L("分享"); "add" -> L("新建标签")
    else -> L("分屏")
}

/** 工具栏自定义（route "toolbar_edit"）：勾选需要显示的按钮 */
@Composable
fun ToolbarEditScreen() {
    val s by SettingsStore.settings.collectAsState()
    val c = colors()
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("工具栏自定义"), { Router.pop() }) {
            QButton(L("恢复默认"), {
                SettingsStore.update { st ->
                    val def = com.qingfeng.browser.core.Settings().toolbarItems
                    st.copy(toolbarItems = def.map { d -> ToolbarItem(d.key, st.toolbarItems.firstOrNull { it.key == d.key }?.enabled ?: d.enabled) })
                }
            }, height = 34.dp)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingGroup(title = L("勾选的按钮会显示在底部工具栏")) {
                Column {
                    TOOLBAR_KEYS.forEachIndexed { i, k ->
                        if (i > 0) Divider()
                        val item = s.toolbarItems.firstOrNull { it.key == k }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(toolbarIcon(k), tint = c.primary, size = 20.dp)
                            Spacer(Modifier.width(14.dp))
                            QText(toolbarLabel(k), fontSize = 15.sp, modifier = Modifier.weight(1f))
                            com.qingfeng.browser.ui.QCheck(item?.enabled == true, { on ->
                                SettingsStore.update { st ->
                                    val items = st.toolbarItems.filter { it.key != k } + ToolbarItem(k, on)
                                    st.copy(toolbarItems = TOOLBAR_KEYS.map { kk -> items.firstOrNull { it.key == kk } ?: ToolbarItem(kk, false) })
                                }
                            })
                        }
                    }
                }
            }
            SettingGroup(title = L("当前工具栏预览")) {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                    val enabled = TOOLBAR_KEYS.filter { k -> s.toolbarItems.firstOrNull { it.key == k }?.enabled == true }
                    if (enabled.isEmpty()) QText(L("未选择任何按钮"), color = c.sub, fontSize = 13.sp)
                    enabled.forEach { Icon(toolbarIcon(it), tint = c.icon, size = 22.dp) }
                }
            }
        }
    }
}

/** 字体管理（route "fonts"） */
@Composable
fun FontsScreen() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val s by SettingsStore.settings.collectAsState()
    val c = colors()
    var files by remember { mutableStateOf<List<File>>(fontFiles(ctx)) }
    var confirmDelete by remember { mutableStateOf<File?>(null) }
    var picking by remember { mutableStateOf(false) }
    var pickUi by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFont(ctx, uri) { files = fontFiles(ctx) }
    }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("字体"), { Router.pop() }) {
            QIconButton("plus", { picker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream", "*/*")) })
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingGroup(title = L("界面字体")) {
                SettingRow(
                    L("界面字体"), summary = if (s.uiFont.isBlank()) L("系统默认") else File(s.uiFont).name,
                    onClick = { pickUi = true; picking = true },
                )
            }
            SettingGroup(title = L("网页默认字体")) {
                SettingRow(
                    L("网页默认字体"), summary = if (s.webFont.isBlank()) L("系统默认") else File(s.webFont).name,
                    onClick = { pickUi = false; picking = true },
                )
            }
            SettingGroup(title = L("已导入的字体"), footer = L("导入 .ttf / .otf 字体文件后，可在上方选择使用")) {
                Column {
                    if (files.isEmpty()) EmptyView(L("还没有导入字体"), icon = "font")
                    files.forEachIndexed { i, f ->
                        if (i > 0) Divider()
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                QText(f.name, fontSize = 14.sp, maxLines = 1)
                                Spacer(Modifier.height(4.dp))
                                FontPreview(f, L("青枫浏览器 Aa 123"), fontSize = 20.sp)
                            }
                            QIconButton("trash", { confirmDelete = f }, iconSize = 18.dp, tint = c.danger)
                        }
                    }
                }
            }
        }
    }
    if (picking) {
        if (pickUi) {
            ChoiceDialog(
                title = L("界面字体"),
                options = listOf("" to L("系统默认")) + files.map { it.absolutePath to it.name },
                selected = s.uiFont, onSelect = { p -> SettingsStore.update { it.copy(uiFont = p) }; picking = false },
                onDismiss = { picking = false },
            )
        } else {
            ChoiceDialog(
                title = L("网页默认字体"),
                options = listOf("" to L("系统默认")) + files.map { it.absolutePath to it.name },
                selected = s.webFont, onSelect = { p -> SettingsStore.update { it.copy(webFont = p) }; picking = false },
                onDismiss = { picking = false },
            )
        }
    }
    confirmDelete?.let { f ->
        ConfirmDialog(
            title = L("删除字体"), message = String.format(L("确定删除“%s”吗？"), f.name),
            onConfirm = {
                confirmDelete = null
                try { f.delete() } catch (_: Exception) { }
                val path = f.absolutePath
                SettingsStore.update { if (it.uiFont == path) it.copy(uiFont = "") else if (it.webFont == path) it.copy(webFont = "") else it }
                files = fontFiles(ctx)
            },
            onDismiss = { confirmDelete = null }, danger = true, confirmText = L("删除"),
        )
    }
}

private fun importFont(ctx: android.content.Context, uri: Uri, done: () -> Unit) {
    try {
        val name = (uri.lastPathSegment ?: "font.ttf").substringAfterLast('/')
        val safe = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_")
        val target = File(Files.fonts(ctx), safe.ifBlank { "font.ttf" })
        ctx.contentResolver.openInputStream(uri)?.use { ins -> target.outputStream().use { ins.copyTo(it) } }
        if (target.exists() && target.length() > 0) {
            Toasts.show(L("已导入字体"))
            done()
        } else {
            target.delete()
            Toasts.show(L("导入字体失败"))
        }
    } catch (_: Exception) {
        Toasts.show(L("导入字体失败"))
    }
}

@Composable
private fun FontPreview(file: File, text: String, fontSize: androidx.compose.ui.unit.TextUnit) {
    val c = colors()
    val family = androidx.compose.runtime.remember(file.path) {
        try { androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(file = file)) } catch (_: Exception) { null }
    }
    androidx.compose.foundation.text.BasicText(
        text,
        style = androidx.compose.ui.text.TextStyle(
            color = if (family != null) c.text else c.sub, fontSize = fontSize,
            fontWeight = if (family != null) FontWeight.Medium else null,
            fontFamily = family ?: androidx.compose.ui.text.font.FontFamily.Default,
        ),
    )
}

private fun fontFiles(ctx: android.content.Context): List<File> =
    Files.fonts(ctx).listFiles()?.filter { it.isFile && (it.extension.equals("ttf", true) || it.extension.equals("otf", true)) }?.sortedBy { it.name } ?: emptyList()
