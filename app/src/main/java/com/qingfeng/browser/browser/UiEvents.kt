package com.qingfeng.browser.browser

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.ArrayDeque
import java.util.function.BiConsumer
import java.util.function.Consumer

/**
 * 网页运行过程中需要用户决定的事件。内核只负责发布，界面层（BrowserScreen）负责展示。
 */
object UiEvents {
    /** 网页 alert / confirm / prompt */
    class JsDialogReq(
        val tabId: Int,
        val kind: String,               // alert | confirm | prompt
        val title: String,
        val message: String,
        val defaultValue: String?,
        val result: JsResult?,
        val prompt: JsPromptResult?,
        /** 满天星内核：弹窗结果直接回填 Gecko 的 PromptResponse */
        val gecko: BiConsumer<Boolean, String>? = null,
    )

    class PermReq(
        val tabId: Int,
        val kind: String,               // location | camera | microphone | notifications
        val host: String,
        val url: String,
        val geo: GeolocationPermissions.Callback?,
        val request: PermissionRequest?,
        /** 返回给页面的通知权限结果 */
        val onNotifResult: ((String) -> Unit)? = null,
        /** 满天星内核权限结果（allow / deny），由 Gecko 的异步回调消费 */
        val gecko: Consumer<String>? = null,
    )

    /**
     * 外部打开请求。必须保留解析后的 Intent：intent:// 链接里带着 package/scheme 等信息，
     * 如果确认弹窗里只用原始 URL 重建 ACTION_VIEW，淘宝等应用会被误判为“没有应用可打开”。
     */
    class ExternalReq(
        val url: String,
        val label: String,
        val icon: Bitmap?,
        val pkg: String?,
        val intent: Intent? = null,
    )

    class ContextReq(
        val tabId: Int,
        val kind: String,               // link | image | imagelink | text
        val url: String,
        val src: String,
        val text: String,
        val title: String,
    )

    class VideoMenuReq(val tabId: Int, val url: String, val pageUrl: String, val title: String)

    class ClipboardReq(
        val tabId: Int,
        val id: String,
        val host: String,
        val url: String,
        val result: (String?, Boolean) -> Unit,
    )

    class ChooserReq(val tabId: Int, val cb: ValueCallback<Array<Uri>>, val multiple: Boolean, val acceptTypes: String)

    /** 网页里直接打开 .user.js 时，识别到元数据后询问是否安装。 */
    class CopyLinkReq(val url: String, val title: String)

    class DomainWarnReq(
        val tabId: Int,
        val from: String,
        val to: String,
        val onContinue: () -> Unit,
    )

    class ScriptInstallReq(
        val tabId: Int,
        val source: String,
        val name: String,
        val description: String,
        val matches: List<String>,
    )

    /** 恶意网址 / 证书错误 拦截页 */
    class WarningReq(val tabId: Int, val kind: String, val url: String, val detail: String, val onProceed: (() -> Unit)?)

    val jsDialog = MutableStateFlow<JsDialogReq?>(null)
    private val jsQueue = ArrayDeque<JsDialogReq>()

    /** 多个弹窗排队展示，避免后来的弹窗覆盖前一个并让页面永久卡住。 */
    fun postJs(req: JsDialogReq) {
        if (jsDialog.value == null) jsDialog.value = req else jsQueue.addLast(req)
    }

    private fun nextJs() {
        jsDialog.value = if (jsQueue.isEmpty()) null else jsQueue.removeFirst()
    }
    val permission = MutableStateFlow<PermReq?>(null)
    val external = MutableStateFlow<ExternalReq?>(null)
    val contextMenu = MutableStateFlow<ContextReq?>(null)
    val videoMenu = MutableStateFlow<VideoMenuReq?>(null)
    val clipboard = MutableStateFlow<ClipboardReq?>(null)
    val chooser = MutableStateFlow<ChooserReq?>(null)
    val warning = MutableStateFlow<WarningReq?>(null)
    val scriptInstall = MutableStateFlow<ScriptInstallReq?>(null)
    val domainWarn = MutableStateFlow<DomainWarnReq?>(null)
    val copyLink = MutableStateFlow<CopyLinkReq?>(null)

    fun anyOpen(): Boolean =
        jsDialog.value != null || permission.value != null || external.value != null ||
            contextMenu.value != null || videoMenu.value != null || clipboard.value != null || warning.value != null || chooser.value != null

    fun dismissAll() {
        while (jsDialog.value != null) resolveJs(false)
        permission.value?.let { r ->
            r.geo?.invoke(r.url, false, false)
            r.request?.deny()
            r.onNotifResult?.invoke("deny")
            r.gecko?.accept("deny")
        }
        permission.value = null
        external.value = null
        contextMenu.value = null
        videoMenu.value = null
        clipboard.value?.let { it.result(null, false) }
        clipboard.value = null
        warning.value = null
        scriptInstall.value = null
        domainWarn.value = null
        copyLink.value = null
        chooser.value?.let { it.cb.onReceiveValue(null) }
        chooser.value = null
        Tabs.pendingDownload.value = null
    }

    fun resolveJs(ok: Boolean, text: String? = null) {
        val d = jsDialog.value ?: return
        jsDialog.value = null
        when (d.kind) {
            "alert" -> d.result?.confirm()
            "confirm" -> if (ok) d.result?.confirm() else d.result?.cancel()
            "prompt" -> if (ok) d.prompt?.confirm(text ?: "") else d.prompt?.cancel()
        }
        d.gecko?.accept(ok, text ?: "")
        nextJs()
    }
}
