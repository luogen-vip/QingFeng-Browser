package com.qingfeng.browser.features.packer

import android.content.Context
import android.graphics.Bitmap
import android.content.pm.PackageManager
import com.qingfeng.browser.core.ImageDecode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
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
            val icon = PackerIcons.load(
                cfg.url,
                cfg.appName,
                iconSource,
                cfg.themeColor,
                cfg.iconAuto,
            ) ?: PackerIcons.letter(cfg.appName.ifBlank { "Q" }, cfg.themeColor)
            val iconFiles = PackerIcons.replacements(template, icon, cfg.themeColor)

            onProgress(PackProgress("生成清单", 22, "写入包名、版本、权限与组件"))
            val meta = templateMeta(template)
            val manifest = PackManifest.build(cfg, meta)

            var offlineFiles: Map<String, ByteArray> = emptyMap()
            if (cfg.offline) {
                onProgress(PackProgress("抓取离线资源", 28, "抓取首页、样式、脚本与图片"))
                val snap = OfflineSnapshot.capture(cfg.url) { p ->
                    onProgress(PackProgress("抓取离线资源", 28 + (p * 16 / 100), "已抓取 ${p.coerceAtMost(99)}%"))
                }
                if (snap.files.isEmpty()) throw PackBuildException("离线抓取失败：页面没有返回可保存的内容")
                offlineFiles = snap.files
            }

            onProgress(PackProgress("写入配置", 46, "生成原生壳配置"))
            val configJson = buildConfigJson(cfg)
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
            if (cfg.offline) additions["assets/qf/offline/index.html"] =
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

    fun validate(cfg: PackConfig) {
        if (!cfg.url.startsWith("http://") && !cfg.url.startsWith("https://")) {
            throw PackBuildException("网页地址必须以 http:// 或 https:// 开头")
        }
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

    private fun buildConfigJson(cfg: PackConfig): String {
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
        o.put("customUa", cfg.customUa)
        o.put("injectCss", cfg.injectCss)
        o.put("injectJs", cfg.injectJs)
        o.put("errorHtml", cfg.errorHtml)
        o.put("notifications", cfg.notifications)
        o.put("downloads", cfg.downloads)
        o.put("externalBrowser", cfg.externalBrowser)
        o.put("nativeDialogs", cfg.nativeDialogs)
        o.put("offline", cfg.offline)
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
