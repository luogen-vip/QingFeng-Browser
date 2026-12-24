package com.qingfeng.browser.core

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 应用级协程作用域（主线程） */
val AppScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

object Http {
    /**
     * 只读到上限为止；Content-Length 再大或 chunked 无限流都不会把整包拖进内存。
     * 返回 null 表示超限/读取失败，调用方按“下载失败”处理。
     */
    fun readLimited(body: ResponseBody?, maxBytes: Int): ByteArray? {
        if (body == null) return null
        val len = body.contentLength()
        if (len > maxBytes) return null
        return try {
            body.byteStream().use { input ->
                val out = ByteArrayOutputStream(minOf(maxBytes, if (len > 0) len.toInt() else 8192))
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: Throwable) {
            null
        }
    }

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 与当前浏览器标识一致的 UA */
    fun ua(): String {
        val s = App.settings.value
        return when (s.userAgentMode) {
            "desktop" -> DESKTOP_UA
            "custom" -> s.customUA.ifBlank { mobileUa() }
            else -> if (s.desktopMode) DESKTOP_UA else mobileUa()
        }
    }

    fun mobileUa(): String {
        val v = Build.VERSION.RELEASE
        val m = Build.MODEL.replace(";", " ").replace("/", " ")
        return "Mozilla/5.0 (Linux; Android $v; $m) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"
    }

    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
}

val Context.isMobileData: Boolean
    get() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
    }

val Context.hasInternet: Boolean
    get() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

fun fmtSize(bytes: Long): String {
    if (bytes < 0) return "-"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var v = bytes.toDouble() / 1024
    var i = 0
    while (v >= 1024 && i < units.size - 1) { v /= 1024; i++ }
    return String.format(Locale.US, if (v >= 100) "%.0f %s" else "%.1f %s", v, units[i])
}

private fun timeFmt() = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
private fun dateFmt() = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

fun fmtTime(ms: Long): String = timeFmt().format(Date(ms))

/** 历史记录日期分组标签 */
fun fmtDay(ms: Long): String {
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
    val today = cal.timeInMillis
    return when {
        ms >= today -> L("今天")
        ms >= today - 86400000L -> L("昨天")
        else -> dateFmt().format(Date(ms))
    }
}

fun hostOf(url: String): String = try {
    Uri.parse(url).host ?: ""
} catch (_: Exception) { "" }

/** 去掉常见前缀后的站点简称 */
fun siteName(url: String): String {
    val h = hostOf(url)
    return h.removePrefix("www.").removePrefix("m.")
}

/** 站点根地址，用于抓取图标 */
fun originOf(url: String): String? {
    val u = try { Uri.parse(url) } catch (_: Exception) { return null }
    val scheme = u.scheme ?: return null
    if (scheme != "http" && scheme != "https") return null
    return "$scheme://${u.host}"
}

fun guessFileName(url: String, disposition: String?, mime: String?): String {
    var name: String? = null
    if (!disposition.isNullOrBlank()) {
        val m = Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)''([^;]+)").find(disposition)
        if (m != null) name = java.net.URLDecoder.decode(m.groupValues[1], "UTF-8")
        if (name == null) {
            val m2 = Regex("filename\\s*=\\s*\"?([^\";]+)\"?").find(disposition)
            if (m2 != null) name = m2.groupValues[1].trim()
        }
    }
    if (name.isNullOrBlank()) {
        val path = Uri.parse(url).path ?: ""
        name = android.webkit.URLUtil.guessFileName(url, null, mime)
        if (name == "downloadfile.bin" && path.isNotEmpty()) {
            name = path.substringAfterLast('/').substringBefore('?').ifBlank { name }
        }
    }
    name = name!!.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").trim().ifBlank { "download" }
    if (!name.contains('.') && !mime.isNullOrBlank()) {
        val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        if (!ext.isNullOrBlank()) name = "$name.$ext"
    }
    return name.take(120)
}

fun mimeOf(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
        "apk" -> "application/vnd.android.package-archive"
        "mhtml", "mht" -> "multipart/related"
        "md" -> "text/markdown"
        "json" -> "application/json"
        "" -> "application/octet-stream"
        else -> "application/octet-stream"
    }
}

/** 应用对外文件目录 */
object Files {
    fun root(ctx: Context): File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "downloads").apply { mkdirs() }
    fun fonts(ctx: Context): File = File(ctx.filesDir, "fonts").apply { mkdirs() }
    fun icons(ctx: Context): File = File(ctx.filesDir, "site_icons").apply { mkdirs() }
    fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "web").apply { mkdirs() }
    fun tmp(ctx: Context): File = File(ctx.cacheDir, "tmp").apply { mkdirs() }
    fun scripts(ctx: Context): File = File(ctx.filesDir, "userscripts").apply { mkdirs() }
    fun avatar(ctx: Context): File = File(ctx.filesDir, "avatar.png")
    fun rules(ctx: Context): File = File(ctx.filesDir, "rules").apply { mkdirs() }
}

fun fileUri(ctx: Context, file: File): Uri =
    FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)

fun shareText(ctx: Context, text: String, title: String = L("分享")) {
    val i = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    try {
        ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) { }
}

fun shareFile(ctx: Context, file: File, mime: String = "*/*") {
    val uri = fileUri(ctx, file)
    val i = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        ctx.startActivity(Intent.createChooser(i, L("分享")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) { }
}

/**
 * 启动一个外部应用 Intent。失败时做三层兜底：
 * 1. 去掉 package 再试一次（应用被卸载/包名变化时仍能走系统选择器）；
 * 2. 使用 intent:// 里的 browser_fallback_url；
 * 3. 用原始 URL 发起 ACTION_VIEW。
 * 只有全部失败才返回 false，由调用方提示“没有可打开此链接的应用”。
 */
fun launchExternalIntent(ctx: Context, intent: Intent, fallbackUrl: String = ""): Boolean {
    fun start(i: Intent): Boolean = try {
        ctx.startActivity(if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else i)
        true
    } catch (_: Exception) {
        false
    }
    if (start(Intent(intent))) return true

    val noPackage = Intent(intent).apply { setPackage(null); component = null }
    if (start(noPackage)) return true

    val browserFallback = try { intent.getStringExtra("browser_fallback_url") } catch (_: Exception) { null }
    if (!browserFallback.isNullOrBlank()) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(browserFallback))
        if (start(view)) return true
    }
    if (fallbackUrl.isNotBlank() && fallbackUrl != intent.dataString) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))
        if (start(view)) return true
    }
    // 最后不要再无条件拉起系统选择器：没有可处理应用时，某些 ROM 的 ResolverActivity
    // 只显示“没有应用可执行此操作”，却留下一个透明窗口拦截触摸，表现为网页卡死、
    // 按返回关掉提示后才恢复滑动。这里的各层 start 已覆盖系统解析，全部失败就如实返回 false。
    return false
}

fun openFileWith(ctx: Context, file: File, mime: String = "*/*") {
    val uri = fileUri(ctx, file)
    val i = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        ctx.startActivity(i)
    } catch (_: Exception) {
        Toasts.show(L("没有可打开此文件的应用"))
    }
}

/** 用其他应用打开：始终显示选择器，和“分享”区分开。 */
fun openFileWithChooser(ctx: Context, file: File, mime: String = "*/*") {
    val uri = fileUri(ctx, file)
    val i = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        ctx.startActivity(Intent.createChooser(i, L("用其他应用打开")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toasts.show(L("没有可打开此文件的应用"))
    }
}

fun installApk(ctx: Context, file: File): Boolean {
    val uri = fileUri(ctx, file)
    val i = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        ctx.startActivity(i); true
    } catch (_: Exception) { false }
}

fun canInstallApk(ctx: Context): Boolean =
    Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

fun copyToClipboard(ctx: Context, text: String, label: String = "QF") {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toasts.show(L("已复制"))
}

fun hasPermission(ctx: Context, p: String): Boolean =
    ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

fun sha1(s: String): String {
    val d = MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
    return d.joinToString("") { "%02x".format(it) }
}

/** 从 URL 中取查询参数 */
fun queryParam(url: String, key: String): String? = try {
    Uri.parse(url).getQueryParameter(key)
} catch (_: Exception) { null }

/** 规范化用户输入：网址或搜索词 */
fun normalizeInput(input: String): String {
    val s = input.trim()
    if (s.isEmpty()) return ""
    if (s.startsWith("search:")) return s
    if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("file://") || s.startsWith("about:")) return s
    // 地址栏不再直接执行 javascript:/data:，避免被粘贴的脚本当作页面执行。
    if (s.startsWith("javascript:", true) || s.startsWith("data:", true)) return "search:$s"
    val head = s.substringBefore('/').substringBefore('?')
    val hostPart = head.substringBefore(':')
    val local = hostPart.equals("localhost", true) || hostPart == "127.0.0.1" || hostPart == "[::1]"
    val dotted = hostPart.contains('.') && head.matches(Regex("^[A-Za-z0-9._-]+(:\\d+)?$"))
    if (local || dotted) {
        if (hostPart.isBlank() || hostPart.startsWith('.') || hostPart.endsWith('.')) return "search:$s"
        return (if (local) "http://" else "https://") + s
    }
    return "search:$s"
}

fun launchUrlExternal(ctx: Context, url: String, pkg: String? = null): Boolean {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (pkg != null) i.setPackage(pkg)
    return try { ctx.startActivity(i); true } catch (_: Exception) { false }
}

/** 模板格式化：按顺序替换 %s */
fun fmt(template: String, vararg args: String): String {
    var out = template
    for (a in args) out = out.replaceFirst("%s", a)
    return out
}

/** 读取文本文件 */
fun readText(file: File, max: Long = 4_000_000): String = try {
    file.inputStream().use { ins ->
        val b = ByteArray(minOf(file.length(), max).toInt().coerceAtLeast(0))
        var n = 0
        while (n < b.size) { val r = ins.read(b, n, b.size - n); if (r < 0) break; n += r }
        String(b, 0, n, Charsets.UTF_8)
    }
} catch (_: Exception) { "" }
