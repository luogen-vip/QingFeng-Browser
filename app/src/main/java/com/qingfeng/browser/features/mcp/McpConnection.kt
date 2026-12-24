package com.qingfeng.browser.features.mcp

import com.qingfeng.browser.browser.Tab
import com.qingfeng.browser.browser.Tabs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.net.Socket

/**
 * 单个客户端连接：一行一个 JSON 请求，一行一个 JSON 响应（UTF-8）。
 * 所有 Tabs.* 调用都切换到主线程执行；网络读写只在当前 IO 线程进行。
 */
internal class McpConnection(
    private val server: McpServer,
    private val socket: Socket,
) : Runnable {
    private val MAX_LINE_CHARS = 2_000_000
    private var authed = !server.tokenRequired()

    override fun run() {
        server.log("连接来自 " + socket.inetAddress?.hostAddress)
        server.connected()
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 180_000
            val input = socket.getInputStream().bufferedReader(Charsets.UTF_8)
            val out = socket.getOutputStream()
            while (true) {
                val line = input.readLine() ?: break
                if (line.length > MAX_LINE_CHARS) {
                    // 不把超长行塞进 JSONObject/内存；返回错误后继续服务，避免一次异常请求拖垮 MCP。
                    out.write(("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32600,\"message\":\"request too large\"}}\n").toByteArray())
                    out.flush()
                    continue
                }
                if (line.isBlank()) continue
                val req = try {
                    JSONObject(line)
                } catch (_: Exception) {
                    write(out, respond(null, null, "invalid JSON"))
                    continue
                }
                val id: Any = if (req.has("id")) req.get("id") else JSONObject.NULL
                val method = req.optString("method")
                val params = req.optJSONObject("params") ?: JSONObject()
                if (!authed) {
                    if (method != "auth") {
                        write(out, respond(id, null, "unauthorized: the first request must be auth"))
                        break
                    }
                    if (params.optString("token") != server.token()) {
                        write(out, respond(id, null, "invalid token"))
                        break
                    }
                    authed = true
                    write(out, respond(id, true, null))
                    continue
                }
                val resp = try {
                    respond(id, handle(method, params), null)
                } catch (e: Throwable) {
                    respond(id, null, e.message ?: "error")
                }
                write(out, resp)
            }
        } catch (_: Exception) {
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
            server.disconnected(socket)
        }
    }

    private fun respond(id: Any?, result: Any?, error: String?): JSONObject {
        val o = JSONObject()
        o.put("id", id ?: JSONObject.NULL)
        if (error != null) o.put("error", error) else o.put("result", result ?: JSONObject.NULL)
        return o
    }

    /** @return result 值（null 表示未知方法） */
    private fun handle(method: String, p: JSONObject): Any? = when (method) {
        "ping" -> "pong"
        "auth" -> server.token().let { true }
        "browser.info" -> onMain {
            val tabs = Tabs.list()
            JSONObject().put("name", "QingFeng Browser").put("version", server.appVersion())
                .put("tabs", tabs.size).put("currentTabId", Tabs.current?.id ?: JSONObject.NULL)
        }
        "tabs.list" -> onMain {
            val cur = Tabs.current?.id
            JSONArray(Tabs.list().map { t ->
                JSONObject().put("id", t.id).put("title", t.title).put("url", t.url)
                    .put("incognito", t.incognito).put("active", t.id == cur)
            })
        }
        "tabs.new" -> onMain {
            val url = p.optString("url")
            val before = Tabs.list().map { it.id }.toSet()
            Tabs.openUrl(url.ifBlank { "about:blank" }, newTab = true)
            (Tabs.list().map { it.id }.toSet() - before).firstOrNull() ?: Tabs.current?.id
        }
        "tabs.close" -> onMain {
            val id = p.optInt("id", -1)
            if (Tabs.list().none { it.id == id }) throw IllegalArgumentException("tab not found: $id")
            Tabs.closeTab(id)
            true
        }
        "tabs.activate" -> onMain {
            val id = p.optInt("id", -1)
            if (Tabs.list().none { it.id == id }) throw IllegalArgumentException("tab not found: $id")
            Tabs.selectTab(id)
            true
        }
        "page.navigate" -> onMain {
            val url = p.optString("url")
            if (url.isBlank()) throw IllegalArgumentException("url required")
            resolveTab(p)?.let { Tabs.selectTab(it.id) }
            Tabs.openUrl(url, newTab = false)
            true
        }
        "page.eval" -> {
            val expr = p.optString("expression")
            if (expr.length > 200_000) throw IllegalArgumentException("expression too large (max 200 KB)")
            eval(resolveTab(p)?.id, expr)
        }
        "page.dom" -> cap(evalText(resolveTab(p)?.id, "document.documentElement.outerHTML"), 2_000_000)
        "page.text" -> cap(evalText(resolveTab(p)?.id, "document.body ? document.body.innerText : ''"), 1_000_000)
        "page.requests" -> onMain {
            val items = (resolveTab(p)?.page?.requests?.toList() ?: emptyList<com.qingfeng.browser.browser.NetEntry>()).takeLast(500)
            JSONArray(items.map { e ->
                JSONObject().put("time", e.time).put("method", e.method).put("url", e.url).put("type", e.type)
            })
        }
        "page.console" -> onMain { JSONArray((resolveTab(p)?.page?.console?.toList() ?: emptyList<String>()).takeLast(500)) }
        else -> null
    }

    private fun resolveTab(p: JSONObject): Tab? =
        Tabs.all().firstOrNull { it.id == p.optInt("tabId", -1) } ?: Tabs.current

    /** evaluateJavascript 返回 JSON 编码的文本，这里还原成值 */
    private fun eval(id: Int?, js: String): Any? {
        if (id == null) throw IllegalStateException("no tab")
        val raw = runBlocking { withContext(Dispatchers.Main) { Tabs.evalJs(id, js) } } ?: return JSONObject.NULL
        val v = try {
            JSONArray("[$raw]").opt(0)
        } catch (_: Exception) {
            return raw
        }
        return v ?: JSONObject.NULL
    }

    private fun evalText(id: Int?, js: String): String = (eval(id, js) as? String) ?: ""

    private fun cap(s: String, max: Int): String = if (s.length > max) s.substring(0, max) else s

    private fun <T> onMain(block: () -> T): T = runBlocking { withContext(Dispatchers.Main) { block() } }

    private fun write(out: OutputStream, obj: JSONObject) {
        server.log("→ " + obj.toString().take(300))
        val bytes = (obj.toString() + "\n").toByteArray(Charsets.UTF_8)
        synchronized(out) {
            out.write(bytes)
            out.flush()
        }
    }
}
