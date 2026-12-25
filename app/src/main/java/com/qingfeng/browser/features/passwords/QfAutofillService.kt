package com.qingfeng.browser.features.passwords

import android.app.assist.AssistStructure
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import com.qingfeng.browser.R
import java.util.concurrent.Executors

/**
 * 把青枫密码库接入 Android 系统自动填充框架。
 *
 * 只负责“按站点填充”，不静默保存其它 App 的密码：
 * - 只认 WebDomain：浏览器网页和 WebView 会带真实站点域名，按域名匹配；
 * - 原生 App 没有可信域名时一律不猜、不显示候选，避免把某个网站的密码泄露给其它 App；
 * - 匹配不到就不返回数据集。
 */
class QfAutofillService : AutofillService() {

    private data class Field(val id: AutofillId, val kind: String)

    /** 数据库解密和 Keystore 都可能慢，不能占着系统 autofill 的 binder 线程做。 */
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "qf-autofill").apply { isDaemon = true }
    }

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback,
    ) {
        worker.execute { fill(request, cancellationSignal, callback) }
    }

    private fun fill(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback,
    ) {
        val reply: (FillResponse?) -> Unit = { r ->
            Handler(Looper.getMainLooper()).post { callback.onSuccess(r) }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            reply(null)
            return
        }
        try {
            if (cancellationSignal.isCanceled) {
                reply(null)
                return
            }
            val structure = request.fillContexts.lastOrNull()?.structure
            if (structure == null) {
                reply(null)
                return
            }
            val fields = ArrayList<Field>()
            var webDomain: String? = null
            var packageName = ""
            runCatching { packageName = structure.activityComponent?.packageName.orEmpty() }

            fun walk(node: AssistStructure.ViewNode?) {
                if (node == null) return
                if (node.visibility == View.VISIBLE && node.autofillId != null) {
                    val hints = node.autofillHints?.joinToString(" ")?.lowercase().orEmpty()
                    val idEntry = node.idEntry.orEmpty().lowercase()
                    val hint = node.hint.orEmpty().lowercase()
                    val type = node.inputType
                    val looksPassword = hints.contains("password") || idEntry.contains("pass") || hint.contains("密码") ||
                        (type and InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0 ||
                        (type and InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) != 0 ||
                        (type and InputType.TYPE_NUMBER_VARIATION_PASSWORD) != 0
                    val looksOtp = hints.contains("otp") || hints.contains("one-time") || idEntry.contains("otp") ||
                        idEntry.contains("code") || hint.contains("验证码")
                    val looksUser = hints.contains("username") || hints.contains("email") ||
                        idEntry.contains("user") || idEntry.contains("email") || idEntry.contains("login") ||
                        idEntry.contains("account") || hint.contains("账号") || hint.contains("邮箱") ||
                        hint.contains("用户名")
                    if (looksPassword && !looksOtp) {
                        if (fields.none { it.kind == "password" }) fields.add(Field(node.autofillId!!, "password"))
                    } else if (looksUser && !looksOtp) {
                        if (fields.none { it.kind == "username" }) fields.add(Field(node.autofillId!!, "username"))
                    }
                }
                if (webDomain == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching { node.webDomain?.takeIf { it.isNotBlank() }?.let { webDomain = it } }
                }
                for (i in 0 until node.childCount) walk(node.getChildAt(i))
            }

            val windows = structure.windowNodeCount
            for (i in 0 until windows) walk(structure.getWindowNodeAt(i).rootViewNode)

            val password = fields.firstOrNull { it.kind == "password" }
            if (password == null) {
                reply(null)
                return
            }
            val user = fields.firstOrNull { it.kind == "username" }
            val host = webDomain?.trim()?.lowercase()?.removePrefix("www.")
            // 没有 WebDomain 就不猜。凭包名做模糊匹配会把其它网站保存的密码
            // 暴露给一个同名/相近包名的陌生 App，这是不可接受的安全问题。
            if (host.isNullOrBlank()) {
                reply(null)
                return
            }
            val logins = PasswordStore.findFor(host)
            if (logins.isEmpty()) {
                reply(null)
                return
            }

            val response = FillResponse.Builder()
            for (login in logins.take(5)) {
                val views = RemoteViews(getPackageName(), R.layout.autofill_dataset).apply {
                    setTextViewText(R.id.autofill_title, login.host.ifBlank { packageName })
                    setTextViewText(R.id.autofill_subtitle, login.username.ifBlank { "已保存的账号" })
                }
                val dataset = Dataset.Builder(views)
                if (user != null && login.username.isNotBlank()) {
                    dataset.setValue(user.id, AutofillValue.forText(login.username))
                }
                dataset.setValue(password.id, AutofillValue.forText(login.password))
                response.addDataset(dataset.build())
            }
            reply(response.build())
        } catch (_: Exception) {
            reply(null)
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        // 保存由青枫浏览器自己的登录表单逻辑完成；这里不静默截获其它 App 的密码。
        callback.onSuccess()
    }
}
