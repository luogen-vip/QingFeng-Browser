package com.qingfeng.browser.features.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.ProxyConfigurator
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.theme.colors

/** HTTP 代理设置。WebView 只支持 HTTP/HTTPS 代理，不支持 SOCKS5。 */
@Composable
fun ProxyScreen() {
    val s by SettingsStore.settings.collectAsState()
    val c = colors()
    var enabled by remember(s.proxyEnabled) { mutableStateOf(s.proxyEnabled) }
    var host by remember(s.proxyHost) { mutableStateOf(s.proxyHost) }
    var port by remember(s.proxyPort) { mutableStateOf(s.proxyPort.toString()) }
    var bypass by remember(s.proxyBypassLocal) { mutableStateOf(s.proxyBypassLocal) }
    BackHandler { Router.pop() }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("HTTP 代理"), { Router.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingGroup(
                title = L("浏览器内 HTTP 代理"),
                footer = L("只对青枫浏览器的网页请求生效，不影响其他 App。WebView 不支持 SOCKS5，也不能自定义 DNS/DoH。"),
            ) {
                SwitchRow(
                    L("启用代理"), enabled,
                    { enabled = it },
                    summary = L("支持 HTTP/HTTPS 代理服务器"),
                )
                Divider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                    QText(L("服务器地址"), fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    QTextField(
                        host, { host = it },
                        placeholder = L("例如 127.0.0.1 或 proxy.example.com"),
                        enabled = enabled,
                        leadingIcon = "globe",
                    )
                    Spacer(Modifier.height(12.dp))
                    QText(L("端口"), fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    QTextField(
                        port, { port = it.filter { ch -> ch.isDigit() }.take(5) },
                        placeholder = "8080",
                        keyboardType = KeyboardType.Number,
                        enabled = enabled,
                        leadingIcon = "number",
                    )
                }
                Divider()
                SwitchRow(
                    L("局域网与本机直连"), bypass,
                    { bypass = it },
                    summary = L("localhost、127.0.0.1 和 *.local 不走代理"),
                    enabled = enabled,
                )
            }

            if (!ProxyConfigurator.supported()) {
                QText(
                    L("当前系统 WebView 不支持代理设置，请先更新 Android System WebView。"),
                    color = c.danger, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                QButton(L("保存并应用"), {
                    val p = port.toIntOrNull()?.coerceIn(1, 65535) ?: 8080
                    val next = s.copy(
                        proxyEnabled = enabled,
                        proxyHost = host.trim(),
                        proxyPort = p,
                        proxyBypassLocal = bypass,
                    )
                    SettingsStore.update { next }
                    val err = ProxyConfigurator.apply(next)
                    if (err.isBlank()) {
                        Toasts.show(if (enabled) L("代理已生效，新打开的网页会走代理") else L("代理已关闭"))
                    } else {
                        Toasts.show(err)
                    }
                }, Modifier.weight(1f), style = BtnStyle.Primary)
                Spacer(Modifier.width(10.dp))
                QButton(L("关闭代理"), {
                    enabled = false
                    val next = s.copy(proxyEnabled = false)
                    SettingsStore.update { next }
                    ProxyConfigurator.apply(next)
                    Toasts.show(L("代理已关闭"))
                }, Modifier.weight(1f), style = BtnStyle.Outline)
            }
        }
    }
}
