package com.qingfeng.browser.features.about

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.*
import com.qingfeng.browser.features.profile.ModulePage
import com.qingfeng.browser.features.update.UpdateChecker
import com.qingfeng.browser.features.update.UpdateInfo
import com.qingfeng.browser.ui.*
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.launch

object AboutModule {
    const val EMAIL = "2437431045@qq.com"

    fun init(ctx: Context) {
        Router.register("about") { AboutScreen() }
        Router.register("privacy") { LegalTextScreen(L("隐私政策"), LegalTexts.privacy()) }
        Router.register("terms") { LegalTextScreen(L("用户协议"), LegalTexts.terms()) }
        Router.register("licenses") { LicensesScreen() }
        Router.register("feedback") { FeedbackScreen() }
        Router.register("update") { com.qingfeng.browser.features.update.UpdateScreen() }
    }

    fun versionName(ctx: Context): String = try {
        @Suppress("DEPRECATION")
        val info: android.content.pm.PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        info.versionName ?: ""
    } catch (_: Exception) { "" }

    fun repoUrl(settings: Settings): String = "https://github.com/" + settings.updateRepo.trim().trimStart('/')

    fun openInTab(url: String, newTab: Boolean = false) {
        // 默认在当前标签打开；反馈提交等需要保留原网页的场景显式新开标签。
        Tabs.openUrl(url, newTab = newTab)
        Router.clear()
    }
}

@Composable
fun AboutScreen() {
    val ctx = LocalContext.current
    val settings by App.settings.collectAsState()
    val busy by UpdateChecker.busy.collectAsState()
    val scope = rememberCoroutineScope()
    var version by remember { mutableStateOf("") }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var checking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        version = withContext(Dispatchers.IO) { AboutModule.versionName(ctx) }
    }

    fun checkUpdate() {
        if (checking || busy) return
        checking = true
        scope.launch {
            val info = try { UpdateChecker.check(force = true) } catch (_: Exception) { null }
            checking = false
            if (info != null && UpdateChecker.isNewer(info)) {
                update = info
            } else if (info != null) {
                // 查到发行版但版本不比当前新：明确提示已是最新，不能把上一次的网络错误带出来。
                Toasts.show(L("已是最新版本"))
            } else {
                Toasts.show(UpdateChecker.lastError.value ?: L("检查更新失败，请检查网络"))
            }
        }
    }

    val c = colors()
    ModulePage(title = L("关于")) {
        item {
            Column(
                Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                    com.qingfeng.browser.ui.AppIcon(size = 80.dp)
                }
                Spacer(Modifier.height(14.dp))
                QText(L("青枫浏览器"), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                QText(String.format(L("版本 %s"), version), color = c.sub, fontSize = 14.sp)
            }
        }
        item {
            SettingGroup {
                SettingRow(
                    title = L("检查更新"),
                    summary = if (checking || busy) L("正在检查…") else L("检查是否有新版本"),
                    onClick = { checkUpdate() },
                    trailing = { if (checking || busy) Loading(size = 20.dp) else Icon("chevron_right", tint = c.sub, size = 18.dp) },
                )
                Divider()
                SettingRow(
                    title = L("开源仓库"),
                    summary = AboutModule.repoUrl(settings),
                    onClick = { AboutModule.openInTab(AboutModule.repoUrl(settings)) },
                )
                Divider()
                EmailRow(AboutModule.EMAIL)
            }
        }
        item {
            SettingGroup {
                SettingRow(L("隐私政策"), onClick = { Router.push("privacy") })
                Divider()
                SettingRow(L("用户协议"), onClick = { Router.push("terms") })
                Divider()
                SettingRow(L("开源许可"), onClick = { Router.push("licenses") })
            }
        }
        item {
            QText(
                L("青枫浏览器是一款开源的安卓浏览器，基于 Android System WebView。"),
                color = c.sub, fontSize = 12.sp, align = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
            )
        }
    }

    update?.let { info ->
        QDialog(
            onDismiss = { update = null },
            title = String.format(L("发现新版本 %s"), info.versionName.ifBlank { info.tag.removePrefix("v") }),
            buttons = {
                QButton(L("稍后"), { update = null }, Modifier.weight(1f), style = BtnStyle.Outline, fontSize = 14.sp)
                QButton(
                    L("下载"),
                    {
                        update = null
                        try {
                            UpdateChecker.download(ctx, info)
                            Toasts.show(L("正在后台下载，完成后可点击通知安装"))
                        } catch (e: Exception) {
                            Toasts.show(e.message ?: L("下载失败，请稍后重试"))
                        }
                    },
                    Modifier.weight(1f), style = BtnStyle.Primary, fontSize = 14.sp,
                )
            },
        ) {
            QText(L("更新内容"), color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            QText(UpdateChecker.plainNotes(info.notes).ifBlank { L("修复了已知问题并优化了使用体验。") }, fontSize = 14.sp)
        }
    }
}

/** 邮箱：点击复制，长按用邮件应用写邮件 */
@Composable
private fun EmailRow(email: String) {
    val ctx = LocalContext.current
    val c = colors()
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { copyToClipboard(ctx, email) },
                onLongClick = {
                    if (!launchUrlExternal(ctx, "mailto:$email")) Toasts.show(L("没有找到邮件应用"))
                },
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            QText(L("联系邮箱"), fontSize = 15.sp)
            Spacer(Modifier.height(3.dp))
            QText(email, color = c.sub, fontSize = 12.sp)
        }
        Spacer(Modifier.width(8.dp))
        QText(L("点击复制，长按发邮件"), color = c.sub, fontSize = 12.sp)
    }
}