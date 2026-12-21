package com.qingfeng.browser.features.mcp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.theme.colors

/** AI 调试接口（JSON over TCP）设置页 */
@Composable
fun McpScreen(args: Map<String, String>) {
    val c = colors()
    val settings by App.settings.collectAsState()
    val st by McpServer.status.collectAsState()
    var showPort by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { McpServer.refreshAddresses() }
    BackHandler { Router.pop() }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("AI 调试接口"), onBack = { Router.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingGroup {
                SwitchRow(
                    L("启用调试接口"), settings.mcpEnabled,
                    { on -> SettingsStore.update { it.copy(mcpEnabled = on) }; if (on) McpServer.start(App.ctx) else McpServer.stop() },
                    summary = L("开启后同一局域网内的 AI 工具可通过 TCP 连接本浏览器，读取标签页、执行脚本。"),
                )
                SettingRow(
                    L("状态"),
                    summary = if (st.running) String.format(L("运行中，端口 %d，当前连接 %d"), st.port, st.connections) else st.message.ifBlank { L("未运行") },
                )
            }
            SettingGroup(title = L("连接")) {
                SettingRow(L("端口"), summary = settings.mcpPort.toString(), onClick = { showPort = true })
                SettingRow(
                    L("访问令牌"),
                    summary = if (settings.mcpToken.isBlank()) L("未设置（任何设备都可直接连接）") else settings.mcpToken,
                    onClick = { showToken = true },
                    trailing = {
                        Row {
                            QText(L("生成"), color = c.primary, fontSize = 13.sp, modifier = Modifier.tap {
                                val t = McpServer.generateToken()
                                McpServer.setToken(t)
                                copyToClipboard(App.ctx, t, "MCP")
                            }.padding(horizontal = 8.dp))
                            QText(L("复制"), color = c.primary, fontSize = 13.sp, modifier = Modifier.tap {
                                if (settings.mcpToken.isBlank()) com.qingfeng.browser.core.Toasts.show(L("未设置令牌"))
                                else copyToClipboard(App.ctx, settings.mcpToken, "MCP")
                            }.padding(start = 8.dp))
                        }
                    },
                )
                if (st.addresses.isEmpty()) {
                    SettingRow(L("本机地址"), summary = L("未连接 Wi-Fi 或局域网"))
                }
                st.addresses.forEach { ip ->
                    val addr = "$ip:${st.port}"
                    SettingRow(ip, summary = addr, onClick = { copyToClipboard(App.ctx, addr, "MCP") }, trailing = {
                        QText(L("复制"), color = c.primary, fontSize = 13.sp)
                    })
                }
            }
            SettingGroup(title = L("使用说明"), footer = L("这是本浏览器自定义的直接 TCP 协议（JSON Lines），并非官方 MCP SDK 的传输方式，需要客户端支持 TCP/stdio 桥接或自行编写适配器。")) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Mono(c, L("协议：每行一个 JSON 对象，UTF-8 编码，响应同样一行一个。"))
                    Spacer(Modifier.height(6.dp))
                    Mono(c, L("设置令牌后，首个请求必须是 auth："))
                    Spacer(Modifier.height(6.dp))
                    Mono(c, """{"id":0,"method":"auth","params":{"token":"<TOKEN>"}}""")
                    Spacer(Modifier.height(6.dp))
                    Mono(c, L("方法：ping, auth, browser.info, tabs.list, tabs.new, tabs.close, tabs.activate, page.navigate, page.eval, page.dom, page.text, page.requests, page.console"))
                    Spacer(Modifier.height(6.dp))
                    Mono(c, """{"id":1,"method":"page.eval","params":{"expression":"document.title"}}""")
                    Spacer(Modifier.height(10.dp))
                    QText(L("示例（Linux / macOS 终端，未设置令牌时省略第一行）："), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Mono(c, """printf '%s\n' '{"id":0,"method":"auth","params":{"token":"<TOKEN>"}}' '{"id":1,"method":"browser.info"}' | nc ${st.addresses.firstOrNull() ?: "<IP>"} ${st.port}""")
                    Spacer(Modifier.height(10.dp))
                    QText(L("HTTP 无关：此接口不使用 HTTP，curl 的 telnet 模式也可："), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Mono(c, """curl -s telnet://${st.addresses.firstOrNull() ?: "<IP>"}:${st.port}""")
                }
            }
            SettingGroup(title = L("客户端配置参考")) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    QText(L("支持自定义命令的 MCP 客户端可配置一个 stdio↔TCP 桥接命令，例如（需要系统安装 ncat/socat）："), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Mono(
                        c,
                        """{
  "mcpServers": {
    "qingfeng-browser": {
      "command": "ncat",
      "args": ["${st.addresses.firstOrNull() ?: "<IP>"}", "${st.port}"]
    }
  }
}""",
                    )
                    Spacer(Modifier.height(6.dp))
                    QText(L("注意：官方 MCP 客户端与服务器之间使用 JSON-RPC 并带初始化握手，本接口不实现该握手；上面的配置仅适用于把标准输入输出原样转发并自行发送本协议 JSON 行的工具。"), color = c.sub, fontSize = 12.sp)
                }
            }
            SettingGroup(title = L("连接日志")) {
                if (st.log.isEmpty()) {
                    QText(L("暂无日志"), color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
                } else {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        st.log.reversed().forEach {
                            Mono(c, it, maxLines = 3)
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showPort) {
        InputDialog(
            title = L("端口"), initial = settings.mcpPort.toString(),
            onConfirm = {
                val p = it.trim().toIntOrNull()
                if (p == null || p !in 1024..65535) {
                    com.qingfeng.browser.core.Toasts.show(L("端口范围为 1024–65535"))
                    return@InputDialog
                }
                SettingsStore.update { s -> s.copy(mcpPort = p) }
                showPort = false
                if (settings.mcpEnabled) {
                    McpServer.stop()
                    McpServer.start(App.ctx)
                }
            },
            onDismiss = { showPort = false },
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
            hint = L("修改后自动重启服务（1024–65535）"),
        )
    }
    if (showToken) {
        InputDialog(
            title = L("访问令牌"), initial = settings.mcpToken,
            onConfirm = { McpServer.setToken(it); showToken = false },
            onDismiss = { showToken = false },
            allowEmpty = true,
            hint = L("留空表示不校验令牌。修改后已建立的连接不受影响，新连接立即生效。"),
        )
    }
}

@Composable
private fun Mono(c: com.qingfeng.browser.ui.theme.C, text: String, maxLines: Int = Int.MAX_VALUE) {
    QText(text, color = c.text, fontSize = 12.sp, maxLines = maxLines)
}
