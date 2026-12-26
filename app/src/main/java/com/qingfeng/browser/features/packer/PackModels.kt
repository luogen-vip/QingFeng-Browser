package com.qingfeng.browser.features.packer

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val PackJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}

@Serializable
data class PackNav(
    val label: String = "页面",
    val url: String = "",
)

/** 打包配置。所有字段都有默认值，后续加字段不会让旧记录反序列化失败。 */
@Serializable
data class PackConfig(
    var url: String = "",
    /** 从网页菜单进入打包时记录源标签，用来抓取“已经渲染完成”的 DOM，而不是只抓服务器原始 HTML。 */
    var sourceTabId: Int = -1,
    /** url=在线地址；html=粘贴/导入 HTML；zip=本地网页压缩包 */
    var sourceMode: String = "url",
    var localHtml: String = "",
    var localZipPath: String = "",
    /** 本地 HTML/ZIP 模式可选的云端热更新 ZIP 地址；启动时静默检查并替换。 */
    var hotUpdateUrl: String = "",
    /** 网址模式：每次回到前台超过 30 秒自动刷新，拿到网页最新内容 */
    var autoRefresh: Boolean = false,
    var appName: String = "",
    /** 名称是否仍由网页信息自动填充；用户手改后为 false，避免重新抓取覆盖。 */
    var nameAuto: Boolean = true,
    var packageName: String = "",
    var versionName: String = "1.0.0",
    var versionCode: Int = 1,
    var iconPath: String = "",
    var iconAuto: Boolean = true,
    var splashPath: String = "",
    var themeColor: String = "#2F6BFF",
    var splashColor: String = "#F7FAFF",
    var navColor: String = "#FFFFFF",
    var splash: Boolean = true,
    var autoShortcut: Boolean = false,
    var widget: Boolean = true,
    var permissions: List<String> = emptyList(),
    var customPermissions: List<String> = emptyList(),
    var buildType: String = "release",
    var signingMode: String = "default",
    var keystorePath: String = "",
    var storePassword: String = "",
    var keyAlias: String = "",
    var keyPassword: String = "",
    var uaMode: String = "mobile",
    /** system / chrome_mobile / edge_mobile / samsung_mobile / firefox_mobile / safari_mobile / chrome_desktop / edge_desktop / firefox_desktop / safari_desktop / custom */
    var browserUa: String = "system",
    var customUa: String = "",
    var deviceName: String = "",
    var deviceModel: String = "",
    var deviceWidth: Int = 0,
    var deviceHeight: Int = 0,
    var deviceDpr: Float = 0f,
    /** standard / unity / 980 / custom */
    var viewportMode: String = "standard",
    var viewportWidth: Int = 0,
    var viewportHeight: Int = 0,
    var initialScale: Int = 100,
    /** resize=推起页面；overlay=覆盖页面 */
    var keyboardMode: String = "resize",
    var imageRepair: Boolean = true,
    var scrollMemory: Boolean = true,
    var backState: Boolean = true,
    var cookiePersist: Boolean = true,
    var databaseStorage: Boolean = true,
    var thirdPartyCookies: Boolean = true,
    var clipboardBridge: Boolean = true,
    var notificationBridge: Boolean = true,
    var appCallback: Boolean = true,
    var webShare: Boolean = true,
    var receiveShare: Boolean = true,
    var openFile: Boolean = false,
    var base64Decode: Boolean = true,
    var blobDownload: Boolean = true,
    /** system / app / ask */
    var downloadLocation: String = "system",
    var kernelSpoof: Boolean = true,
    /** never / compatibility / always */
    var mixedContent: String = "compatibility",
    var corsBypass: Boolean = false,
    var pullRefresh: Boolean = true,
    var showProgress: Boolean = true,
    /** 整页加载：先显示应用图标遮罩，DOM 就绪后整体淡入，避免看到网页骨架/白屏转圈。 */
    var smoothLoad: Boolean = false,
    var zoom: Boolean = true,
    var javaScript: Boolean = true,
    var domStorage: Boolean = true,
    var darkMode: Boolean = false,
    var keepScreenOn: Boolean = false,
    var fullScreen: Boolean = false,
    var backBehavior: String = "confirm",
    var textZoom: Int = 100,
    var allowHttp: Boolean = true,
    var externalBrowser: Boolean = false,
    var nativeDialogs: Boolean = true,
    /** system_sharp=系统直角原生；system_round=圆角原生；保留 system_sharp 兼容旧配置 */
    var dialogStyle: String = "system_sharp",
    var notifications: Boolean = true,
    var downloads: Boolean = true,
    /** 下载完成后在应用内弹出完成弹窗（默认开）；即使系统通知权限被关也能安装/打开/删除。 */
    var downloadDoneDialog: Boolean = true,
    var offline: Boolean = false,
    var injectCss: String = "",
    var injectJs: String = "",
    var errorHtml: String = "",
    var bottomNav: List<PackNav> = emptyList(),
    var orientation: String = "auto",
    var labelFromPage: Boolean = true,
)

@Serializable
data class PackRecord(
    var id: String = "",
    var createdAt: Long = 0L,
    var updatedAt: Long = 0L,
    var config: PackConfig = PackConfig(),
    var apkPath: String = "",
    var apkName: String = "",
    var apkSize: Long = 0L,
    var sha256: String = "",
    var builtAt: Long = 0L,
    var builtPackage: String = "",
    var builtVersionCode: Int = 0,
    var builtVersionName: String = "",
    var signingLabel: String = "",
    var signingCertSha256: String = "",
    var buildType: String = "",
    var status: String = "draft", // draft / building / built / failed
    var error: String = "",
    var lastKnownVersionCode: Int = 0,
    var lastKnownSigningSha256: String = "",
)

data class PackProgress(
    val phase: String = "",
    val percent: Int = 0,
    val detail: String = "",
)

internal fun PackRecord.displayName(): String =
    config.appName.ifBlank {
        config.url.substringAfter("://").substringBefore("/").ifBlank { "未命名网页应用" }
    }
