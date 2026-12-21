package com.qingfeng.browser.features.backup

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.*
import com.qingfeng.browser.features.profile.ModulePage
import com.qingfeng.browser.ui.*
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object BackupModule {
    fun init(ctx: Context) {
        Router.register("backup") { BackupScreen() }
    }
}

@Composable
fun BackupScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(0) }                 // 0 导出 / 1 导入
    var checked by remember { mutableStateOf(Part.values().map { it.key }.toSet()) }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var importPass by remember { mutableStateOf("") }
    var parsed by remember { mutableStateOf<ParsedBackup?>(null) }
    var importChecked by remember { mutableStateOf(setOf<String>()) }
    var result by remember { mutableStateOf<String?>(null) }
    var resultTitle by remember { mutableStateOf("") }

    fun message(t: String, m: String) { resultTitle = t; result = m }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val parts = Part.values().filter { it.key in checked }
        val passphrase = pass.takeIf { parts.any { it.needsPass } }
        busy = true
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) { BackupEngine.export(ctx, uri, parts, passphrase) }
                if (r.skipped > 0) message(L("导出完成"), String.format(L("已导出 %d 项数据。有 %d 条密码或表单数据因在本机无法解密而未包含在备份中。"), r.parts.size, r.skipped))
                else Toasts.show(L("备份已导出"))
            } catch (e: Exception) {
                Toasts.show(e.message ?: L("导出失败，请换个位置重试"))
            } finally {
                busy = false
            }
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val p = withContext(Dispatchers.IO) { BackupEngine.read(ctx, uri) }
                if (p.parts.isEmpty()) throw BackupFormatException(L("备份文件中没有可恢复的数据"))
                parsed = p
                importChecked = p.parts.toSet()
                importPass = ""
                mode = 1
            } catch (e: Exception) {
                Toasts.show(e.message ?: L("无法读取这个文件"))
            } finally {
                busy = false
            }
        }
    }

    ModulePage(title = L("备份与恢复")) {
        item {
            Segmented(
                listOf(L("导出备份"), L("从备份恢复")), mode,
                onSelect = { i -> mode = i; if (i == 1 && parsed == null) importer.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        if (mode == 0) {
            item {
                QText(
                    L("把选中的数据保存为一个备份文件，可以存到网盘或发送到其它设备，再用“从备份恢复”导入。"),
                    color = colors().sub, fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                )
            }
            item {
                SettingGroup(title = L("选择要备份的内容")) {
                    Part.values().forEachIndexed { i, p ->
                        PartCheckRow(L(p.label), p.key in checked, p.needsPass) { on ->
                            checked = if (on) checked + p.key else checked - p.key
                        }
                        if (i < Part.values().lastIndex) Divider(indent = 48.dp)
                    }
                }
            }
            if (Part.values().any { it.needsPass && it.key in checked }) {
                item {
                    SettingGroup(title = L("加密口令"), footer = L("密码和表单数据会先用口令加密再写入备份。口令不会保存在任何地方，忘记后无法恢复这部分数据。")) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            QTextField(pass, { pass = it }, placeholder = L("设置口令（至少 4 位）"), isPassword = true)
                            QTextField(pass2, { pass2 = it }, placeholder = L("再次输入口令"), isPassword = true)
                        }
                    }
                }
            }
            item {
                QButton(
                    L("导出备份"),
                    {
                        val needPass = Part.values().any { it.needsPass && it.key in checked }
                        when {
                            checked.isEmpty() -> Toasts.show(L("请至少选择一项"))
                            needPass && (pass.length < 4 || pass != pass2) -> Toasts.show(L("两次输入的口令不一致或少于 4 位"))
                            else -> exporter.launch("qingfeng_backup_${BackupEngine.dateStamp()}.zip")
                        }
                    },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    style = BtnStyle.Primary, icon = "export", enabled = !busy,
                )
            }
        } else {
            val p = parsed
            if (p != null) {
                item {
                    QText(
                        String.format(L("备份时间：%s，来自版本 %s"), fmtTime(p.time), p.appVersion.ifBlank { "-" }),
                        color = colors().sub, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
                item {
                    SettingGroup(title = L("选择要恢复的内容")) {
                        Part.values().filter { it.key in p.parts }.forEachIndexed { i, part ->
                            PartCheckRow(L(part.label), part.key in importChecked, part.key in p.encrypted) { on ->
                                importChecked = if (on) importChecked + part.key else importChecked - part.key
                            }
                            if (i < p.parts.size - 1) Divider(indent = 48.dp)
                        }
                    }
                }
                val needPass = p.encrypted.any { it in importChecked }
                if (needPass) {
                    item {
                        SettingGroup(title = L("输入备份时设置的口令")) {
                            QTextField(
                                importPass, { importPass = it }, Modifier.fillMaxWidth().padding(16.dp),
                                placeholder = L("口令"), isPassword = true,
                            )
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QButton(L("选择其它文件"), { importer.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, Modifier.weight(1f), enabled = !busy)
                        QButton(
                            L("开始恢复"),
                            {
                                val parts = Part.values().filter { it.key in importChecked }
                                if (parts.isEmpty()) { Toasts.show(L("请至少选择一项")); return@QButton }
                                busy = true
                                scope.launch {
                                    try {
                                        val res = withContext(Dispatchers.IO) { BackupEngine.import(p, parts, importPass.takeIf { needPass }) }
                                        message(L("恢复完成"), BackupEngine.summary(res))
                                    } catch (e: BackupCrypto.WrongPassphraseException) {
                                        Toasts.show(L("口令不正确，或备份文件已损坏"))
                                    } catch (e: Exception) {
                                        Toasts.show(e.message ?: L("恢复失败"))
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            Modifier.weight(1f), style = BtnStyle.Primary, enabled = !busy && (!needPass || importPass.isNotEmpty()),
                        )
                    }
                }
            }
        }
        if (busy) item {
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Loading()
                Spacer(Modifier.width(10.dp))
                QText(L("正在处理…"), color = colors().sub, fontSize = 14.sp)
            }
        }
        item { Spacer(Modifier.height(30.dp)) }
    }

    result?.let { text ->
        QDialog(
            onDismiss = { result = null },
            title = resultTitle,
            buttons = { QButton(L("确定"), { result = null }, Modifier.fillMaxWidth(), style = BtnStyle.Primary) },
        ) {
            QText(text, fontSize = 14.sp)
        }
    }
}

@Composable
private fun PartCheckRow(label: String, checked: Boolean, locked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().tap { onChange(!checked) }.padding(start = 16.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QCheck(checked, null)
        Spacer(Modifier.width(14.dp))
        QText(label, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (locked) {
            Icon("lock", tint = colors().sub, size = 16.dp)
            Spacer(Modifier.width(4.dp))
            QText(L("已加密"), color = colors().sub, fontSize = 12.sp)
        }
    }
}

