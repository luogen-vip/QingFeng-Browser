package com.qingfeng.browser.features.mcp

import android.content.Context
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread

data class McpStatus(
    val running: Boolean = false,
    val port: Int = 0,
    val addresses: List<String> = emptyList(),
    val message: String = "",
    val connections: Int = 0,
    val log: List<String> = emptyList(),
)

/**
 * JSON-over-TCP 调试接口（非官方 MCP 传输）。每行一个 JSON 对象。
 */
object McpServer {
    private val _status = MutableStateFlow(McpStatus())
    val status: StateFlow<McpStatus> = _status

    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val logLines = object : java.util.LinkedList<String>() {
        override fun add(e: String): Boolean {
            val r = super.add(e)
            while (size > 50) removeFirst()
            return r
        }
    }
    private val clients = Collections.synchronizedSet(java.util.HashSet<Socket>())
    private var generation = 0

    fun start(ctx: Context) {
        if (server != null) return
        val gen = ++generation
        _status.value = _status.value.copy(message = L("正在启动…"), addresses = lanAddresses())
        AppScope.launch(Dispatchers.IO) {
            try {
                // 未设置令牌时自动生成一个，避免调试接口在局域网内裸奔。
                if (App.settings.value.mcpToken.isBlank()) {
                    val t = (1..4).map { java.util.UUID.randomUUID().toString().take(4) }.joinToString("")
                    SettingsStore.update { it.copy(mcpToken = t) }
                    log(L("已自动生成访问令牌，请在局域网调试时使用"))
                }
                val port = App.settings.value.mcpPort.coerceIn(1024, 65535)
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(java.net.InetSocketAddress(port), 8)
                if (gen != generation) {
                    ss.close()
                    return@launch
                }
                server = ss
                _status.value = McpStatus(
                    running = true, port = ss.localPort, addresses = lanAddresses(),
                    message = L("监听中"), connections = 0, log = logLines.toList(),
                )
                log(String.format(L("服务已启动，端口 %d"), ss.localPort))
                acceptThread = thread(name = "mcp-accept", isDaemon = true) {
                    while (!ss.isClosed) {
                        val s = try {
                            ss.accept()
                        } catch (_: Exception) {
                            break
                        }
                        clients.add(s)
                        thread(name = "mcp-client", isDaemon = true) { McpConnection(this@McpServer, s).run() }
                    }
                }
            } catch (e: Exception) {
                server = null
                _status.value = _status.value.copy(running = false, message = L("启动失败：") + (e.message ?: ""), port = 0)
                log(L("启动失败：") + (e.message ?: ""))
            }
        }
    }

    fun stop() {
        generation++
        try {
            server?.close()
        } catch (_: Exception) {
        }
        server = null
        for (s in clients.toTypedArray()) try {
            s.close()
        } catch (_: Exception) {
        }
        clients.clear()
        _status.value = _status.value.copy(running = false, connections = 0, message = L("已停止"))
    }

    /** 打开页面时刷新局域网地址 */
    fun refreshAddresses() {
        _status.value = _status.value.copy(addresses = lanAddresses())
    }

    fun token(): String = App.settings.value.mcpToken

    fun tokenRequired(): Boolean = App.settings.value.mcpToken.isNotBlank()

    fun appVersion(): String = try {
        App.ctx.packageManager.getPackageInfo(App.ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    internal fun connected() {
        _status.value = _status.value.copy(connections = clients.size)
    }

    internal fun disconnected(socket: Socket) {
        clients.remove(socket)
        _status.value = _status.value.copy(connections = clients.size)
    }

    internal fun log(text: String) {
        synchronized(logLines) { logLines.add(fmtTime() + "  " + text) }
        _status.value = _status.value.copy(log = synchronized(logLines) { logLines.toList() })
    }

    private fun fmtTime(): String {
        val c = java.util.Calendar.getInstance()
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), c.get(java.util.Calendar.SECOND))
    }

    fun lanAddresses(): List<String> = try {
        val out = ArrayList<String>()
        val ifs: java.util.Enumeration<NetworkInterface> = NetworkInterface.getNetworkInterfaces() ?: java.util.Collections.emptyEnumeration()
        for (ni in ifs) {
            if (ni.isLoopback || !ni.isUp) continue
            for (a in ni.inetAddresses) {
                if (a is Inet4Address && !a.isLoopbackAddress) out.add(a.hostAddress ?: continue)
            }
        }
        out
    } catch (_: Exception) {
        emptyList()
    }

    /** 生成 24 位十六进制令牌 */
    fun generateToken(): String {
        val b = ByteArray(12)
        java.security.SecureRandom().nextBytes(b)
        return b.joinToString("") { String.format("%02x", it) }
    }

    fun setToken(t: String) {
        SettingsStore.update { it.copy(mcpToken = t.trim()) }
    }
}
