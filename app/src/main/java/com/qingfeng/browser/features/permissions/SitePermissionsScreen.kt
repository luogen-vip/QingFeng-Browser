package com.qingfeng.browser.features.permissions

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
import androidx.compose.foundation.shape.CircleShape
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
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.ChoiceDialog
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val KIND_ICONS = mapOf(
    SitePermissions.KIND_LOCATION to "location",
    SitePermissions.KIND_CAMERA to "camera",
    SitePermissions.KIND_MIC to "mic",
    SitePermissions.KIND_NOTIFICATIONS to "notification",
)

private fun kindLabel(kind: String): String = when (kind) {
    SitePermissions.KIND_LOCATION -> L("位置信息")
    SitePermissions.KIND_CAMERA -> L("摄像头")
    SitePermissions.KIND_MIC -> L("麦克风")
    else -> L("通知")
}

@Composable
private fun kindIcon(kind: String) = KIND_ICONS[kind] ?: "permission"

/** 网站权限列表（route "site_permissions"） */
@Composable
fun SitePermissionsScreen() {
    val changed by SitePermissions.changed.collectAsState()
    var list by remember { mutableStateOf<List<SitePerms>?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    LaunchedEffect(changed) { list = withContext(Dispatchers.IO) { SitePermissions.all() } }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("网站权限管理"), { Router.pop() }) {
            QIconButton("reset", { confirmReset = true })
        }
        val l = list
        if (l == null) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { com.qingfeng.browser.ui.Loading() }
        } else if (l.isEmpty()) {
            Box(Modifier.weight(1f)) { EmptyView(L("还没有网站权限设置"), icon = "permission") }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    QText(
                        L("各网站的位置、摄像头、麦克风与通知权限"),
                        color = colors().sub, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                items(l, key = { it.host }) { p ->
                    SettingGroup {
                        Row(
                            Modifier.fillMaxWidth().tap { Router.push("site_perm_detail", mapOf("host" to p.host)) }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(36.dp).clip(CircleShape).background(colors().chip), contentAlignment = Alignment.Center) {
                                Icon("globe", tint = colors().primary, size = 18.dp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                QText(p.host, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                Spacer(Modifier.height(4.dp))
                                Row {
                                    SitePermissions.KINDS.forEach { k ->
                                        Icon(kindIcon(k), tint = valueColor(p, k), size = 14.dp)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                }
                            }
                            Icon("chevron_right", tint = colors().sub, size = 18.dp)
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
    if (confirmReset) {
        ConfirmDialog(
            title = L("全部重置"), message = L("所有网站的权限将恢复为“每次询问”。"),
            onConfirm = {
                confirmReset = false
                com.qingfeng.browser.core.AppScope.launch(Dispatchers.IO) {
                    SitePermissions.resetAll()
                    Toasts.show(L("已重置全部网站权限"))
                }
            },
            onDismiss = { confirmReset = false }, danger = true, confirmText = L("重置"),
        )
    }
}

@Composable
private fun valueColor(p: SitePerms, kind: String) = when (permOf(p, kind)) {
    SitePermissions.ALLOW -> colors().success
    SitePermissions.DENY -> colors().danger
    else -> colors().sub
}

private fun permOf(p: SitePerms, kind: String): String = when (kind) {
    SitePermissions.KIND_LOCATION -> p.location
    SitePermissions.KIND_CAMERA -> p.camera
    SitePermissions.KIND_MIC -> p.microphone
    else -> p.notifications
}

/** 单个网站的权限详情（route "site_perm_detail", args host） */
@Composable
fun SitePermDetailScreen(args: Map<String, String>) {
    val host = args["host"] ?: ""
    val changed by SitePermissions.changed.collectAsState()
    var perms by remember { mutableStateOf<SitePerms?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(host, changed) {
        perms = withContext(Dispatchers.IO) {
            SitePerms(
                host,
                SitePermissions.get(host, SitePermissions.KIND_LOCATION),
                SitePermissions.get(host, SitePermissions.KIND_CAMERA),
                SitePermissions.get(host, SitePermissions.KIND_MIC),
                SitePermissions.get(host, SitePermissions.KIND_NOTIFICATIONS),
            )
        }
    }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("网站权限"), { Router.pop() }) {
            QIconButton("trash", { confirmDelete = true }, tint = colors().danger)
        }
        val p = perms
        if (p != null) {
            SettingGroup(title = host) {
                SitePermissions.KINDS.forEachIndexed { i, k ->
                    if (i > 0) Divider(indent = 56.dp)
                    SettingRow(
                        title = kindLabel(k), onClick = { picking = k },
                        leading = { Icon(kindIcon(k), tint = colors().primary, size = 22.dp) },
                        trailing = {
                            QText(SitePermissions.labelOf(permOf(p, k)), color = valueColor(p, k), fontSize = 13.sp)
                            Spacer(Modifier.width(4.dp))
                            Icon("chevron_right", tint = colors().sub, size = 16.dp)
                        },
                    )
                }
            }
            SettingGroup {
                SettingRow(
                    title = L("删除此网站"), onClick = { confirmDelete = true },
                    leading = { Icon("trash", tint = colors().danger, size = 22.dp) },
                    trailing = { },
                )
            }
        }
    }
    val pickingKind = picking
    val cur = perms
    if (pickingKind != null && cur != null) {
        val k = pickingKind
        val p = cur
        ChoiceDialog(
            title = kindLabel(k),
            options = listOf(
                SitePermissions.ALLOW to L("允许"),
                SitePermissions.DENY to L("拒绝"),
                SitePermissions.ASK to L("每次询问"),
            ),
            selected = permOf(p, k),
            onSelect = { SitePermissions.set(host, k, it); picking = null },
            onDismiss = { picking = null },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = L("删除此网站"), message = String.format(L("删除 %s 的权限设置后，该网站将恢复为“每次询问”。"), host),
            onConfirm = {
                confirmDelete = false
                com.qingfeng.browser.core.AppScope.launch(Dispatchers.IO) { SitePermissions.reset(host) }
                Router.pop()
            },
            onDismiss = { confirmDelete = false }, danger = true, confirmText = L("删除"),
        )
    }
}
