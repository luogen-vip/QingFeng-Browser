package com.qingfeng.browser.features.packer

import android.content.Context
import android.graphics.Bitmap
import android.content.pm.PackageManager
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.ImageDecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.zip.ZipFile

class PackBuildException(message: String) : Exception(message)

object PackEngine {

    suspend fun build(
        ctx: Context,
        record: PackRecord,
        onProgress: (PackProgress) -> Unit,
    ): PackRecord = withContext(Dispatchers.IO) {
        val cfg = record.config.also {
            // 地址/名称末尾的空格或换行会让 WebView 静默加载空白页，打包前统一清掉。
            it.url = it.url.trim()
            it.appName = it.appName.trim()
            // 单页应用的主页必须与 startUrl 一致，否则壳会去加载底栏里的旧地址。
            if (it.bottomNav.size == 1) {
                it.bottomNav = listOf(it.bottomNav[0].copy(url = it.url))
            }
        }
        validate(cfg)
        val work = PackStore.workDir().apply { mkdirs() }
        val template = File(work, "template.apk")
        val unsigned = File(work, "${record.id}.unsigned.apk")
        val signed = File(work, "${record.id}.signed.apk")
        try {
            onProgress(PackProgress("准备模板", 4, "读取内置壳工程"))
            ctx.assets.open("packer/template.apk").use { input ->
                template.outputStream().use { input.copyTo(it) }
            }
            if (!template.exists() || template.length() < 100_000) throw PackBuildException("内置打包模板损坏")

            onProgress(PackProgress("生成图标", 12, "抓取图标并生成自适应图标"))
            // 配置页抓到的图标保存在记录目录；即使用户清空了配置里的路径，
            // 或者旧记录路径失效，也优先用这个真实文件，避免退回默认安卓图标。
            val iconSource = sequenceOf(cfg.iconPath, PackStore.iconFile(record.id).absolutePath)
                .firstOrNull { it.isNotBlank() && File(it).exists() }
                .orEmpty()
            val loadedIcon = PackerIcons.load(
                cfg.url,
                cfg.appName,
                iconSource,
                cfg.themeColor,
                cfg.iconAuto,
            )
            // 真正抓到的图标要落盘并写回配置：工作台/编辑页下次打开必须显示同一枚图标，
            // 不能打包时抓到了 favicon，列表里却还是字母占位图。
            if (cfg.iconPath.isBlank() && loadedIcon != null) {
                runCatching {
                    val f = PackStore.iconFile(record.id)
                    f.parentFile?.mkdirs()
                    java.io.FileOutputStream(f).use { out ->
                        loadedIcon.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    if (f.exists() && f.length() > 0) cfg.iconPath = f.absolutePath
                }
            }
            val icon = loadedIcon ?: PackerIcons.letter(cfg.appName.ifBlank { "Q" }, cfg.themeColor)
            val iconFiles = PackerIcons.replacements(template, icon, cfg.themeColor)

            onProgress(PackProgress("生成清单", 22, "写入包名、版本、权限与组件"))
            val meta = templateMeta(template)
            val manifest = PackManifest.build(cfg, meta)

            var offlineFiles: Map<String, ByteArray> = emptyMap()
            var offlineOk = false
            val localMode = cfg.sourceMode == "html" || cfg.sourceMode == "zip"
            if (localMode) {
                onProgress(PackProgress("读取本地网页", 28, if (cfg.sourceMode == "zip") "解压 ZIP 离线包" else "写入 HTML 页面"))
                offlineFiles = if (cfg.sourceMode == "zip") {
                    unzipLocal(File(cfg.localZipPath))
                } else {
                    val html = if (cfg.url.startsWith("http")) {
                        // 粘贴的 HTML 可能用相对图片/样式地址；给出 base 后仍能按原站加载。
                        cfg.localHtml.replaceFirst(
                            Regex("<head[^>]*>", RegexOption.IGNORE_CASE),
                            "<head><base href=\"${cfg.url}\">",
                        )
                    } else cfg.localHtml
                    mapOf("index.html" to html.toByteArray(Charsets.UTF_8))
                }
                if (offlineFiles["index.html"] == null) {
                    throw PackBuildException("本地网页缺少 index.html，请把首页命名为 index.html")
                }
                offlineOk = true
            } else if (cfg.offline) {
                onProgress(PackProgress("抓取离线资源", 28, "读取已渲染页面，抓取样式、脚本、字体与图片"))
                // 关键：优先抓 WebView 里“已经渲染完成”的 DOM。很多站点首屏由 JS 注入、
                // 图片懒加载，直接请求原始 HTML 只能拿到空壳，正是离线包白屏的主因。
                val sourceTab = cfg.sourceTabId.takeIf { it >= 0 } ?: Tabs.currentId.value
                val liveHtml = if (sourceTab >= 0) {
                    try {
                        withContext(Dispatchers.Main.immediate) {
                            val tab = Tabs.byId(sourceTab)
                            fun same(a: String, b: String) =
                                a.substringBefore('#').trimEnd('/') == b.substringBefore('#').trimEnd('/')
                            if (tab != null && same(tab.page.url, cfg.url)) {
                                // 先滚到底触发懒加载，再回到顶部取完整 DOM。
                                Tabs.evalJs(sourceTab,
                                    "(function(){try{document.querySelectorAll('img[loading=lazy]').forEach(function(i){i.loading='eager'});" +
                                        "window.scrollTo(0,document.body.scrollHeight);return 1}catch(e){return 0}})()")
                                delay(900)
                                Tabs.evalJs(sourceTab, "(function(){try{window.scrollTo(0,0);return 1}catch(e){return 0}})()")
                                decodeEvalString(Tabs.evalJs(sourceTab, "document.documentElement.outerHTML"))
                            } else null
                        }
                    } catch (_: Exception) {
                        null
                    }
                } else null
                val cookie = runCatching {
                    android.webkit.CookieManager.getInstance().getCookie(cfg.url)
                }.getOrNull()
                val snap = OfflineSnapshot.capture(
                    cfg.url,
                    htmlOverride = liveHtml?.takeIf { it.length > 300 },
                    cookie = cookie,
                    referer = cfg.url,
                ) { p ->
                    onProgress(PackProgress("抓取离线资源", 28 + (p * 16 / 100), "已抓取 ${p.coerceAtMost(99)}%"))
                }
                val index = snap.files["index.html"]
                // 只要首页正文抓到了，就按真实离线包写入。不再因为“看起来文件少”提前降级；
                // 只有首页确实拿不到时才回退网址模式，这是唯一无法离线打开的情况。
                offlineOk = index != null && index.size > 0
                if (offlineOk) {
                    offlineFiles = snap.files
                } else {
                    onProgress(PackProgress("离线首页抓取失败", 44, "首页无法离线保存，已保留网址模式保证能打开"))
                }
            }

            onProgress(PackProgress("写入配置", 46, "生成原生壳配置"))
            // 离线快照不完整时不能把 offline=true 写进壳配置，否则壳会去加载残缺的 index.html。
            val configJson = buildConfigJson(cfg, offlineOk)
            val replacements = HashMap<String, ByteArray>()
            replacements.putAll(iconFiles)
            // 模板的 resources.arsc 固定是旧包名；部分安装器会因此判解析失败。
            val arsc = ZipFile(template).use { zip ->
                zip.getInputStream(zip.getEntry("resources.arsc")).use { it.readBytes() }
            }
            replacements["resources.arsc"] = ArscPackage.patch(arsc, cfg.packageName)
            replacements["AndroidManifest.xml"] = manifest
            replacements["assets/qf/config.json"] = configJson.toByteArray(Charsets.UTF_8)
            val additions = HashMap<String, ByteArray>()
            for ((name, bytes) in offlineFiles) {
                additions["assets/qf/offline/$name"] = bytes
            }
            if (cfg.splash && cfg.splashPath.isNotBlank()) {
                splashBytes(cfg.splashPath)?.let { additions["assets/qf/splash.png"] = it }
            }
            // 确保模板里没有旧配置文件时也能写入
            if (offlineOk) additions["assets/qf/offline/index.html"] =
                offlineFiles["index.html"] ?: throw PackBuildException("离线首页缺失")

            onProgress(PackProgress("重打 APK", 56, "替换资源并压缩"))
            ApkZip.repack(template, unsigned, replacements, additions)

            onProgress(PackProgress("签名", 74, if (cfg.buildType == "debug") "使用调试签名" else "使用正式签名"))
            val key = when {
                cfg.buildType == "debug" -> PackerKeystore.default(ctx, true)
                cfg.signingMode == "custom" -> {
                    val f = File(cfg.keystorePath)
                    if (!f.exists()) throw PackBuildException("自定义密钥库文件不存在")
                    PackerKeystore.load(f, cfg.storePassword, cfg.keyAlias, cfg.keyPassword)
                }
                else -> PackerKeystore.default(ctx, false)
            }
            runCatching { signed.delete() }
            val sign = PackerSigner.sign(unsigned, signed, key)
            if (!sign.verified) throw PackBuildException("APK 签名校验失败")

            onProgress(PackProgress("校验", 90, "检查清单、签名与安装包结构"))
            val info = ctx.packageManager.getPackageArchiveInfo(signed.absolutePath, PackageManager.GET_ACTIVITIES)
                ?: throw PackBuildException("系统无法解析生成的 APK，清单可能不合法")
            if (info.packageName != cfg.packageName) {
                throw PackBuildException("包名校验不一致：${info.packageName}")
            }
            val verCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
            if (verCode != 0L && verCode != cfg.versionCode.toLong()) {
                throw PackBuildException("版本号校验不一致：$verCode")
            }
            val appInfo = info.applicationInfo ?: throw PackBuildException("安装包缺少 application 信息")
            if (appInfo.icon == 0) throw PackBuildException("图标没有写入安装包")
            val label = appInfo.loadLabel(ctx.packageManager)?.toString().orEmpty()
            if (label != cfg.appName) {
                throw PackBuildException("应用名称没有写入安装包：$label")
            }
            ZipFile(signed).use { zip ->
                for (n in listOf("AndroidManifest.xml", "classes.dex", "resources.arsc", "assets/qf/config.json")) {
                    if (zip.getEntry(n) == null) throw PackBuildException("安装包缺少 $n")
                }
            }

            val dest = PackStore.apkFile(record.id)
            dest.parentFile?.mkdirs()
            runCatching { dest.delete() }
            if (!signed.renameTo(dest)) {
                runCatching { signed.copyTo(dest, overwrite = true) }
                    .onFailure { throw PackBuildException("无法写入打包结果") }
            }
            if (!dest.exists() || dest.length() <= 0) throw PackBuildException("无法写入打包结果")
            val sha = PackerKeystore.sha256(dest.readBytes())
            onProgress(PackProgress("完成", 100, "安装包已生成"))
            record.apkPath = dest.absolutePath
            record.apkSize = dest.length()
            if (record.apkName.isBlank()) record.apkName = safeFileName(cfg)
            record.sha256 = sha
            record.builtAt = System.currentTimeMillis()
            record.builtPackage = cfg.packageName
            record.builtVersionCode = cfg.versionCode
            record.builtVersionName = cfg.versionName
            record.signingLabel = key.label
            record.signingCertSha256 = sign.certSha256
            record.buildType = cfg.buildType
            // 回退网址模式后同步记录，避免工作台还显示“离线抓取已开启”但实际没有离线内容。
            if (!offlineOk) record.config = record.config.copy(offline = false)
            record.status = "built"
            record.error = ""
            record
        } catch (t: Throwable) {
            record.status = "failed"
            record.error = t.message ?: "打包失败"
            throw t
        } finally {
            runCatching { unsigned.delete() }
            runCatching { signed.delete() }
        }
    }

    /** 解压本地 ZIP；拒绝 ../ 路径穿越，限制总大小，只保留网页资源。 */
    private fun unzipLocal(zipFile: File): Map<String, ByteArray> {
        if (!zipFile.exists()) throw PackBuildException("本地 ZIP 文件不存在")
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0L
        java.util.zip.ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory) continue
                val name = e.name.replace('\\', '/').removePrefix("/")
                if (name.contains("..") || name.startsWith("__MACOSX/")) continue
                val bytes = zip.getInputStream(e).use { it.readBytes() }
                total += bytes.size
                if (total > 80L * 1024 * 1024) throw PackBuildException("ZIP 解压后超过 80MB，请精简资源")
                out[name] = bytes
            }
        }
        if (out.isEmpty()) throw PackBuildException("ZIP 是空的")
        return out
    }

    fun validate(cfg: PackConfig) {
        if (cfg.sourceMode == "url" && !cfg.url.startsWith("http://") && !cfg.url.startsWith("https://")) {
            throw PackBuildException("网页地址必须以 http:// 或 https:// 开头")
        }
        if (cfg.sourceMode == "html" && cfg.localHtml.isBlank()) throw PackBuildException("请粘贴或导入 HTML 代码")
        if (cfg.sourceMode == "zip" && (!File(cfg.localZipPath).exists())) throw PackBuildException("请选择本地 ZIP 文件")
        if (!validPackage(cfg.packageName)) throw PackBuildException("包名格式不正确，例如 com.example.app")
        if (cfg.appName.isBlank()) throw PackBuildException("应用名称不能为空")
        if (cfg.versionCode !in 1..2_100_000_000) throw PackBuildException("版本号必须在 1 到 2100000000 之间")
        if (cfg.versionName.isBlank()) throw PackBuildException("版本名称不能为空")
        if (cfg.signingMode == "custom" && cfg.buildType != "debug") {
            if (cfg.keystorePath.isBlank()) throw PackBuildException("请先导入自定义签名密钥库")
            if (!File(cfg.keystorePath).exists()) throw PackBuildException("自定义签名密钥库不存在")
        }
    }

    fun safeFileName(cfg: PackConfig): String {
        val base = (cfg.appName.ifBlank { "webapp" } + "-" + cfg.versionName)
            .replace(Regex("[\\\\/:*?\"<>|\n\r]"), "_")
            .trim().take(60).ifBlank { "webapp" }
        return "$base.apk"
    }

    fun validPackage(pkg: String): Boolean =
        Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$").matches(pkg) && pkg.length <= 127

    fun randomPackage(): String {
        val a = listOf("blue", "clean", "swift", "nova", "maple", "cloud", "jade", "light")
            .random()
        val b = listOf("web", "app", "box", "hub", "space", "kit", "go", "view")
            .random()
        return "com.qingfeng.$a.$b${(1000..9999).random()}"
    }

    /** 网页没有 title 时的站点名：www.douyin.com -> Douyin，而不是 Www。 */
    fun siteName(url: String): String {
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        return host
            .removePrefix("www.")
            .removePrefix("m.")
            .substringBefore('.')
            .replace('-', ' ')
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.uppercase() else it.toString() }
            .ifBlank { "网页应用" }
    }

    fun defaultConfig(url: String = "", title: String = ""): PackConfig {
        val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
        val pageName = title.trim()
            .takeIf { it.isNotBlank() && !it.startsWith("www.", true) && !it.equals("www", true) && !it.equals(host, true) }
            .orEmpty()
        val name = (pageName.ifBlank { siteName(url) }).take(24)
        return PackConfig(
            url = url,
            appName = name,
            nameAuto = true,
            packageName = randomPackage(),
            permissions = PackPermissions.defaultSelected(),
            bottomNav = if (url.isNotBlank()) listOf(PackNav("主页", url)) else emptyList(),
        )
    }

    private fun buildConfigJson(cfg: PackConfig, offline: Boolean): String {
        val o = JSONObject()
        o.put("appName", cfg.appName)
        o.put("packageName", cfg.packageName)
        o.put("versionName", cfg.versionName)
        o.put("versionCode", cfg.versionCode)
        o.put("startUrl", cfg.url)
        o.put("themeColor", cfg.themeColor)
        o.put("splashBg", cfg.splashColor)
        o.put("navColor", cfg.navColor)
        o.put("splash", cfg.splash)
        o.put("autoShortcut", cfg.autoShortcut)
        o.put("widget", cfg.widget)
        o.put("pullRefresh", cfg.pullRefresh)
        o.put("showProgress", cfg.showProgress)
        o.put("smoothLoad", cfg.smoothLoad)
        o.put("zoom", cfg.zoom)
        o.put("javaScript", cfg.javaScript)
        o.put("domStorage", cfg.domStorage)
        o.put("darkMode", cfg.darkMode)
        o.put("keepScreenOn", cfg.keepScreenOn)
        o.put("fullScreen", cfg.fullScreen)
        o.put("allowHttp", cfg.allowHttp)
        o.put("backBehavior", cfg.backBehavior)
        o.put("textZoom", cfg.textZoom)
        o.put("uaMode", cfg.uaMode)
        o.put("browserUa", cfg.browserUa)
        o.put("customUa", cfg.customUa)
        o.put("deviceName", cfg.deviceName)
        o.put("deviceModel", cfg.deviceModel)
        o.put("deviceWidth", cfg.deviceWidth)
        o.put("deviceHeight", cfg.deviceHeight)
        o.put("deviceDpr", cfg.deviceDpr)
        o.put("viewportMode", cfg.viewportMode)
        o.put("viewportWidth", cfg.viewportWidth)
        o.put("viewportHeight", cfg.viewportHeight)
        o.put("initialScale", cfg.initialScale)
        o.put("keyboardMode", cfg.keyboardMode)
        o.put("imageRepair", cfg.imageRepair)
        o.put("scrollMemory", cfg.scrollMemory)
        o.put("backState", cfg.backState)
        o.put("cookiePersist", cfg.cookiePersist)
        o.put("databaseStorage", cfg.databaseStorage)
        o.put("thirdPartyCookies", cfg.thirdPartyCookies)
        o.put("clipboardBridge", cfg.clipboardBridge)
        o.put("notificationBridge", cfg.notificationBridge)
        o.put("appCallback", cfg.appCallback)
        o.put("webShare", cfg.webShare)
        o.put("receiveShare", cfg.receiveShare)
        o.put("openFile", cfg.openFile)
        o.put("base64Decode", cfg.base64Decode)
        o.put("blobDownload", cfg.blobDownload)
        o.put("downloadLocation", cfg.downloadLocation)
        o.put("kernelSpoof", cfg.kernelSpoof)
        o.put("mixedContent", cfg.mixedContent)
        o.put("corsBypass", cfg.corsBypass)
        o.put("injectCss", cfg.injectCss)
        o.put("injectJs", cfg.injectJs)
        o.put("errorHtml", cfg.errorHtml)
        o.put("notifications", cfg.notifications)
        o.put("downloads", cfg.downloads)
        o.put("downloadDoneDialog", cfg.downloadDoneDialog)
        o.put("externalBrowser", cfg.externalBrowser)
        o.put("nativeDialogs", cfg.nativeDialogs)
        o.put("dialogStyle", cfg.dialogStyle)
        o.put("offline", offline)
        o.put("autoRefresh", cfg.autoRefresh)
        o.put("hotUpdateUrl", cfg.hotUpdateUrl)
        val nav = JSONArray()
        val list = cfg.bottomNav.filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
            .ifEmpty { listOf(PackNav("主页", cfg.url)) }
        for (n in list.take(5)) {
            nav.put(JSONObject().put("label", n.label.ifBlank { "页面" }).put("url", n.url))
        }
        o.put("bottomNav", nav)
        val perms = JSONArray()
        (cfg.permissions + cfg.customPermissions).distinct().forEach { perms.put(it) }
        o.put("permissions", perms)
        return o.toString()
    }

    private fun splashBytes(path: String): ByteArray? {
        val b = runCatching { ImageDecode.decode(File(path)) }.getOrNull() ?: return null
        val maxW = 1080
        val maxH = 1920
        val scale = minOf(maxW.toFloat() / b.width, maxH.toFloat() / b.height, 1f)
        val out = if (scale < 1f) Bitmap.createScaledBitmap(
            b,
            (b.width * scale).toInt().coerceAtLeast(1),
            (b.height * scale).toInt().coerceAtLeast(1),
            true,
        ) else b
        val bytes = java.io.ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.PNG, 92, bytes)
        return bytes.toByteArray()
    }

    /**
     * WebView.evaluateJavascript 返回的是 JSON 编码后的字符串，不是原始 HTML。
     * 直接写进 index.html 会把 `\u003Chtml`、`\"` 当成正文，打包后的 APK 就显示源码。
     * Tabs.evalJs 保持原样（其它调用依赖 JSON 结构），这里在写入离线包前统一解码。
     */
    private fun decodeEvalString(raw: String?): String? {
        if (raw == null) return null
        val t = raw.trim()
        if (t.isEmpty() || t == "null") return null
        if (t.startsWith("\"")) {
            runCatching { (JSONTokener(t).nextValue() as? String) }.getOrNull()?.let { return it }
        }
        // 少数 WebView 版本/桥接实现会把外层 JSON 引号去掉，但内部仍是 \u003C、\" 转义。
        // 只要检测到 JSON 转义特征，就按 JSON 字符串规则还原，否则原样返回普通 HTML。
        if (!t.contains("\\u003C") && !t.contains("\\u003c") && !t.contains("\\\"")) return raw
        return runCatching { unescapeJsonString(t) }.getOrDefault(raw)
    }

    /** 手动还原 JSON 字符串里的常见转义，兼容外层引号已被去掉的返回值。 */
    private fun unescapeJsonString(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    'u' -> {
                        val hex = raw.substring(i + 2, (i + 6).coerceAtMost(raw.length))
                        val code = hex.toIntOrNull(16)
                        if (code != null && hex.length == 4) {
                            sb.append(code.toChar())
                            i += 6
                            continue
                        }
                        sb.append(c)
                    }
                    '"' -> { sb.append('"'); i += 2; continue }
                    '\\' -> { sb.append('\\'); i += 2; continue }
                    '/' -> { sb.append('/'); i += 2; continue }
                    'n' -> { sb.append('\n'); i += 2; continue }
                    'r' -> { sb.append('\r'); i += 2; continue }
                    't' -> { sb.append('\t'); i += 2; continue }
                    'b' -> { sb.append('\b'); i += 2; continue }
                    'f' -> { sb.append('\u000C'); i += 2; continue }
                    else -> sb.append(c)
                }
            } else sb.append(c)
            i++
        }
        return sb.toString()
    }

    private fun templateMeta(template: File): PackManifest.Meta {
        return runCatching {
            ZipFile(template).use { zip ->
                val e = zip.getEntry("assets/qf/shell_meta.json") ?: return@use PackManifest.Meta()
                val text = zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
                val o = JSONObject(text)
                PackManifest.Meta(
                    icon = o.optInt("icon", 0x7f080000),
                    roundIcon = o.optInt("roundIcon", 0x7f080000),
                    theme = o.optInt("theme", 0x7f0a0000),
                    paths = o.optInt("paths", 0x7f0c0000),
                    widgetInfo = o.optInt("widgetInfo", 0x7f0c0001),
                )
            }
        }.getOrDefault(PackManifest.Meta())
    }
}
