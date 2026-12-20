package com.qingfeng.browser.features.profile

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.*
import com.qingfeng.browser.features.bookmarks.Bookmarks
import com.qingfeng.browser.features.history.History
import com.qingfeng.browser.ui.*
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ProfileModule {
    fun init(ctx: Context) {
        Router.register("profile") { ProfileScreen() }
    }
}

private data class ProfileStats(val bookmarks: Int, val history: Int, val passwords: Int, val scripts: Int)

@Composable
fun ProfileScreen() {
    val ctx = LocalContext.current
    val settings by App.settings.collectAsState()
    val bmVersion by Bookmarks.changed.collectAsState()
    val hVersion by History.changed.collectAsState()
    var showName by remember { mutableStateOf(false) }
    var showRemove by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf<ProfileStats?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) AvatarStore.apply(ctx, uri)
    }

    LaunchedEffect(bmVersion, hVersion) {
        stats = withContext(Dispatchers.IO) {
            ProfileStats(
                bookmarks = Bookmarks.count(),
                history = History.count(),
                passwords = App.db.long("SELECT COUNT(*) FROM passwords").toInt(),
                scripts = App.db.long("SELECT COUNT(*) FROM userscripts").toInt(),
            )
        }
    }

    ModulePage(title = L("个人中心")) {
        item {
            Card(
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                onClick = { picker.launch(arrayOf("image/*")) },
            ) {
                Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(settings.profileName, settings.profileAvatar, 72.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        QText(settings.profileName.ifBlank { L("未设置昵称") }, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        QText(L("点击更换头像"), color = colors().sub, fontSize = 13.sp)
                    }
                    Icon("chevron_right", tint = colors().sub, size = 18.dp)
                }
            }
        }
        item {
            SettingGroup {
                SettingRow(
                    title = L("昵称"),
                    summary = settings.profileName.ifBlank { L("未设置") },
                    onClick = { showName = true },
                    trailing = {},
                )
                Divider()
                SettingRow(title = L("更换头像"), onClick = { picker.launch(arrayOf("image/*")) }, trailing = {})
                if (settings.profileAvatar.isNotBlank() && AvatarStore.exists(ctx)) {
                    Divider()
                    SettingRow(
                        title = L("移除头像"),
                        onClick = { showRemove = true },
                        trailing = { QText(L("恢复默认"), color = colors().sub, fontSize = 13.sp) },
                    )
                }
            }
        }
        item {
            SettingGroup(title = L("本地数据")) {
                StatRow(L("书签"), stats?.bookmarks) { Router.push("bookmarks") }
                Divider()
                StatRow(L("历史记录"), stats?.history) { Router.push("history") }
                Divider()
                StatRow(L("已保存密码"), stats?.passwords) { Router.push("passwords") }
                Divider()
                StatRow(L("用户脚本"), stats?.scripts) { Router.push("userscripts") }
            }
        }
        item {
            QText(
                L("昵称和头像仅保存在本机，不会上传到任何服务器。"),
                color = colors().sub, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }

    if (showName) {
        InputDialog(
            title = L("设置昵称"),
            initial = settings.profileName,
            placeholder = L("请输入昵称"),
            allowEmpty = true,
            onConfirm = { v ->
                SettingsStore.update { it.copy(profileName = v.trim().take(24)) }
                showName = false
            },
            onDismiss = { showName = false },
        )
    }
    if (showRemove) {
        ConfirmDialog(
            title = L("移除头像"),
            message = L("移除后将显示昵称首字作为头像。"),
            onConfirm = {
                try { AvatarStore.remove(ctx) } catch (_: Exception) { }
                SettingsStore.update { it.copy(profileAvatar = "") }
                showRemove = false
            },
            onDismiss = { showRemove = false },
            danger = true,
        )
    }
}

@Composable
private fun StatRow(label: String, value: Int?, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.tap { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QText(label, Modifier.weight(1f), fontSize = 15.sp)
        QText(value?.toString() ?: "-", color = colors().sub, fontSize = 14.sp)
        if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            Icon("chevron_right", tint = colors().sub, size = 16.dp)
        }
    }
}
