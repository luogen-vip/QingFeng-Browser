package com.qingfeng.browser.features.downloads

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.canInstallApk
import com.qingfeng.browser.core.hostOf
import com.qingfeng.browser.core.installApk
import com.qingfeng.browser.core.isMobileData
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QCheck
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QRadio
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.theme.colors
import java.io.File

/**
 * 下载相关弹窗的宿主，放在根布局最上层：
 * 下载确认框、“安装未知应用”授权引导。
 */
@Composable
fun DownloadConfirmHost() {
    val req by Downloads.confirm.collectAsState()
    val settings by App.settings.collectAsState()
    if (req != null) ConfirmDialogUi(req!!, settings.askDownloadLocation, settings.mobileDataWarn && !settings.mobileDataWarned)
    InstallPermissionHost()
}

@Composable
private fun ConfirmDialogUi(req: ConfirmRequest, askLocation: Boolean, warnData: Boolean) {
    val c = colors()
    var name by remember(req.id) { mutableStateOf(Downloads.task(req.id)?.fileName ?: "") }
    var tree by remember(req.id) { mutableStateOf<String?>(null) }
    var noMore by remember(req.id) { mutableStateOf(false) }
    val mobile = remember(req.id) { App.ctx.isMobileData }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                App.ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
            }
            tree = uri.toString()
        }
    }
    QDialog(
        onDismiss = { Downloads.rejectDownload(req.id) },
        title = L("下载文件"),
        dismissOnClickOutside = false,
        buttons = {
            QButton(L("取消"), { Downloads.rejectDownload(req.id) }, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(L("下载"), {
                if (noMore) SettingsStore.update { it.copy(mobileDataWarned = true) }
                Downloads.confirmDownload(req, name, tree)
            }, Modifier.weight(1f), style = BtnStyle.Primary, enabled = name.isNotBlank())
        },
    ) {
        QTextField(name, { name = it }, placeholder = L("文件名"))
        Spacer(Modifier.height(12.dp))
        QText(L("来源：%s").format(hostOf(req.url).ifEmpty { req.url }), color = c.sub, fontSize = 13.sp, maxLines = 2)
        if (askLocation) {
            Spacer(Modifier.height(12.dp))
            QText(L("保存到"), color = c.sub, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                QText(L("默认目录"), Modifier.weight(1f), fontSize = 14.sp)
                QRadio(tree == null, { tree = null })
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                QText(if (tree == null) L("其他目录…") else L("其他目录（已选择）"), Modifier.weight(1f), fontSize = 14.sp, color = c.text)
                QRadio(tree != null, { picker.launch(null) })
            }
        }
        if (warnData && mobile) {
            Spacer(Modifier.height(12.dp))
            QText(L("当前使用移动数据，下载将消耗流量"), color = c.warn, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                QText(L("不再提示"), Modifier.weight(1f), fontSize = 14.sp, color = c.sub)
                QCheck(noMore, { noMore = it })
            }
        }
    }
}

/** 等待“安装未知应用”权限的流程 */
@Composable
private fun InstallPermissionHost() {
    val pending by Downloads.pendingInstall.collectAsState()
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                val p = Downloads.pendingInstall.value
                if (p != null) {
                    if (canInstallApk(ctx)) {
                        Downloads.clearPendingInstall()
                        if (!installApk(ctx, File(p))) Toasts.show(L("无法启动安装，请稍后重试"))
                    }
                }
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val path = pending ?: return
    val allowed = remember(path) { canInstallApk(ctx) }
    if (!allowed) {
        QDialog(
            onDismiss = { Downloads.clearPendingInstall() },
            title = L("需要安装权限"),
            buttons = {
                QButton(L("取消"), { Downloads.clearPendingInstall() }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("去设置"), {
                    val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val ok = try {
                        ctx.startActivity(i); true
                    } catch (_: Exception) {
                        try {
                            ContextCompat.startActivity(ctx, Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), null); true
                        } catch (_: Exception) {
                            false
                        }
                    }
                    if (!ok) {
                        Downloads.clearPendingInstall()
                        Toasts.show(L("无法打开系统设置"))
                    }
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            QText(L("安装应用前，需要允许浏览器“安装未知应用”。请在设置中开启后返回。"), fontSize = 14.sp)
        }
    }
}
