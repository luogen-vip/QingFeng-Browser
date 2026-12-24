package com.qingfeng.browser.core

import android.webkit.WebView
import kotlinx.coroutines.flow.MutableSharedFlow
import java.util.concurrent.CopyOnWriteArrayList

/** 网页通过桥发来的消息 */
data class WebMsg(
    val tabId: Int,
    val type: String,
    /** JSON 字符串 */
    val data: String,
    val url: String,
    val incognito: Boolean,
    /** 发起消息的用户脚本 id；普通页面脚本为 -1 */
    val script: Long = -1,
    /** 用户脚本一次性令牌，原生侧用它校验消息来源和页面 */
    val token: String = "",
)

/**
 * 页面脚本注入点。各功能模块注册脚本，由标签页在加载前/加载后统一注入。
 * 注入函数接收当前页面 URL，返回要执行的 JS（不需要注入时返回 null）。
 * 脚本内可使用 `window.QF.postMessage(JSON.stringify({type:"xxx", data:{...}}))` 向原生发送消息，
 * 原生侧通过 [WebMessages.flow] 订阅。
 */
object PageScripts {
    val start = CopyOnWriteArrayList<(String) -> String?>()
    val end = CopyOnWriteArrayList<(String) -> String?>()
}

object WebMessages {
    val flow = MutableSharedFlow<WebMsg>(extraBufferCapacity = 512)

    const val BRIDGE_NAME = "QFNative"

    /** 注入到页面最前面的桥定义 */
    const val BRIDGE_JS = "window.QF=window.QF||{};if(!window.QF.postMessage)window.QF.postMessage=function(s){try{QFNative.post(String(s))}catch(e){}};if(!window.QF.post)window.QF.post=function(s){try{QFNative.post(String(s))}catch(e){}};"
}

fun WebView.evalJs(js: String) {
    try {
        evaluateJavascript(js, null)
    } catch (_: Exception) { }
}

/** 把任意文本安全地放进 JS 字符串字面量 */
fun jsString(s: String?): String {
    val sb = StringBuilder("\"")
    s?.forEach { ch ->
        when (ch) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '<' -> sb.append("\\u003c")
            else -> if (ch.code < 0x20) sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
        }
    }
    sb.append("\"")
    return sb.toString()
}
