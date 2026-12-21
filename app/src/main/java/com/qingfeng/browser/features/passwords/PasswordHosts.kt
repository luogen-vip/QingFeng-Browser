package com.qingfeng.browser.features.passwords

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors

/** 需要系统锁屏验证时先验证，设备未设置锁屏则直接通过 */
@Composable
fun rememberDeviceAuth(title: String, onSuccess: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = pending
        pending = null
        if (r.resultCode == Activity.RESULT_OK) cb?.invoke()
    }
    return {
        val km = ctx.getSystemService(KeyguardManager::class.java)
        if (km == null || !km.isDeviceSecure) {
            onSuccess()
        } else {
            pending = onSuccess
            val intent = try { km.createConfirmDeviceCredentialIntent(title, L("验证后查看密码")) } catch (_: Exception) { null }
            if (intent == null) {
                pending = null
                onSuccess()
            } else {
                try { launcher.launch(intent) } catch (_: Exception) { pending = null; onSuccess() }
            }
        }
    }
}

@Composable
private fun PromptCard(content: @Composable () -> Unit) {
    val c = colors()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 12.dp)
                .padding(bottom = 8.dp)
                .navigationBarsPadding()
                .shadow(12.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(c.card)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) { content() }
    }
}

@Composable
private fun KeyTile() {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(colors().chip),
        contentAlignment = Alignment.Center,
    ) { Icon("key", tint = colors().primary, size = 18.dp) }
}

/** 登录后弹出“是否保存密码”卡片；放在根布局覆盖层 */
@Composable
fun SavePasswordHost() {
    val prompt by PasswordAutofill.savePrompt.collectAsState()
    val currentTab by Tabs.currentId.collectAsState()
    val p = prompt ?: return
    if (currentTab != p.tabId) return
    val c = colors()
    var editUser by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    PromptCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            KeyTile()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                QText(L("是否保存该网站密码？"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                QText(p.host, color = c.sub, fontSize = 12.sp, maxLines = 1)
            }
            QIconButton("more", { menu = true }, size = 32.dp, iconSize = 18.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(c.field)
                .tap { editUser = true }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon("user", tint = c.sub, size = 16.dp)
            Spacer(Modifier.width(8.dp))
            QText(p.username.ifBlank { L("未识别到用户名，点击编辑") }, color = if (p.username.isBlank()) c.sub else c.text, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
            QText(L("编辑"), color = c.primary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QButton(L("不保存"), { PasswordAutofill.dismissSave() }, Modifier.weight(1f), style = BtnStyle.Outline, height = 38.dp)
            QButton(L("保存"), { PasswordAutofill.save() }, Modifier.weight(1f), style = BtnStyle.Primary, height = 38.dp)
        }
    }
    if (editUser) {
        InputDialog(
            title = L("用户名"), initial = p.username, onConfirm = { PasswordAutofill.editSaveUsername(it.trim()); editUser = false },
            onDismiss = { editUser = false }, placeholder = L("用户名 / 手机号 / 邮箱"), allowEmpty = true,
        )
    }
    if (menu) {
        ListMenu(
            listOf(MenuEntry("logout", L("永不保存此网站的密码"), { PasswordAutofill.neverForHost() }, danger = true)),
            onDismiss = { menu = false },
        )
    }
}

/** 已保存账号的自动填充卡片；放在根布局覆盖层 */
@Composable
fun AutoFillHost() {
    val fill by PasswordAutofill.fillPrompt.collectAsState()
    val form by PasswordAutofill.formFillPrompt.collectAsState()
    val currentTab by Tabs.currentId.collectAsState()
    val f = fill
    if (f != null && currentTab == f.tabId) {
        val c = colors()
        PromptCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KeyTile()
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    QText(L("填入已保存的账号"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    QText(f.host, color = c.sub, fontSize = 12.sp, maxLines = 1)
                }
                QIconButton("close", { PasswordAutofill.dismissFill(f.key) }, size = 32.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(6.dp))
            f.logins.take(4).forEach { (id, username) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).tap { PasswordAutofill.fill(f.tabId, id) }.padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon("user", tint = c.sub, size = 16.dp)
                    Spacer(Modifier.width(10.dp))
                    QText(username.ifBlank { L("(无用户名)") }, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    QText("••••••••", color = c.sub, fontSize = 14.sp)
                    Spacer(Modifier.width(6.dp))
                    Icon("chevron_right", tint = c.sub, size = 16.dp)
                }
            }
        }
    }
    val ff = form
    if (ff != null && currentTab == ff.tabId) {
        val c = colors()
        PromptCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(c.chip), contentAlignment = Alignment.Center) {
                    Icon("idcard", tint = c.primary, size = 18.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    QText(L("一键填入表单信息"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    QText(ff.host, color = c.sub, fontSize = 12.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    QText(ff.fields.keys.joinToString(" · ") { FormData.labelOf(it) }, color = c.sub, fontSize = 11.sp, maxLines = 1)
                }
                QIconButton("close", { PasswordAutofill.dismissFormFill(ff.key) }, size = 32.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            QButton(L("填入"), { PasswordAutofill.fillForm(ff.tabId) }, Modifier.fillMaxWidth(), style = BtnStyle.Primary, height = 38.dp, icon = "edit")
        }
    }
}
