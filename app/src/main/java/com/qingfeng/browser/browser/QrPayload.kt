package com.qingfeng.browser.browser

import com.qingfeng.browser.core.L

/** 二维码/条码内容分类。只做展示和用户主动打开，不自动执行任何内容。 */
data class QrPayload(
    val raw: String,
    val kind: String,
    val detail: String = "",
    val webUrl: String? = null,
    val scheme: String? = null,
    val isBinary: Boolean = false,
) {
    val displayText: String get() = if (isBinary) raw.filter { it.code >= 0x20 || it == '\n' || it == '\r' || it == '\t' }.take(2000) else raw.take(4000)
}

object QrClassifier {
    private val schemeRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")

    fun classify(input: String): QrPayload {
        val raw = input.trim()
        if (raw.isBlank()) return QrPayload(raw, L("空内容"), L("二维码里没有可读内容"))
        val lower = raw.lowercase()
        if (lower.startsWith("wifi:")) {
            // WIFI: 后面才是 S:/T:/P: 字段，先去掉前缀，避免 SSID 匹配不到。
            val body = raw.substring(5)
            val ssid = Regex("(?:^|;)S:([^;]*)", RegexOption.IGNORE_CASE).find(body)?.groupValues?.getOrNull(1).orEmpty()
            val pass = Regex("(?:^|;)P:([^;]*)", RegexOption.IGNORE_CASE).find(body)?.groupValues?.getOrNull(1).orEmpty()
            val security = Regex("(?:^|;)T:([^;]*)", RegexOption.IGNORE_CASE).find(body)?.groupValues?.getOrNull(1).orEmpty()
            val detail = buildString {
                if (ssid.isNotBlank()) append(L("网络：%s").format(ssid))
                if (security.isNotBlank()) { if (isNotEmpty()) append("\n"); append(L("加密：%s").format(security)) }
                if (pass.isNotBlank()) { if (isNotEmpty()) append("\n"); append(L("密码：%s").format(pass)) }
                if (isEmpty()) append(L("WiFi 配置信息"))
            }
            return QrPayload(raw, L("WiFi 配置"), detail)
        }
        if (lower.startsWith("begin:vcard") || lower.startsWith("mecard:")) {
            return QrPayload(raw, L("联系人卡片"), L("包含姓名、电话等联系人信息，可在通讯录 App 中导入"))
        }
        if (lower.startsWith("otpauth:")) {
            return QrPayload(raw, L("双重验证令牌"), L("这是动态验证码配置，含有密钥，请勿分享给他人"))
        }
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            val kind = when {
                lower.contains("u.wechat.com") || lower.contains("weixin.qq.com") -> L("微信相关链接")
                lower.contains("qr.alipay.com") || lower.contains("alipay.com") -> L("支付宝相关链接")
                lower.contains("vm.tiktok.com") || lower.contains("douyin.com") -> L("抖音相关链接")
                else -> L("网址")
            }
            val detail = when (kind) {
                L("微信相关链接") -> L("这是微信相关链接，建议复制到微信内打开；浏览器可能只显示提示页")
                L("支付宝相关链接") -> L("这是支付宝相关链接，建议复制到支付宝内打开；浏览器可能只显示提示页")
                L("抖音相关链接") -> L("这是抖音相关链接，建议复制到抖音内打开")
                else -> L("点击“浏览器打开”用新标签访问")
            }
            return QrPayload(raw, kind, detail, webUrl = raw)
        }
        schemeRegex.find(raw)?.groupValues?.getOrNull(1)?.lowercase()?.let { scheme ->
            val kind = when (scheme) {
                "weixin", "wxpay", "wxp" -> L("微信链接")
                "alipays", "alipayqr", "alipay" -> L("支付宝链接")
                "taobao", "tmall" -> L("淘宝/天猫链接")
                "bilibili" -> L("哔哩哔哩链接")
                "snssdk1128", "douyin" -> L("抖音链接")
                "tel" -> L("电话号码")
                "mailto" -> L("邮箱地址")
                "sms", "smsto" -> L("短信")
                "geo" -> L("位置")
                "market" -> L("应用商店")
                else -> L("其他应用链接")
            }
            val openable = scheme in setOf(
                "weixin", "wxpay", "wxp",
                "alipays", "alipayqr", "alipay",
                "taobao", "tmall", "bilibili", "snssdk1128", "douyin",
                "tel", "mailto", "sms", "smsto", "geo", "market",
            )
            val detail = when {
                scheme in setOf("weixin", "wxpay", "wxp") ->
                    L("这是微信专用格式，需要安装微信才能打开；青枫只能识别和复制原始内容")
                scheme in setOf("alipays", "alipayqr", "alipay") ->
                    L("这是支付宝专用格式，需要安装支付宝才能打开；青枫只能识别和复制原始内容")
                openable -> L("这是外部应用链接，点击“用应用打开”会交给系统中对应的 App")
                else -> L("这是青枫未主动放行的自定义协议，只展示和复制内容，不会自动跳转")
            }
            return QrPayload(raw, kind, detail, scheme = if (openable) raw else null)
        }
        val control = raw.count { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' }
        if (control > 0 || raw.contains('\u0000')) {
            return QrPayload(raw, L("二进制/加密码"), L("二维码内容是加密或二进制数据，可能是微信小程序码、支付码或专有应用码；不依赖对应 App 无法还原，只能复制原始内容"), isBinary = true)
        }
        return QrPayload(raw, L("文本"), L("普通文本内容，可复制或分享"))
    }
}
