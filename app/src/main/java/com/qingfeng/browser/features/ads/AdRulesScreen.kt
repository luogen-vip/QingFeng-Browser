package com.qingfeng.browser.features.ads

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.App
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.browser.SiteIcon
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** 广告拦截规则页 */
@Composable
fun AdRulesScreen(args: Map<String, String>) {
    val c = colors()
    val ctx = LocalContext.current
    val total by AdBlocker.blockedTotal.collectAsState()
    val session by AdBlocker.blockedThisSession.collectAsState()
    val files by AdBlocker.userRuleFiles.collectAsState()
    val ruleCount by AdBlocker.ruleCount.collectAsState()
    val malwareCount by MalwareGuard.count.collectAsState()
    val recent by AdBlocker.recent.collectAsState()
    var loading by remember { mutableStateOf(!AdBlocker.loaded()) }
    var stats by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    var fileList by remember { mutableStateOf<List<File>>(emptyList()) }
    var deleteTarget by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) {
        while (!AdBlocker.loaded()) {
            delay(200)
        }
        loading = false
    }
    LaunchedEffect(files, total) {
        stats = AdBlocker.dailyStats(30)
        fileList = (AdBlocker.rulesDir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".txt", true) } ?: emptyArray())
            .sortedBy { it.name }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        var name = uri.lastPathSegment ?: "user_rules.txt"
        ctx.contentResolver.query(uri, null, null, null, null)?.use { cur ->
            if (cur.moveToFirst()) {
                val idx = cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cur.getString(idx)?.let { name = it }
            }
        }
        AppScope.launch {
            val r = AdBlocker.importFile(ctx, uri, name)
            r.fold(
                onSuccess = {
                    Toasts.show(L("已导入规则文件"))
                    AdBlocker.reloadCustomRules()
                },
                onFailure = { Toasts.show(L("导入失败：") + (it.message ?: "")) },
            )
        }
    }

    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("广告拦截"), onBack = { Router.pop() })

        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Card(Modifier.fillMaxWidth().padding(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatBlock(L("累计拦截"), total.toString(), Modifier.weight(1f))
                        StatBlock(L("本次运行"), session.toString(), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    QText(
                        if (loading) L("规则加载中，加载完成前不会拦截任何请求…")
                        else String.format(L("已加载 %d 条规则，恶意站点名单 %d 条"), ruleCount, malwareCount),
                        color = c.sub, fontSize = 12.sp,
                    )
                }
            }
            item {
                SettingGroup(title = String.format(L("最近拦截明细（%d）"), recent.size)) {
                    if (recent.isEmpty()) {
                        QText(L("本次运行还没有拦截记录；浏览带广告的网页后再回来查看。"), color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
                    } else {
                        recent.take(30).forEach { hit ->
                            Column(
                                Modifier.fillMaxWidth().tap { copyToClipboard(ctx, hit.url, L("广告地址")) }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    SiteIcon("https://" + hit.pageHost, 18.dp)
                                    Spacer(Modifier.width(6.dp))
                                    QText(
                                        hit.pageHost.ifBlank { L("未知网站") } + " · " + hit.resourceType.ifBlank { "other" },
                                        color = c.sub, fontSize = 11.sp, maxLines = 1, modifier = Modifier.weight(1f),
                                    )
                                    QText(
                                        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(hit.time)),
                                        color = c.sub, fontSize = 10.sp,
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                QText(hit.url, fontSize = 12.sp, maxLines = 2)
                            }
                            Divider(Modifier.padding(start = 16.dp))
                        }
                        QText(L("点按任意一条可复制广告地址；只保留本次运行最近 200 条。"), color = c.sub, fontSize = 11.sp, modifier = Modifier.padding(16.dp))
                    }
                }
            }
            item {
                SettingGroup(title = L("用户规则")) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        QText(
                            L("支持 Adblock 语法：||domain^ 拦截整个域名，@@||domain^ 放行例外；也支持 hosts 格式（每行 0.0.0.0 domain 或 127.0.0.1 domain）以及每行一个纯域名。用户规则为追加，不会覆盖内置规则。"),
                            color = c.sub, fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            QButton(L("导入规则文件"), { picker.launch(arrayOf("*/*")) }, Modifier.weight(1f), style = BtnStyle.Primary, icon = "import")
                            QButton(L("打开规则目录"), {
                                val dir = AdBlocker.rulesDir(ctx)
                                copyToClipboard(ctx, dir.absolutePath, L("规则目录"))
                            }, Modifier.weight(1f), icon = "folder")
                        }
                        Spacer(Modifier.height(4.dp))
                        QText(String.format(L("用户规则文件数：%d"), files), color = c.sub, fontSize = 12.sp)
                    }
                }
            }
            if (fileList.isEmpty()) {
                item { EmptyView(L("尚未导入自定义规则文件")) }
            } else {
                items(fileList, key = { it.absolutePath }) { f ->
                    val len = f.length()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(12.dp)).background(c.card).padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QText(f.name, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1)
                        QText(android.text.format.Formatter.formatShortFileSize(ctx, len), color = c.sub, fontSize = 12.sp)
                        QIconButton("trash", { deleteTarget = f }, tint = c.danger)
                    }
                }
            }
            item {
                SettingGroup(title = L("最近 30 天拦截统计")) {
                    if (stats.isEmpty()) {
                        QText(L("暂无数据"), color = c.sub, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                    } else {
                        stats.reversed().forEach { (day, n) ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                QText(day, fontSize = 14.sp)
                                Spacer(Modifier.width(12.dp))
                                Box2(Modifier.weight(1f), n, stats.maxOf { it.second })
                                Spacer(Modifier.width(12.dp))
                                QText(n.toString(), color = c.sub, fontSize = 13.sp, align = androidx.compose.ui.text.style.TextAlign.End)
                            }
                        }
                    }
                }
                SettingGroup(footer = L("统计口径：每次因规则被拦截的请求计 1 次；内置规则来自 EasyList 与 EasyList China，恶意站点名单来自 Phishing Army 等公开名单。")) { }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    deleteTarget?.let { f ->
        ConfirmDialog(
            title = L("删除规则文件"),
            message = String.format(L("确定删除“%s”吗？"), f.name),
            onConfirm = {
                if (AdBlocker.deleteUserFile(f)) {
                    Toasts.show(L("已删除"))
                    AdBlocker.reloadCustomRules()
                }
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null },
            danger = true,
        )
    }
}

@Composable
private fun StatBlock(label: String, value: String, modifier: Modifier = Modifier) {
    val c = colors()
    Column(modifier) {
        QText(value, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = c.primary)
        Spacer(Modifier.height(2.dp))
        QText(label, color = c.sub, fontSize = 12.sp)
    }
}

@Composable
private fun Box2(modifier: Modifier, value: Long, max: Long) {
    val c = colors()
    val f = if (max <= 0) 0f else (value.toFloat() / max).coerceIn(0.04f, 1f)
    Row(modifier.height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.field)) {
        Spacer(Modifier.fillMaxWidth(f).height(6.dp).background(c.primary, RoundedCornerShape(3.dp)))
    }
}
