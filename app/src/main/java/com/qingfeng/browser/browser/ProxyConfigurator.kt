package com.qingfeng.browser.browser

import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Settings
import java.net.URI

/**
 * WebView 的 HTTP 代理。
 *
 * 说明：这是 Chromium WebView 提供的“浏览器内代理”，不是 VPN，也不能代理其他 App。
 * WebView 的 ProxyConfig 只支持 HTTP/HTTPS 代理规则，不支持 SOCKS5；
 * 因此这里不会把 SOCKS5 标记为可用，避免用户开了却完全无效。
 */
object ProxyConfigurator {
    fun supported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    /** 返回空字符串表示成功；否则返回给用户看的原因。 */
    fun apply(s: Settings = App.settings.value): String {
        if (!supported()) return "当前系统 WebView 不支持代理设置，请更新 Android System WebView"
        val executor = ContextCompat.getMainExecutor(App.ctx)
        if (!s.proxyEnabled) {
            ProxyController.getInstance().clearProxyOverride(executor) { }
            return ""
        }
        val (host, inlinePort) = normalizeHost(s.proxyHost)
        if (host.isBlank()) return "请填写代理服务器地址"
        val port = inlinePort ?: s.proxyPort
        if (port !in 1..65535) return "代理端口应在 1~65535 之间"
        val builder = ProxyConfig.Builder().addProxyRule("$host:$port")
        if (s.proxyBypassLocal) {
            builder.addBypassRule("localhost")
            builder.addBypassRule("127.0.0.1")
            builder.addBypassRule("*.local")
        }
        ProxyController.getInstance().setProxyOverride(builder.build(), executor) { }
        return ""
    }

    private fun normalizeHost(raw: String): Pair<String, Int?> {
        var h = raw.trim()
        if (h.isEmpty()) return "" to null
        var inline: Int? = null
        // 允许用户直接粘贴 http://host:port，避免把协议当成主机名。
        if (h.contains("://")) {
            h = try {
                val u = URI(h)
                inline = u.port.takeIf { it in 1..65535 }
                u.host ?: h.substringAfter("://").substringBefore("/")
            } catch (_: Exception) {
                h.substringAfter("://").substringBefore("/")
            }
        }
        h = h.removePrefix("http://").removePrefix("https://").substringBefore("/")
        // 如果用户把端口也写进地址栏，以地址里的端口为准，避免拼出 host:8080:8080。
        val parts = h.split(":", limit = 2)
        return parts[0] to (inline ?: parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..65535 })
    }
}
