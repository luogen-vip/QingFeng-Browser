package com.qingfeng.browser.features.qr

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.QrPayload
import com.qingfeng.browser.browser.SiteIcon
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors

/** 扫码结果：展示原始内容、类型和可执行动作，不自动打开任何链接。 */
@Composable
fun QrResultDialog(payload: QrPayload, onDismiss: () -> Unit, onOpenUrl: (() -> Unit)? = null) {
    val c = colors()
    val ctx = LocalContext.current
    QDialog(
        onDismiss = onDismiss,
        title = L("识别结果"),
        buttons = {
            QButton(L("关闭"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            when {
                payload.webUrl != null -> QButton(L("浏览器打开"), {
                    // 优先在当前标签里打开：扫码页覆盖层清掉后立刻看到目标网页，
                    // 不会出现“明明点了打开，画面还停在二维码”的错位。
                    Tabs.openUrl(payload.webUrl, newTab = Tabs.current == null)
                    onDismiss()
                    onOpenUrl?.invoke()
                }, Modifier.weight(1f), style = BtnStyle.Primary)
                payload.scheme != null -> QButton(
                    schemeActionLabel(payload.scheme),
                    { openScheme(ctx, payload.scheme); onDismiss() },
                    Modifier.weight(1f), style = BtnStyle.Primary,
                )
                else -> QButton(L("复制内容"), {
                    copyToClipboard(ctx, payload.raw)
                    Toasts.show(L("已复制识别结果"))
                }, Modifier.weight(1f), style = BtnStyle.Primary)
            }
        },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // 识别出网址时显示站点真实 favicon；没有图标时 SiteIcon 会退化成首字母/地球图标。
            // 这样扫到链接能一眼看出是哪个网站，而不是只看一串地址。
            payload.webUrl?.let { u ->
                SiteIcon(u, 40.dp, radius = 10.dp)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                QText(L("类型：%s").format(payload.kind), fontWeight = FontWeight.Medium, fontSize = 14.sp)
                if (payload.detail.isNotBlank()) {
                    QText(payload.detail, color = c.sub, fontSize = 12.sp)
                }
            }
            QIconButton("copy", {
                copyToClipboard(ctx, payload.raw)
                Toasts.show(L("已复制识别结果"))
            }, size = 34.dp, iconSize = 18.dp)
        }
        Spacer(Modifier.height(10.dp))
        SelectionContainer {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
            ) {
                QText(payload.displayText, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        QText(
            when {
                payload.webUrl != null -> L("这是网址，可以直接用新标签打开，也可以复制后到其他浏览器打开。")
                payload.scheme != null -> L("青枫不会自动打开外部应用，只有你点“用应用打开”才会跳转。")
                payload.kind == L("WiFi 配置") -> L("这是 WiFi 配置，复制后可手动连接；青枫不会自动连接陌生热点。")
                payload.isBinary -> L("这类码通常是微信小程序码、支付码或专有应用码，需要对应 App 才能还原完整信息。")
                else -> L("内容已原样识别，不会自动执行其中的命令。")
            },
            fontSize = 11.sp, color = c.sub,
        )
    }
}

private fun openScheme(ctx: Context, url: String?) {
    if (url.isNullOrBlank()) return
    try {
        val uri = Uri.parse(url)
        val action = if (url.startsWith("tel:", true)) Intent.ACTION_DIAL else Intent.ACTION_VIEW
        ctx.startActivity(Intent(action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toasts.show(L("没有找到可以打开这个链接的应用"))
    }
}

private fun schemeActionLabel(scheme: String): String {
    val s = scheme.lowercase()
    return when {
        s.startsWith("weixin") || s.startsWith("wx") -> L("打开微信")
        s.startsWith("alipay") -> L("打开支付宝")
        s.startsWith("taobao") || s.startsWith("tmall") -> L("打开淘宝")
        s.startsWith("bilibili") -> L("打开哔哩哔哩")
        s.startsWith("snssdk1128") || s.startsWith("douyin") -> L("打开抖音")
        s.startsWith("tel:") -> L("拨打电话")
        s.startsWith("mailto:") -> L("发邮件")
        s.startsWith("sms") || s.startsWith("smsto:") -> L("发短信")
        s.startsWith("geo:") -> L("打开地图")
        s.startsWith("market:") -> L("打开应用商店")
        else -> L("用应用打开")
    }
}
