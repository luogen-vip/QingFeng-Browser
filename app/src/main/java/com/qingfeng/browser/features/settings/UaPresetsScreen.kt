package com.qingfeng.browser.features.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.theme.colors

data class UaPreset(val name: String, val ua: String, val desktop: Boolean = false)

val UA_PRESETS = listOf(
    UaPreset("Android Chrome（手机）", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"),
    UaPreset("iPhone Safari（手机）", "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1"),
    UaPreset("Android Firefox（手机）", "Mozilla/5.0 (Android 14; Mobile; rv:124.0) Gecko/124.0 Firefox/124.0"),
    UaPreset("Windows Chrome（电脑）", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36", true),
    UaPreset("Windows Edge（电脑）", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36 Edg/122.0.0.0", true),
    UaPreset("macOS Safari（电脑）", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15", true),
    UaPreset("macOS Chrome（电脑）", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36", true),
)

/** 高级浏览器标识预设（route "ua_presets"） */
@Composable
fun UaPresetsScreen() {
    BackHandler { Router.pop() }
    val s by SettingsStore.settings.collectAsState()
    val c = colors()
    // 点击后先用本地值立即刷新，不必等设置流/页面重新进入。
    var justSelected by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("浏览器标识预设"), { Router.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingGroup(
                title = L("手机 UA"),
                footer = L("部分网站会按 UA 返回手机版页面。切换后新打开的网页生效，已打开页面会自动刷新。"),
            ) {
                UA_PRESETS.filterNot { it.desktop }.forEachIndexed { i, p ->
                    if (i > 0) Divider()
                    UaRow(L(p.name), p.ua, justSelected == p.ua || (s.userAgentMode == "custom" && s.customUA == p.ua && !s.desktopMode)) {
                        justSelected = p.ua
                        applyUaPreset(p)
                    }
                }
            }
            SettingGroup(title = L("电脑 UA")) {
                UA_PRESETS.filter { it.desktop }.forEachIndexed { i, p ->
                    if (i > 0) Divider()
                    UaRow(L(p.name), p.ua, justSelected == p.ua || (s.userAgentMode == "custom" && s.customUA == p.ua && s.desktopMode)) {
                        justSelected = p.ua
                        applyUaPreset(p)
                    }
                }
            }
            SettingGroup(title = L("当前生效")) {
                SettingRow(
                    L("当前标识"),
                    summary = if (justSelected.isNotBlank()) justSelected else Http.ua(),
                )
                Divider()
                SettingRow(L("恢复自动识别"), summary = L("按手机/电脑模式自动选择内置 UA"), onClick = {
                    justSelected = ""
                    SettingsStore.update { it.copy(userAgentMode = if (it.desktopMode) "desktop" else "mobile", customUA = "") }
                    com.qingfeng.browser.browser.Engine.applyRuntimeSettings()
                    Toasts.show(L("已恢复自动识别"))
                })
            }
            QText(
                L("提示：网站可能同时检测屏幕尺寸、语言等信息，UA 只能改变它看到的浏览器身份，不能保证所有网站都切换成功。"),
                color = c.sub, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun UaRow(name: String, ua: String, selected: Boolean, onClick: () -> Unit) {
    SettingRow(
        title = name,
        summary = if (selected) L("当前使用") else ua.take(72) + if (ua.length > 72) "…" else "",
        onClick = onClick,
        trailing = { QText(if (selected) "✓" else "", color = colors().primary, fontSize = 16.sp) },
    )
}

fun applyUaPreset(p: UaPreset) {
    SettingsStore.update { it.copy(userAgentMode = "custom", customUA = p.ua, desktopMode = p.desktop) }
    com.qingfeng.browser.browser.Engine.applyRuntimeSettings()
    Toasts.show(L("已切换为 %s").format(p.name))
}
