package com.qingfeng.browser.features.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.features.profile.ModulePage
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.launch

/** 独立的“检查更新”页，不再借用关于页，避免返回栈串页。 */
@Composable
fun UpdateScreen() {
    val ctx = LocalContext.current
    val c = colors()
    val busy by UpdateChecker.busy.collectAsState()
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var checkedOnce by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun doCheck() {
        if (busy) return
        scope.launch {
            error = null
            info = UpdateChecker.check(force = true)
            checkedOnce = true
            // 只有“确实拿到了发行版”才算检查成功；网络失败不能显示成“已是最新版本”。
            if (info == null) {
                error = UpdateChecker.lastError.value ?: L("检查更新失败，请检查网络")
                Toasts.show(error!!)
            }
        }
    }

    LaunchedEffect(Unit) { doCheck() }

    ModulePage(title = L("检查更新")) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Card(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                    QText(L("青枫浏览器"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    QText(L("当前版本：%s").format(UpdateChecker.currentVersion()), color = c.sub, fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    Row {
                        QButton(
                            if (busy) L("正在检查…") else L("检查更新"),
                            { doCheck() },
                            Modifier.weight(1f),
                            style = BtnStyle.Primary,
                            enabled = !busy,
                            icon = if (busy) null else "update",
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (busy && !checkedOnce) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp)) {
                        Loading(size = 20.dp)
                        Spacer(Modifier.width(10.dp))
                        QText(L("正在连接 GitHub 检查最新版本…"), color = c.sub, fontSize = 13.sp)
                    }
                }

                val i = info
                if (i != null && UpdateChecker.isNewer(i)) {
                    Card(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                        QText(String.format(L("发现新版本 %s"), i.versionName.ifBlank { i.tag }), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        QText(UpdateChecker.plainNotes(i.notes).ifBlank { L("修复了已知问题并优化了使用体验。") }, color = c.sub, fontSize = 13.sp, maxLines = 12)
                        Spacer(Modifier.height(14.dp))
                        QButton(L("下载更新"), {
                            try {
                                UpdateChecker.download(ctx, i)
                                Toasts.show(L("正在后台下载，完成后可点击通知安装"))
                            } catch (e: Exception) {
                                Toasts.show(e.message ?: L("下载失败，请稍后重试"))
                            }
                        }, Modifier.fillMaxWidth(), style = BtnStyle.Primary)
                        Spacer(Modifier.height(8.dp))
                        QButton(L("查看发布页"), { UpdateChecker.openReleasePage(i) }, Modifier.fillMaxWidth(), style = BtnStyle.Outline)
                    }
                } else if (checkedOnce && !busy && error == null) {
                    Card(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(18.dp)) {
                        QText(L("已是最新版本"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        QText(L("当前已安装最新版本，无需更新。"), color = c.sub, fontSize = 13.sp)
                    }
                }

                if (!busy && error != null) {
                    Spacer(Modifier.height(10.dp))
                    QText(error!!, color = c.danger, fontSize = 13.sp)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
