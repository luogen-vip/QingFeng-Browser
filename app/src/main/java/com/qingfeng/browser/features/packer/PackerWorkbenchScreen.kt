package com.qingfeng.browser.features.packer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.fmtSize
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.core.ImageDecode
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PackerWorkbenchScreen(args: Map<String, String>) {
    val ctx = LocalContext.current
    val c = colors()
    val records by PackStore.records.collectAsState()
    val foreground by App.foreground.collectAsState()
    var manual by remember { mutableStateOf("") }
    var openMenu by remember { mutableStateOf<PackRecord?>(null) }
    var renameTarget by remember { mutableStateOf<PackRecord?>(null) }
    var deleteTarget by remember { mutableStateOf<PackRecord?>(null) }
    var installTarget by remember { mutableStateOf<PackRecord?>(null) }
    var installWarn by remember { mutableStateOf("") }
    var refresh by remember { mutableStateOf(0) }

    val incoming = args["url"].orEmpty()
    val incomingTitle = args["title"].orEmpty()
    val incomingTab = args["tab"]?.toIntOrNull() ?: -1
    var consumed by rememberSaveable(incoming) { mutableStateOf(false) }
    var titleHint by remember { mutableStateOf("") }
    LaunchedEffect(incoming) {
        if (!consumed && incoming.isNotBlank()) {
            consumed = true
            manual = incoming
            titleHint = incomingTitle
        }
    }

    fun start(url: String, title: String = "") {
        val fixed = url.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        if (!fixed.startsWith("http")) { Toasts.show(L("请输入正确的网址")); return }
        val cfg = PackEngine.defaultConfig(fixed, title).copy(sourceTabId = incomingTab)
        val r = PackStore.create(cfg)
        manual = ""
        Router.push("app_packer_config", mapOf("id" to r.id))
    }

    BackHandler { Router.pop() }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("网页打包"), { Router.pop() }, actions = {
            QIconButton("plus", { manual = "https://" })
        })

        LazyColumn(
            Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            item {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.verticalGradient(listOf(c.primary.copy(alpha = 0.14f), c.card)))
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            QText(L("把网页变成真正的 APK"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            QText(
                                L("本地生成、签名、可校验。打包完成后可直接安装，也能继续编辑重打包。"),
                                color = c.sub, fontSize = 12.sp, maxLines = 3,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier.clip(CircleShape)
                                .background(Brush.linearGradient(listOf(c.primary, c.primaryAlt)))
                                .padding(12.dp),
                        ) { com.qingfeng.browser.ui.Icon("apk", tint = c.onPrimary, size = 26.dp) }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                            QTextField(
                            manual,
                            { manual = it; if (titleHint.isNotBlank() && it != incoming) titleHint = "" },
                            placeholder = L("输入要打包的网址，例如 https://example.com"),
                            leadingIcon = "globe",
                            modifier = Modifier.weight(1f),
                            onDone = { if (manual.isNotBlank()) start(manual) },
                        )
                        Spacer(Modifier.width(8.dp))
                        QButton(L("开始"), { start(manual, titleHint) }, style = BtnStyle.Primary, height = 44.dp)
                    }
                    Spacer(Modifier.height(6.dp))
                    QText(
                        if (manual.isNotBlank() && manual.startsWith("http") && manual == incoming)
                            L("已带入当前网页的网址和标题，点「开始」即可打包。")
                        else L("也可以从任意网页的「更多」菜单点「网页打包」，会自动带入当前网址与标题。"),
                        color = c.sub, fontSize = 11.5.sp,
                    )
                }
            }

            if (records.isEmpty()) {
                item { EmptyView(L("还没有打包记录，先输入网址开始吧"), icon = "apk") }
            } else {
                items(records, key = { it.id }) { r ->
                    val install by produceState(
                        initialValue = InstallState(),
                        r.apkPath, r.builtAt, foreground, refresh,
                    ) {
                        value = withContext(Dispatchers.IO) { PackInstalled.inspect(ctx, r) }
                    }
                    RecordCard(
                        r = r,
                        install = install,
                        onEdit = { Router.push("app_packer_config", mapOf("id" to r.id)) },
                        onInstall = {
                            if (r.status != "built" || r.apkPath.isBlank()) {
                                Toasts.show(L("请先打包这个应用"))
                            } else {
                                if (install.signatureConflict || install.downgrade) {
                                    installWarn = buildString {
                                        if (install.signatureConflict) append(L("签名与已安装版本不同，覆盖安装会失败，需要先卸载旧版。"))
                                        if (install.downgrade) append(L("新包版本低于已安装版本，安装器可能拒绝。"))
                                    }
                                    installTarget = r
                                } else {
                                    val msg = PackInstall.install(ctx, r)
                                    if (msg != null) Toasts.show(msg)
                                    refresh++
                                }
                            }
                        },
                        onMore = { openMenu = r },
                    )
                }
            }
        }
        Box(Modifier.navigationBarsPadding())
    }

    if (openMenu != null) {
        val r = openMenu!!
        ListMenu(
            listOf(
                MenuEntry("download", L("安装"), {
                    openMenu = null
                    val msg = PackInstall.install(ctx, r)
                    if (msg != null) Toasts.show(msg)
                    refresh++
                }, show = r.status == "built" && r.apkPath.isNotBlank()),
                MenuEntry("share", L("分享安装包"), {
                    openMenu = null
                    val msg = PackShare.share(ctx, r)
                    if (msg != null) Toasts.show(msg)
                }, show = r.status == "built" && r.apkPath.isNotBlank()),
                MenuEntry("rename", L("重命名安装包"), {
                    openMenu = null
                    renameTarget = r
                }, show = r.status == "built"),
                MenuEntry("delete", L("删除安装包（保留记录）"), {
                    openMenu = null
                    PackStore.deleteApk(r.id)
                    Toasts.show(L("安装包已删除，记录还在"))
                    refresh++
                }, show = r.status == "built" || r.apkPath.isNotBlank(), danger = true),
                MenuEntry("trash", L("删除整个记录"), {
                    openMenu = null
                    deleteTarget = r
                }, danger = true),
            ),
            onDismiss = { openMenu = null },
            title = r.displayName(),
        )
    }

    renameTarget?.let { r ->
        InputDialog(
            L("重命名安装包"),
            r.apkName.ifBlank { PackEngine.safeFileName(r.config) },
            onConfirm = { name ->
                val msg = PackShare.rename(r, name)
                if (msg != null) Toasts.show(msg) else {
                    PackStore.update(r)
                    Toasts.show(L("已改名，分享时会使用新文件名"))
                }
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
            placeholder = "应用名-1.0.apk",
            hint = L("只改分享/保存时的文件名，APK 里显示的应用名不会变；要改应用名请编辑后重打包。"),
        )
    }

    deleteTarget?.let { r ->
        ConfirmDialog(
            title = L("删除打包记录"),
            message = L("会删除配置、安装包和图标，且不能恢复。已安装到手机上的应用不会被卸载。"),
            confirmText = L("删除"),
            danger = true,
            onConfirm = {
                PackStore.remove(r.id)
                deleteTarget = null
                Toasts.show(L("记录已删除"))
            },
            onDismiss = { deleteTarget = null },
        )
    }

    installTarget?.let { r ->
        ConfirmDialog(
            title = L("安装前检查"),
            message = installWarn.ifBlank { L("检测到覆盖安装风险。") } + "\n\n" + L("仍然继续？"),
            confirmText = L("仍然安装"),
            danger = true,
            onConfirm = {
                val msg = PackInstall.install(ctx, r)
                if (msg != null) Toasts.show(msg)
                installTarget = null
                refresh++
            },
            onDismiss = { installTarget = null },
        )
    }
}

/** 打包记录图标：优先显示配置里的图标（自动抓取或手动上传），没有时退回占位图标。 */
@Composable
private fun PackRecordIcon(r: PackRecord, size: androidx.compose.ui.unit.Dp) {
    val path = remember(r.id, r.config.iconPath) {
        r.config.iconPath.ifBlank {
            PackStore.iconFile(r.id).takeIf { it.exists() }?.absolutePath.orEmpty()
        }
    }
    val bmp = remember(path) {
        if (path.isBlank()) null else ImageDecode.decode(File(path))
    }
    val fallback = remember(r.config.appName, r.config.themeColor) {
        PackerIcons.avatar(r.config.appName.ifBlank { "Q" }, r.config.themeColor)
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(colors().field),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            Image(fallback.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
    }
}

@Composable
private fun RecordCard(
    r: PackRecord,
    install: InstallState,
    onEdit: () -> Unit,
    onInstall: () -> Unit,
    onMore: () -> Unit,
) {
    val c = colors()
    val statusColor = when {
        r.status == "failed" -> c.danger
        r.status == "building" -> c.primary
        r.status == "built" -> c.primaryAlt
        else -> c.sub
    }
    val statusText = when (r.status) {
        "built" -> if (r.apkPath.isNotBlank()) L("已打包") else L("安装包已删除")
        "building" -> L("打包中")
        "failed" -> L("打包失败")
        else -> L("草稿")
    }
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(c.card)
            .border(1.dp, c.stroke.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .combinedClickable(onClick = onEdit, onLongClick = onMore)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PackRecordIcon(r, 44.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                QText(r.displayName(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                QText(
                    r.config.packageName + "  ·  ${r.config.versionName}",
                    color = c.sub, fontSize = 11.5.sp, maxLines = 1,
                )
            }
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(statusColor.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) { QText(statusText, color = statusColor, fontSize = 11.sp) }
        }
        if (r.status == "built") {
            Spacer(Modifier.height(7.dp))
            QText(
                "${fmtSize(r.apkSize)}  ·  ${fmtTime(r.builtAt)}  ·  ${install.summary}",
                color = if (install.signatureConflict || install.downgrade) c.danger else c.sub,
                fontSize = 11.5.sp, maxLines = 2,
            )
        }
        if (r.status == "failed" && r.error.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            QText(r.error, color = c.danger, fontSize = 11.5.sp, maxLines = 3)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            QButton(L("编辑"), onEdit, style = BtnStyle.Outline, height = 34.dp, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            if (r.status == "built" && r.apkPath.isNotBlank()) {
                QButton(
                    if (install.installed) L("覆盖安装") else L("安装"),
                    onInstall, style = BtnStyle.Primary, height = 34.dp, fontSize = 13.sp, icon = "download",
                )
            } else {
                QButton(L("打包"), onEdit, style = BtnStyle.Primary, height = 34.dp, fontSize = 13.sp, icon = "apk")
            }
            Spacer(Modifier.weight(1f))
            QIconButton("more", onMore, size = 34.dp, iconSize = 18.dp)
        }
    }
}
