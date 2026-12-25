package com.qingfeng.browser.features.passwords

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.theme.colors
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 密码管理页（route "passwords"） */
@Composable
fun PasswordsScreen() {
    val c = colors()
    val changed by PasswordStore.changed.collectAsState()
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<SavedLogin>?>(null) }
    var revealed by remember { mutableStateOf(setOf<Long>()) }
    var editing by remember { mutableStateOf<SavedLogin?>(null) }
    var menuFor by remember { mutableStateOf<SavedLogin?>(null) }
    var confirmDelete by remember { mutableStateOf<SavedLogin?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var revealTarget by remember { mutableStateOf<Long?>(null) }
    var copyTarget by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    var autofillEnabled by remember { mutableStateOf(systemAutofillEnabled(ctx)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) autofillEnabled = systemAutofillEnabled(ctx)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(changed) {
        items = withContext(Dispatchers.IO) { try { PasswordStore.list() } catch (_: Exception) { emptyList() } }
        revealed = emptySet()
    }

    val authReveal = rememberDeviceAuth(L("查看密码")) {
        val id = revealTarget
        if (id != null) revealed = revealed + id
        revealTarget = null
    }
    val authCopy = rememberDeviceAuth(L("复制密码")) {
        val pwd = copyTarget
        copyTarget = null
        if (pwd != null) copyPassword(ctx, pwd)
    }
    LaunchedEffect(revealTarget) { if (revealTarget != null) authReveal() }
    LaunchedEffect(copyTarget) { if (copyTarget != null) authCopy() }

    val all = items
    val filtered = remember(all, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) all ?: emptyList() else (all ?: emptyList()).filter { it.host.contains(q) || it.username.lowercase().contains(q) }
    }

    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("密码管理"), { Router.pop() }) {
            QIconButton("trash", { if (!filtered.isEmpty()) confirmClear = true }, tint = c.danger)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            SettingGroup(title = L("系统自动填充")) {
                SettingRow(
                    L("青枫浏览器自动填充"),
                    summary = if (autofillEnabled) L("已在系统自动填充服务中启用，可按网站域名填充已保存账号")
                    else L("未启用；点这里去系统设置里选择“青枫浏览器”"),
                    onClick = { openAutofillSettings(ctx) },
                    leading = { Icon("key", tint = c.primary, size = 22.dp) },
                    trailing = { QText(if (autofillEnabled) L("已启用") else L("去开启"), color = if (autofillEnabled) c.primary else c.sub, fontSize = 12.sp) },
                )
            }
        }
        if (all == null) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { com.qingfeng.browser.ui.Loading() }
        } else {
            QTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                placeholder = L("搜索网站或用户名"), leadingIcon = "search",
            )
            if (all.isEmpty()) {
                Box(Modifier.weight(1f)) { EmptyView(L("还没有保存的密码"), icon = "key") }
            } else if (filtered.isEmpty()) {
                Box(Modifier.weight(1f)) { EmptyView(L("没有匹配的结果"), icon = "search") }
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        SettingGroup(title = String.format(L("共 %d 项"), filtered.size)) {
                            Column {
                                var lastHost = ""
                                filtered.forEachIndexed { idx, login ->
                                    if (login.host != lastHost) {
                                        if (idx > 0) Divider(indent = 64.dp)
                                        HostHeader(login.host)
                                        lastHost = login.host
                                    } else Divider(indent = 64.dp)
                                    LoginRow(
                                        login, revealed.contains(login.id),
                                        onClick = { editing = login },
                                        onLongClick = { menuFor = login },
                                        onEye = {
                                            if (revealed.contains(login.id)) revealed = revealed - login.id
                                            else revealTarget = login.id
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { login ->
        EditLoginDialog(
            login, onDismiss = { editing = null },
            onSave = { u, p, n ->
                val id = login.id
                editing = null
                AppScope.launch(Dispatchers.IO) {
                    try { PasswordStore.update(id, u, p, n); Toasts.show(L("已保存")) } catch (_: Exception) { Toasts.show(L("保存失败")) }
                }
            },
            onDelete = { confirmDelete = login },
        )
    }
    menuFor?.let { login ->
        ListMenu(
            listOf(
                MenuEntry("edit", L("编辑"), { editing = login; menuFor = null }),
                MenuEntry("copy", L("复制密码"), {
                    copyTarget = login.password
                    menuFor = null
                }),
                MenuEntry("trash", L("删除"), { menuFor = null; confirmDelete = login }, danger = true),
            ),
            onDismiss = { menuFor = null },
            title = login.host + " · " + login.username,
        )
    }
    confirmDelete?.let { login ->
        ConfirmDialog(
            title = L("删除密码"), message = String.format(L("确定删除 %s 的登录信息吗？"), login.host),
            onConfirm = { confirmDelete = null; AppScope.launch(Dispatchers.IO) { PasswordStore.delete(login.id); Toasts.show(L("已删除")) } },
            onDismiss = { confirmDelete = null }, danger = true, confirmText = L("删除"),
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            title = L("清除全部密码"), message = L("将删除所有已保存的网站密码，且无法恢复。"),
            onConfirm = {
                confirmClear = false
                AppScope.launch(Dispatchers.IO) { PasswordStore.deleteAll(); Toasts.show(L("已清除全部密码")) }
            },
            onDismiss = { confirmClear = false }, danger = true, confirmText = L("清除"),
        )
    }
}

private fun systemAutofillEnabled(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
    // hasEnabledAutofillServices() 只能说明系统里有自动填充服务，无法区分是不是青枫；
    // 直接读系统当前选中的组件，避免明明选的是 Edge 却显示“青枫已启用”。
    val selected = Settings.Secure.getString(ctx.contentResolver, "autofill_service").orEmpty()
    val component = ComponentName.unflattenFromString(selected) ?: return false
    val cls = if (component.className.startsWith(".")) component.packageName + component.className else component.className
    return component.packageName == ctx.packageName && cls == QfAutofillService::class.java.name
}

private fun openAutofillSettings(ctx: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val intent = Intent("android.settings.REQUEST_SET_AUTOFILL_SERVICE").apply {
            putExtra(
                "android.provider.extra.AUTOFILL_SERVICE_COMPONENT_NAME",
                ComponentName(ctx, QfAutofillService::class.java),
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(intent)
            return
        } catch (_: Exception) { }
    }
    try { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
}

private fun copyPassword(ctx: android.content.Context, pwd: String) {
    if (pwd.isEmpty()) Toasts.show(L("无法解密该密码")) else copyToClipboard(ctx, pwd, L("密码"))
}

@Composable
private fun HostHeader(host: String) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon("globe", tint = colors().sub, size = 15.dp)
        Spacer(Modifier.width(6.dp))
        QText(host, color = colors().sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LoginRow(login: SavedLogin, shown: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onEye: () -> Unit) {
    val c = colors()
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(c.chip), contentAlignment = Alignment.Center) {
            Icon("key", tint = c.primary, size = 18.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            QText(login.username.ifBlank { L("(无用户名)") }, fontSize = 15.sp, maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                QText(if (shown) login.password.ifBlank { "—" } else "••••••••", color = c.sub, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (login.note.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    QText(login.note, color = c.sub, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                }
            }
        }
        QIconButton(if (shown) "eye_off" else "eye", onEye, size = 36.dp, iconSize = 20.dp, tint = if (shown) c.primary else c.sub)
    }
}

@Composable
private fun EditLoginDialog(login: SavedLogin, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit, onDelete: () -> Unit) {
    var user by remember { mutableStateOf(login.username) }
    var pwd by remember { mutableStateOf(login.password) }
    var note by remember { mutableStateOf(login.note) }
    var showPwd by remember { mutableStateOf(false) }
    val auth = rememberDeviceAuth(L("查看密码")) { showPwd = true }
    QDialog(
        onDismiss = onDismiss,
        title = L("编辑密码"),
        buttons = {
            QButton(L("删除"), onDelete, Modifier.weight(1f), style = BtnStyle.Danger)
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(L("保存"), { onSave(user.trim(), pwd, note.trim()) }, Modifier.weight(1f), style = BtnStyle.Primary, enabled = pwd.isNotBlank())
        },
    ) {
        QText(login.host, color = colors().sub, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        QTextField(user, { user = it }, placeholder = L("用户名"), leadingIcon = "user", keyboardType = KeyboardType.Email)
        Spacer(Modifier.height(8.dp))
        QTextField(
            pwd, { pwd = it; showPwd = false }, placeholder = L("密码"), leadingIcon = "key",
            isPassword = !showPwd,
            trailing = { QIconButton(if (showPwd) "eye_off" else "eye", { if (showPwd) showPwd = false else auth() }, size = 32.dp, iconSize = 18.dp) },
        )
        Spacer(Modifier.height(8.dp))
        QTextField(note, { note = it }, placeholder = L("备注（可选）"), singleLine = false, maxLines = 3)
    }
}
