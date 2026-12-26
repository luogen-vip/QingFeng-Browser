package com.qingfeng.browser.features.packer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.ImageDecode
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.ChoiceDialog
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.ProgressLine
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.glassSurface
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun PackerConfigScreen(args: Map<String, String>) {
    val ctx = LocalContext.current
    val c = colors()
    val scope = rememberCoroutineScope()
    val id = args["id"].orEmpty()
    var record by remember(id) { mutableStateOf(PackStore.get(id) ?: PackRecord()) }
    if (record.id.isBlank()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            QText(L("打包记录不存在"), color = c.sub, fontSize = 14.sp)
        }
        return
    }
    var cfg by remember(id) { mutableStateOf(record.config.copy()) }
    var progress by remember { mutableStateOf(PackProgress()) }
    var building by remember { mutableStateOf(record.status == "building") }
    var errorText by remember { mutableStateOf(record.error) }
    var permissionDialog by remember { mutableStateOf(false) }
    var warnings by remember { mutableStateOf<List<String>?>(null) }
    var done by remember { mutableStateOf<PackRecord?>(null) }
    var aliasChoices by remember { mutableStateOf<List<KeyDescriptor>?>(null) }
    var aliasError by remember { mutableStateOf("") }
    var iconBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var iconTick by remember { mutableStateOf(0) }
    // 用户手动选过图标后，网页探测/自动抓取不能再回头覆盖它。
    var iconManual by remember(id) { mutableStateOf(record.config.iconPath.isNotBlank() && !record.config.iconAuto) }
    var splashBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var splashTick by remember { mutableStateOf(0) }
    var packageTip by remember { mutableStateOf("") }
    var confirmDeleteKey by remember { mutableStateOf(false) }
    var zipName by remember { mutableStateOf(File(cfg.localZipPath).name.takeIf { cfg.localZipPath.isNotBlank() } ?: "") }
    var previewOpen by remember { mutableStateOf(false) }
    var dialogStylePicker by remember { mutableStateOf(false) }

    fun setUrl(v: String) {
        val old = cfg.url
        cfg = cfg.copy(url = v)
        // 默认只有一个“主页”时，网页地址就是它的地址；不同步会让 startUrl 与底部导航
        // 指向两个不同的页面，生成 APK 后可能打开空白/旧页面。
        if (cfg.bottomNav.size == 1 && cfg.bottomNav[0].url == old) {
            cfg = cfg.copy(bottomNav = listOf(cfg.bottomNav[0].copy(url = v)))
        }
    }

    fun save() {
        record.config = cfg
        PackStore.update(record)
    }

    // 编辑中的配置边输边存：输入框每改一次延迟 300ms 写盘，避免切后台/进程被杀后丢内容。
    LaunchedEffect(cfg) {
        delay(300)
        save()
    }
    // 退到后台时再兜底保存一次，不能依赖用户点“打包”才保存。
    val latestCfg = rememberUpdatedState(cfg)
    val latestRecord = rememberUpdatedState(record)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                latestRecord.value.config = latestCfg.value
                PackStore.update(latestRecord.value)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun doBuild() {
        save()
        // 已经产出过安装包的记录，再次打包时新建一条记录，保留旧 APK。
        // 这样工作台里每个历史版本都有自己的图标和“删除安装包”入口，
        // 不会像以前一样直接覆盖同一个 apk 文件、旧包凭空消失。
        if (record.apkPath.isNotBlank() || record.status == "built") {
            val oldIcon = cfg.iconPath.ifBlank {
                PackStore.iconFile(record.id).takeIf { it.exists() }?.absolutePath.orEmpty()
            }
            val oldSplash = cfg.splashPath.ifBlank {
                PackStore.splashFile(record.id).takeIf { it.exists() }?.absolutePath.orEmpty()
            }
            val fresh = PackStore.create(cfg.copy())
            val newIcon = copyPackAsset(oldIcon, PackStore.iconFile(fresh.id))
            val newSplash = copyPackAsset(oldSplash, PackStore.splashFile(fresh.id))
            fresh.config = fresh.config.copy(iconPath = newIcon, splashPath = newSplash)
            PackStore.update(fresh)
            record = fresh
            cfg = fresh.config.copy()
        }
        record.status = "building"
        record.error = ""
        PackStore.update(record)
        building = true
        progress = PackProgress("准备", 2, "")
        scope.launch {
            try {
                val res = PackEngine.build(ctx, record) { p ->
                    scope.launch(Dispatchers.Main) { progress = p }
                }
                PackStore.update(res)
                done = res
                building = false
            } catch (t: Throwable) {
                record.status = "failed"
                record.error = t.message ?: L("打包失败")
                PackStore.update(record)
                errorText = record.error
                building = false
                progress = PackProgress()
            }
        }
    }

    fun startBuild() {
        try {
            PackEngine.validate(cfg)
        } catch (t: Throwable) {
            Toasts.show(t.message ?: L("配置不完整"))
            return
        }
        scope.launch {
            val pre = withContext(Dispatchers.IO) { PackPreflight.inspect(ctx, cfg) }
            val list = pre.warnings.toMutableList()
            if (record.builtPackage.isNotBlank() && cfg.packageName != record.builtPackage) {
                list += L("包名已修改：会生成一个新应用，不会覆盖原来的安装包。")
            }
            if (pre.blocking.isNotBlank()) {
                Toasts.show(pre.blocking)
                return@launch
            }
            if (list.isEmpty()) doBuild() else warnings = list
        }
    }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val out = File(ctx.filesDir, "pack_local_${record.id}.zip")
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { input.copyTo(it) }
                    } != null
                }.getOrDefault(false)
            }
            if (!ok || out.length() <= 0) {
                Toasts.show(L("无法读取这个 ZIP 文件"))
            } else {
                cfg = cfg.copy(localZipPath = out.absolutePath, sourceMode = "zip")
                zipName = out.name
            }
        }
    }

    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val b = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (b == null) {
                Toasts.show(L("无法读取这张图片，请换一张"))
                return@launch
            }
            val out = PackStore.iconFile(record.id)
            out.parentFile?.mkdirs()
            withContext(Dispatchers.IO) {
                out.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            iconManual = true
            cfg = cfg.copy(iconPath = out.absolutePath, iconAuto = false)
            iconBitmap = b
            iconTick++
        }
    }

    val splashPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val b = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
            }
            if (b == null) {
                Toasts.show(L("无法读取这张图片，请换一张"))
                return@launch
            }
            val out = PackStore.splashFile(record.id)
            out.parentFile?.mkdirs()
            withContext(Dispatchers.IO) {
                out.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 96, it) }
            }
            cfg = cfg.copy(splashPath = out.absolutePath)
            splashBitmap = b
            splashTick++
        }
    }

    val keyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val tmp = File(ctx.cacheDir, "keystore-pick-${System.currentTimeMillis()}")
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        tmp.outputStream().use { input.copyTo(it) }
                    }
                    val copied = PackerKeystore.copyInto(ctx, tmp)
                    tmp.delete()
                    copied
                }.getOrNull()
            }
            if (ok == null) {
                Toasts.show(L("无法读取密钥库文件"))
                return@launch
            }
            cfg = cfg.copy(keystorePath = ok.absolutePath, signingMode = "custom", keyAlias = "")
            aliasError = ""
            Toasts.show(L("密钥库已导入，请填写密码并读取别名"))
        }
    }

    fun loadAliases() {
        if (cfg.keystorePath.isBlank()) {
            Toasts.show(L("请先导入密钥库"))
            return
        }
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching {
                    PackerKeystore.inspect(File(cfg.keystorePath), cfg.storePassword, cfg.keyPassword)
                }
            }
            val ok = list.getOrNull()
            if (ok.isNullOrEmpty()) {
                aliasError = list.exceptionOrNull()?.message ?: L("密钥库里没有可用私钥")
                Toasts.show(aliasError)
            } else {
                if (ok.size == 1) cfg = cfg.copy(keyAlias = ok.first().alias)
                aliasChoices = ok
                aliasError = ""
            }
        }
    }

    LaunchedEffect(cfg.iconPath, iconTick) {
        iconBitmap = if (cfg.iconPath.isNotBlank()) withContext(Dispatchers.IO) { ImageDecode.decode(File(cfg.iconPath)) } else null
    }

    LaunchedEffect(cfg.splashPath, splashTick) {
        splashBitmap = if (cfg.splashPath.isNotBlank()) withContext(Dispatchers.IO) { ImageDecode.decode(File(cfg.splashPath)) } else null
    }

    // 首次打开草稿时读取网页标题、theme-color 与 PWA 图标；只补空值，不覆盖用户已经输入的内容。
    LaunchedEffect(record.id) {
        if (record.status != "draft" || cfg.url.isBlank()) return@LaunchedEffect
        // HTML 抓不到时仍继续尝试 favicon：有的站点首页拒绝脚本抓取，但根目录图标可用。
        val probe = withContext(Dispatchers.IO) { PackProbe.read(cfg.url) } ?: PackProbe.Result()
        val probeName = probe.manifestName.ifBlank { probe.title }.trim().take(24)
            .takeIf { it.isNotBlank() && !it.equals("www", true) && !it.startsWith("www.", true) }.orEmpty()
        val currentLooksAuto = cfg.nameAuto || cfg.appName.isBlank() || cfg.appName == L("网页应用")
        val newName = if (currentLooksAuto) probeName.ifBlank { PackEngine.siteName(cfg.url) } else cfg.appName
        val latest = latestCfg.value
        var newIcon = latest.iconPath
        if (!iconManual && newIcon.isBlank() && latest.iconAuto) {
            // 配置页也先抓一次 favicon：坏掉的 ICO、JS 空壳首页都能在这里回退，
            // 不必等到点“开始打包”才看见图标还是模板默认图。
            val fetched = probe.icon ?: withContext(Dispatchers.IO) {
                PackerIcons.load(cfg.url, newName.ifBlank { cfg.appName }, "", cfg.themeColor, true)?.let { bmp ->
                    val out = java.io.ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
            }
            if (fetched != null) {
                val f = PackStore.iconFile(record.id)
                f.parentFile?.mkdirs()
                runCatching { f.writeBytes(fetched) }
                if (f.exists() && f.length() > 0) newIcon = f.absolutePath
            }
        }
        // 必须用 latestCfg.value 写回：这个 LaunchedEffect 是在打开页面时启动的，
        // 网页探测可能比用户选图更慢。如果拿旧 cfg 整体 copy，会把用户刚选的图标路径覆盖掉，
        // 表现就是“上传成功、预览还是自动图标”，但打包后 APK 用的是正确图标。
        val now = latestCfg.value
        // 用户在探测期间换了网址：旧网址的标题/图标不能写进新网址的配置。
        if (now.url != cfg.url) return@LaunchedEffect
        // 应用名、主题色、启动色也要以“写回这一刻”的值为准：探测期间用户可能刚改了名字或颜色，
        // 用打开页面时的旧 cfg 判断会自动覆盖用户输入，表现和图标被覆盖一样。
        val autoNameNow = now.nameAuto || now.appName.isBlank() || now.appName == L("网页应用")
        val themeNow = if (now.themeColor.equals("#2F6BFF", true) && probe.themeColor.isNotBlank()) probe.themeColor else now.themeColor
        val splashNow = if (now.splashColor.equals("#2F6BFF", true) && probe.themeColor.isNotBlank()) probe.themeColor else now.splashColor
        cfg = now.copy(
            appName = if (autoNameNow) newName.ifBlank { now.appName } else now.appName,
            nameAuto = autoNameNow,
            themeColor = themeNow,
            splashColor = splashNow,
            iconPath = if (iconManual) now.iconPath else newIcon,
            iconAuto = now.iconAuto,
        )
    }

    BackHandler { save(); Router.pop() }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("编辑后打包"), { save(); Router.pop() }, actions = {
            QButton(L("保存"), { save(); Toasts.show(L("配置已保存")) }, style = BtnStyle.Text, height = 36.dp, fontSize = 13.sp)
        })

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 100.dp),
        ) {
            if (record.status == "built") {
                BuiltBanner(record, onInstall = {
                    val msg = PackInstall.install(ctx, record)
                    if (msg != null) Toasts.show(msg)
                }, onShare = {
                    val msg = PackShare.share(ctx, record)
                    if (msg != null) Toasts.show(msg)
                })
            }

            if (record.status == "failed" && errorText.isNotBlank()) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.danger.copy(alpha = 0.08f))
                        .padding(12.dp),
                ) {
                    QText(L("上次打包失败"), color = c.danger, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(3.dp))
                    QText(errorText, color = c.danger, fontSize = 12.sp)
                }
            }

            PackerPreviewCard(cfg, iconBitmap, splashBitmap) { previewOpen = true }

            SettingGroup(title = L("基本信息")) {
                Column(Modifier.padding(14.dp)) {
                    QText(L("内容来源"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf(L("网址"), "HTML", "ZIP"),
                        when (cfg.sourceMode) { "html" -> 1; "zip" -> 2; else -> 0 },
                        { i -> cfg = cfg.copy(sourceMode = when (i) { 1 -> "html"; 2 -> "zip"; else -> "url" }) },
                    )
                    Spacer(Modifier.height(10.dp))
                    when (cfg.sourceMode) {
                        "html" -> {
                            Field(
                                L("HTML 代码"), cfg.localHtml, { cfg = cfg.copy(localHtml = it) },
                                L("粘贴完整 HTML；图片/样式可以使用在线地址"),
                                singleLine = false, maxLines = 10,
                            )
                            Spacer(Modifier.height(4.dp))
                            QText(L("打包后从本地加载，不依赖服务器；也可以在上面填一个资源根地址。"), color = c.sub, fontSize = 11.sp)
                            Spacer(Modifier.height(10.dp))
                            Field(L("云端热更新 ZIP 地址（可选）"), cfg.hotUpdateUrl, { cfg = cfg.copy(hotUpdateUrl = it) }, "https://example.com/update.zip", KeyboardType.Uri)
                        }
                        "zip" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                QText(zipName.ifBlank { L("还没有选择 ZIP") }, modifier = Modifier.weight(1f), fontSize = 13.sp, maxLines = 1)
                                QButton(L("选择 ZIP"), { zipPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, style = BtnStyle.Outline)
                            }
                            Spacer(Modifier.height(4.dp))
                            QText(L("ZIP 里必须包含 index.html；解压后作为离线页面打包。"), color = c.sub, fontSize = 11.sp)
                            Spacer(Modifier.height(10.dp))
                            Field(L("云端热更新 ZIP 地址（可选）"), cfg.hotUpdateUrl, { cfg = cfg.copy(hotUpdateUrl = it) }, "https://example.com/update.zip", KeyboardType.Uri)
                            QText(L("每次启动会静默检查；新 ZIP 含 index.html 时替换本地离线包。"), color = c.sub, fontSize = 11.sp)
                        }
                        else -> Field(L("网页地址"), cfg.url, { setUrl(it) }, "https://example.com", KeyboardType.Uri)
                    }
                    Spacer(Modifier.height(10.dp))
                    Field(
                        L("应用名称"), cfg.appName,
                        { cfg = cfg.copy(appName = it, nameAuto = false) },
                        L("显示在桌面上的名字"),
                    )
                    Spacer(Modifier.height(4.dp))
                    QText(L("建议 2~10 个字，太长会被桌面截断。"), color = c.sub, fontSize = 11.sp)
                    Spacer(Modifier.height(10.dp))
                    Field(
                        L("包名"), cfg.packageName, {
                            cfg = cfg.copy(packageName = it.trim())
                            packageTip = if (it.isNotBlank() && !PackEngine.validPackage(it.trim())) L("包名格式不正确") else ""
                        },
                        "com.example.app", KeyboardType.Ascii,
                        trailing = {
                            QIconButton("refresh", {
                                cfg = cfg.copy(packageName = PackEngine.randomPackage())
                                packageTip = ""
                            }, size = 28.dp, iconSize = 17.dp)
                        },
                    )
                    if (packageTip.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        QText(packageTip, color = c.danger, fontSize = 11.sp)
                    } else {
                        Spacer(Modifier.height(3.dp))
                        QText(L("同一包名只能覆盖同签名的应用；不同签名会安装冲突。"), color = c.sub, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Field(L("版本名称"), cfg.versionName, { cfg = cfg.copy(versionName = it) }, "1.0.0")
                        }
                        Column(Modifier.weight(1f)) {
                            Field(
                                L("版本号"), cfg.versionCode.toString(),
                                { n -> cfg = cfg.copy(versionCode = n.filter { it.isDigit() }.toIntOrNull() ?: cfg.versionCode) },
                                "1", KeyboardType.Number,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    QText(L("屏幕方向"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf(L("自动"), L("竖屏"), L("横屏")),
                        when (cfg.orientation) { "portrait" -> 1; "landscape" -> 2; else -> 0 },
                        { i -> cfg = cfg.copy(orientation = when (i) { 1 -> "portrait"; 2 -> "landscape"; else -> "auto" }) },
                    )
                }
            }

            SettingGroup(title = L("图标与启动图")) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val fallbackIcon = remember(cfg.appName, cfg.themeColor) {
                            PackerIcons.avatar(cfg.appName.ifBlank { "Q" }, cfg.themeColor)
                        }
                        Box(
                            Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = iconBitmap
                            if (bmp != null) {
                                Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize())
                            } else {
                                Image(fallbackIcon.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            QText(if (cfg.iconAuto) L("自动抓取网站图标") else L("使用自定义图标"), fontSize = 14.sp)
                            Spacer(Modifier.height(3.dp))
                            QText(
                                if (cfg.iconPath.isBlank()) L("打包时会从网站 favicon / touch icon 自动抓取，失败则用首字母图标。")
                                else L("已选择本地图片，会自动生成自适应图标和圆形图标。"),
                                color = c.sub, fontSize = 11.sp, maxLines = 3,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        QButton(L("选择"), { iconPicker.launch(arrayOf("image/*")) }, style = BtnStyle.Outline, height = 34.dp, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        L("自动抓取网站图标"),
                        cfg.iconAuto,
                        { cfg = cfg.copy(iconAuto = it) },
                        summary = L("关闭后优先使用自定义图标；没有自定义图时使用应用名首字母生成。"),
                    )
                    if (cfg.iconPath.isNotBlank()) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            QText(File(cfg.iconPath).name, color = c.sub, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            QText(L("清除"), color = c.primary, fontSize = 12.sp, modifier = Modifier.tap {
                                val old = cfg.iconPath
                                iconManual = false
                                cfg = cfg.copy(iconPath = "", iconAuto = true)
                                runCatching { File(old).delete() }
                                iconBitmap = null
                            })
                        }
                    }
                    Divider(Modifier.padding(vertical = 10.dp))
                    SwitchRow(L("显示启动页"), cfg.splash, { cfg = cfg.copy(splash = it) }, summary = L("冷启动时只显示应用图标，避免白屏和过时的大色块。"))
                    if (cfg.splash) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val splashFallback = remember(cfg.appName, cfg.themeColor) {
                                PackerIcons.avatar(cfg.appName.ifBlank { "Q" }, cfg.themeColor)
                            }
                            Box(
                                Modifier.size(64.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (cfg.darkMode) Color(0xFF0F1115) else Color(0xFFF7FAFF)),
                                contentAlignment = Alignment.Center,
                            ) {
                                val bmp = splashBitmap
                                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize())
                                else Image(splashFallback.asImageBitmap(), null, Modifier.size(40.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                QText(if (cfg.splashPath.isBlank()) L("启动图（可选）") else L("已选择启动图"), fontSize = 14.sp)
                                Spacer(Modifier.height(3.dp))
                                QText(L("不选时只显示应用图标；选择图片后按图片全屏展示。建议竖图 1080x1920。"), color = c.sub, fontSize = 11.sp)
                            }
                            QButton(L("选择"), { splashPicker.launch(arrayOf("image/*")) }, style = BtnStyle.Outline, height = 34.dp, fontSize = 12.sp)
                        }
                        if (cfg.splashPath.isNotBlank()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                QText(File(cfg.splashPath).name, color = c.sub, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                QText(L("清除"), color = c.primary, fontSize = 12.sp, modifier = Modifier.tap {
                                    val old = cfg.splashPath
                                    cfg = cfg.copy(splashPath = "")
                                    runCatching { File(old).delete() }
                                    splashBitmap = null
                                })
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    QText(L("主题色"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    ColorPicker(cfg.themeColor, { cfg = cfg.copy(themeColor = it) })
                    Spacer(Modifier.height(10.dp))
                    QText(L("启动背景色"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    ColorPicker(cfg.splashColor, { cfg = cfg.copy(splashColor = it) })
                    Spacer(Modifier.height(10.dp))
                    QText(L("底部导航/系统导航栏颜色"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    ColorPicker(cfg.navColor, { cfg = cfg.copy(navColor = it) })
                }
            }

            SettingGroup(title = L("权限")) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth().tap { permissionDialog = true }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            QText(L("已选择 ${cfg.permissions.size} 项权限"), fontSize = 14.sp)
                            Spacer(Modifier.height(2.dp))
                            QText(L("相机、相册、录音、定位、存储、通知、蓝牙、短信等，全部可勾选。"), color = c.sub, fontSize = 11.sp)
                        }
                        com.qingfeng.browser.ui.Icon("chevron_right", tint = c.sub, size = 18.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Field(
                        L("额外权限（逗号分隔）"), cfg.customPermissions.joinToString(","),
                        { cfg = cfg.copy(customPermissions = it.split(',', '，').map { s -> s.trim() }.filter { s -> s.isNotBlank() }) },
                        "android.permission.XXX, android.permission.YYY", KeyboardType.Ascii,
                    )
                    Spacer(Modifier.height(5.dp))
                    QText(L("额外权限只写完整名称；不确定就不要填。"), color = c.sub, fontSize = 11.sp)
                }
            }

            SettingGroup(title = L("原生体验")) {
                Column {
                    SwitchRow(L("下拉刷新"), cfg.pullRefresh, { cfg = cfg.copy(pullRefresh = it) }, summary = L("网页到顶部后下拉触发刷新。"))
                    SwitchRow(L("回到前台自动刷新"), cfg.autoRefresh, { cfg = cfg.copy(autoRefresh = it) }, summary = L("网址模式：离开超过 30 秒再回来时重新加载，拿到网页最新内容。"))
                    SwitchRow(L("顶部细进度条"), cfg.showProgress, { cfg = cfg.copy(showProgress = it) })
                    SwitchRow(
                        L("整页加载"), cfg.smoothLoad, { cfg = cfg.copy(smoothLoad = it) },
                        summary = L("先显示应用图标和背景，页面就绪后整体淡入，避免看到网页骨架或白屏转圈。"),
                    )
                    SwitchRow(L("允许双指缩放"), cfg.zoom, { cfg = cfg.copy(zoom = it) })
                    SwitchRow(L("启用 JavaScript"), cfg.javaScript, { cfg = cfg.copy(javaScript = it) })
                    SwitchRow(L("DOM 存储"), cfg.domStorage, { cfg = cfg.copy(domStorage = it) }, summary = L("关闭后部分网站无法登录或保存状态。"))
                    SwitchRow(L("网页深色模式"), cfg.darkMode, { cfg = cfg.copy(darkMode = it) }, summary = L("强制网页使用深色配色，不是所有网站都适配。"))
                    SwitchRow(L("保持屏幕常亮"), cfg.keepScreenOn, { cfg = cfg.copy(keepScreenOn = it) })
                    SwitchRow(L("沉浸式全屏"), cfg.fullScreen, { cfg = cfg.copy(fullScreen = it) }, summary = L("隐藏状态栏和导航栏，适合视频、游戏类网页。"))
                    SwitchRow(L("原生弹窗"), cfg.nativeDialogs, { cfg = cfg.copy(nativeDialogs = it) }, summary = L("把网页 alert/confirm/prompt 换成系统风格弹窗。"))
                    SettingRow(
                        L("弹窗样式"),
                        summary = when (cfg.dialogStyle) {
                            "system_round" -> L("系统圆角：保留原生 AlertDialog，圆角实色背景")
                            else -> L("系统直角：和当前系统弹窗一致的直角样式")
                        },
                        onClick = { dialogStylePicker = true },
                        leading = { com.qingfeng.browser.ui.Icon("layers", tint = c.primary, size = 22.dp) },
                    )
                    SwitchRow(L("允许 HTTP 明文"), cfg.allowHttp, { cfg = cfg.copy(allowHttp = it) }, summary = L("部分老网站只有 http，开启后才能打开。"))
                    SwitchRow(L("通知"), cfg.notifications, { cfg = cfg.copy(notifications = it) }, summary = L("网页调用通知时使用系统通知；无服务器时只能是本地通知。"))
                    SwitchRow(L("创建桌面快捷方式"), cfg.autoShortcut, { cfg = cfg.copy(autoShortcut = it) }, summary = L("首次启动时请求系统添加桌面快捷方式，部分桌面不会弹出确认框。"))
                    SwitchRow(L("桌面小组件"), cfg.widget, { cfg = cfg.copy(widget = it) }, summary = L("在桌面添加 4x2 小组件，显示应用图标和名称，点击直接打开。"))
                    SwitchRow(L("下载管理"), cfg.downloads, { cfg = cfg.copy(downloads = it) }, summary = L("支持网页下载文件并打开系统安装器。"))
                    SwitchRow(L("下载完成应用内弹窗"), cfg.downloadDoneDialog, { cfg = cfg.copy(downloadDoneDialog = it) }, summary = L("下载完成后在应用内直接弹出安装/打开/删除；系统通知权限被关也能操作。"))
                    SwitchRow(L("外部链接用系统浏览器"), cfg.externalBrowser, { cfg = cfg.copy(externalBrowser = it) })
                    Divider(Modifier.padding(vertical = 8.dp))
                    QText(L("返回键行为"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf(L("确认退出"), L("直接退出"), L("最小化")),
                        when (cfg.backBehavior) { "exit" -> 1; "minimize" -> 2; else -> 0 },
                        { i -> cfg = cfg.copy(backBehavior = when (i) { 1 -> "exit"; 2 -> "minimize"; else -> "confirm" }) },
                    )
                    Spacer(Modifier.height(10.dp))
                    QText(L("文字缩放 ${cfg.textZoom}%"), color = c.sub, fontSize = 12.sp)
                    QSlider(
                        (cfg.textZoom / 100f).coerceIn(0.8f, 1.5f),
                        { cfg = cfg.copy(textZoom = (it * 100).roundToInt()) },
                        valueRange = 0.8f..1.5f,
                    )
                }
            }

            SettingGroup(title = L("扩展网络")) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth().tap {
                        Router.push("app_packer_advanced", mapOf("id" to record.id))
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            QText(L("设备伪装、浏览器伪装、存储与 API 桥接"), fontSize = 14.sp)
                            Spacer(Modifier.height(3.dp))
                            QText(L("设备预设/自定义、UA、视口、Cookie、数据库、剪贴板/通知/分享、Blob 下载、CORS、键盘模式等。"), color = c.sub, fontSize = 11.sp)
                        }
                        QText(L("进入"), color = c.primary, fontSize = 12.sp)
                    }
                }
            }

            SettingGroup(title = L("浏览器标识 UA")) {
                Column(Modifier.padding(14.dp)) {
                    Segmented(
                        listOf(L("手机"), L("电脑"), L("自定义")),
                        when (cfg.uaMode) { "desktop" -> 1; "custom" -> 2; else -> 0 },
                        { i -> cfg = cfg.copy(uaMode = when (i) { 1 -> "desktop"; 2 -> "custom"; else -> "mobile" }) },
                    )
                    if (cfg.uaMode == "custom") {
                        Spacer(Modifier.height(8.dp))
                        Field(L("自定义 UA"), cfg.customUa, { cfg = cfg.copy(customUa = it) }, "Mozilla/5.0 ...", KeyboardType.Ascii)
                    }
                    Spacer(Modifier.height(6.dp))
                    QText(L("壳端会去掉 WebView 的 “; wv” 标记，并注入少量指纹补丁；但无法保证 100% 不被网站识别为 WebView。"), color = c.sub, fontSize = 11.sp)
                }
            }

            SettingGroup(title = L("底部导航（多页应用）")) {
                Column(Modifier.padding(14.dp)) {
                    cfg.bottomNav.forEachIndexed { i, nav ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(0.34f)) {
                                Field(L("名称"), nav.label, { v ->
                                    cfg = cfg.copy(bottomNav = cfg.bottomNav.toMutableList().also { it[i] = nav.copy(label = v) })
                                }, L("主页"))
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(0.66f)) {
                                Field(L("网址"), nav.url, { v ->
                                    cfg = cfg.copy(bottomNav = cfg.bottomNav.toMutableList().also { it[i] = nav.copy(url = v) })
                                }, "https://...")
                            }
                            Spacer(Modifier.width(4.dp))
                            QIconButton("trash", {
                                cfg = cfg.copy(bottomNav = cfg.bottomNav.filterIndexed { index, _ -> index != i })
                            }, size = 30.dp, iconSize = 16.dp)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (cfg.bottomNav.size < 5) {
                        QButton(L("添加一页"), {
                            cfg = cfg.copy(bottomNav = cfg.bottomNav + PackNav(L("页面"), ""))
                        }, style = BtnStyle.Outline, height = 36.dp, fontSize = 12.sp, icon = "plus")
                    }
                    if (cfg.bottomNav.isEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        QText(L("不添加时默认只显示主页，没有底部导航。最多 5 页。"), color = c.sub, fontSize = 11.sp)
                    }
                }
            }

            SettingGroup(title = L("高级注入与离线")) {
                Column(Modifier.padding(14.dp)) {
                    SwitchRow(L("抓取静态离线资源"), cfg.offline, { cfg = cfg.copy(offline = it) }, summary = L("保存首页、CSS、JS、图片；动态接口、登录态页面无法完整离线。"))
                    Spacer(Modifier.height(10.dp))
                    Field(L("注入 CSS"), cfg.injectCss, { cfg = cfg.copy(injectCss = it) }, "body{...}", KeyboardType.Ascii, singleLine = false, maxLines = 5)
                    Spacer(Modifier.height(10.dp))
                    Field(L("注入 JavaScript"), cfg.injectJs, { cfg = cfg.copy(injectJs = it) }, "(function(){ ... })()", KeyboardType.Ascii, singleLine = false, maxLines = 6)
                    Spacer(Modifier.height(10.dp))
                    Field(L("自定义错误页 HTML"), cfg.errorHtml, { cfg = cfg.copy(errorHtml = it) }, "<html>...</html>", KeyboardType.Ascii, singleLine = false, maxLines = 6)
                    Spacer(Modifier.height(5.dp))
                    QText(L("留空时使用壳内置的深色错误页；填写后会完整替换系统 WebView 错误页。"), color = c.sub, fontSize = 11.sp)
                }
            }

            SettingGroup(title = L("签名")) {
                Column(Modifier.padding(14.dp)) {
                    Segmented(
                        listOf(L("正式版"), L("调试版")),
                        if (cfg.buildType == "debug") 1 else 0,
                        { i -> cfg = cfg.copy(buildType = if (i == 1) "debug" else "release") },
                    )
                    Spacer(Modifier.height(10.dp))
                    if (cfg.buildType == "debug") {
                        QText(L("调试版使用内置调试证书，方便覆盖安装测试；正式分发请切回正式版。"), color = c.sub, fontSize = 11.sp)
                    } else {
                        Segmented(
                            listOf(L("默认签名"), L("自定义密钥库")),
                            if (cfg.signingMode == "custom") 1 else 0,
                            { i -> cfg = cfg.copy(signingMode = if (i == 1) "custom" else "default") },
                        )
                    }
                    if (cfg.buildType != "debug" && cfg.signingMode == "custom") {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                QText(if (cfg.keystorePath.isBlank()) L("未导入密钥库") else File(cfg.keystorePath).name, fontSize = 13.sp, maxLines = 1)
                                Spacer(Modifier.height(2.dp))
                                QText(L("支持 .jks / .p12 / .bks；证书密码和私钥密码可以不同。"), color = c.sub, fontSize = 11.sp)
                            }
                            QButton(L("导入"), { keyPicker.launch(arrayOf("*/*")) }, style = BtnStyle.Outline, height = 34.dp, fontSize = 12.sp)
                        }
                        if (cfg.keystorePath.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Field(L("证书库密码"), cfg.storePassword, { cfg = cfg.copy(storePassword = it) }, L("store password"), KeyboardType.Password, isPassword = true)
                                }
                                Column(Modifier.weight(1f)) {
                                    Field(L("私钥密码"), cfg.keyPassword, { cfg = cfg.copy(keyPassword = it) }, L("留空同证书库密码"), KeyboardType.Password, isPassword = true)
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Field(L("别名"), cfg.keyAlias, { cfg = cfg.copy(keyAlias = it) }, L("留空自动选择唯一别名"), KeyboardType.Ascii)
                                }
                                Spacer(Modifier.width(8.dp))
                                QButton(L("读取别名"), { loadAliases() }, style = BtnStyle.Outline, height = 44.dp, fontSize = 12.sp)
                            }
                            if (aliasError.isNotBlank()) {
                                Spacer(Modifier.height(5.dp))
                                QText(aliasError, color = c.danger, fontSize = 11.sp)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                QText(L("证书指纹会写入打包记录，安装时用于检测签名冲突。"), color = c.sub, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                QText(L("删除密钥"), color = c.danger, fontSize = 11.sp, modifier = Modifier.tap { confirmDeleteKey = true })
                            }
                        }
                    }
                    if (cfg.buildType != "debug" && cfg.signingMode != "custom") {
                        Spacer(Modifier.height(8.dp))
                        QText(L("默认签名是公开的共享证书，仅用于方便安装；上架应用商店请使用自己的密钥库。"), color = c.sub, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
        }

        Column(
            Modifier.fillMaxWidth().background(c.card.copy(alpha = 0.96f)).padding(12.dp).navigationBarsPadding(),
        ) {
            if (building) {
                QText("${progress.phase}  ${progress.percent}%", fontSize = 12.sp, color = c.sub)
                Spacer(Modifier.height(5.dp))
                ProgressLine(progress.percent / 100f)
                Spacer(Modifier.height(3.dp))
                QText(progress.detail, fontSize = 11.sp, color = c.sub, maxLines = 1)
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QButton(
                    L("预览效果"),
                    { previewOpen = true },
                    Modifier.weight(0.36f),
                    style = BtnStyle.Outline,
                    height = 46.dp,
                    icon = "eye",
                )
                QButton(
                    if (building) L("正在打包…") else L("开始打包 APK"),
                    { startBuild() },
                    Modifier.weight(0.64f),
                    style = BtnStyle.Primary,
                    enabled = !building,
                    height = 46.dp,
                    icon = if (building) null else "apk",
                )
            }
            Spacer(Modifier.height(4.dp))
            QText(L("全部在本机完成：不需要服务器，不上传网页内容。"), color = c.sub, fontSize = 10.5.sp)
        }
    }

    if (previewOpen) {
        PackerPreviewDialog(cfg, iconBitmap, splashBitmap) { previewOpen = false }
    }

    if (dialogStylePicker) {
        ChoiceDialog(
            title = L("弹窗样式"),
            options = listOf(
                "system_sharp" to L("系统直角"),
                "system_round" to L("系统圆角"),
            ),
            selected = cfg.dialogStyle,
            onSelect = { v ->
                cfg = cfg.copy(dialogStyle = v)
                dialogStylePicker = false
            },
            onDismiss = { dialogStylePicker = false },
        )
    }

    if (permissionDialog) {
        PackerPermissionsDialog(
            cfg.permissions,
            onDismiss = { permissionDialog = false },
            onApply = { cfg = cfg.copy(permissions = it); permissionDialog = false },
        )
    }

    warnings?.let { list ->
        QDialog(
            onDismiss = { warnings = null },
            title = L("打包前检查"),
            buttons = {
                QButton(L("返回修改"), { warnings = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("仍然打包"), { warnings = null; doBuild() }, Modifier.weight(1f), style = BtnStyle.Primary)
            },
        ) {
            QText(L("发现以下风险，确认后仍会继续："), color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            list.forEach {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    QText("•", color = c.danger, fontSize = 13.sp)
                    Spacer(Modifier.width(6.dp))
                    QText(it, fontSize = 12.5.sp, color = c.text)
                }
            }
            Spacer(Modifier.height(4.dp))
            QText(L("签名冲突时，只能先卸载手机上旧版再安装新包；卸载会清除该应用数据。"), color = c.sub, fontSize = 11.sp)
        }
    }

    aliasChoices?.let { list ->
        ListMenu(
            list.map { k ->
                MenuEntry("key", k.alias, {
                    cfg = cfg.copy(keyAlias = k.alias)
                    aliasChoices = null
                }, subtitle = k.subject + (if (k.hasPrivateKey) "" else "（无可用私钥）"))
            },
            onDismiss = { aliasChoices = null },
            title = L("选择签名别名"),
        )
    }

    done?.let { r ->
        QDialog(
            onDismiss = { done = null },
            title = L("打包完成"),
            buttons = {
                QButton(L("稍后"), { done = null }, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("安装"), {
                    done = null
                    val msg = PackInstall.install(ctx, r)
                    if (msg != null) Toasts.show(msg)
                }, Modifier.weight(1f), style = BtnStyle.Primary, icon = "download")
            },
        ) {
            QText(r.config.appName, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            QText("${r.config.packageName}  ·  v${r.config.versionName}", color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            QText(L("安装包大小 ${com.qingfeng.browser.core.fmtSize(r.apkSize)}，已通过签名与清单校验。"), color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            QText(L("SHA-256：${r.sha256.take(24)}…"), color = c.sub, fontSize = 10.5.sp, maxLines = 2)
            if (r.signingLabel.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                QText(L("签名：${r.signingLabel}"), color = c.sub, fontSize = 10.5.sp)
            }
        }
    }

    if (confirmDeleteKey) {
        ConfirmDialog(
            title = L("删除自定义密钥库"),
            message = L("只从当前记录里移除，其他记录仍可使用；原文件不受影响。"),
            confirmText = L("移除"),
            danger = true,
            onConfirm = {
                cfg = cfg.copy(keystorePath = "", storePassword = "", keyPassword = "", keyAlias = "", signingMode = "default")
                confirmDeleteKey = false
            },
            onDismiss = { confirmDeleteKey = false },
        )
    }
}

@Composable
private fun BuiltBanner(r: PackRecord, onInstall: () -> Unit, onShare: () -> Unit) {
    val c = colors()
    Column(
        Modifier.fillMaxWidth().padding(12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(c.primary.copy(alpha = 0.12f), c.card)))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                QText(L("已生成安装包"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                QText("${com.qingfeng.browser.core.fmtSize(r.apkSize)}  ·  ${r.signingLabel}", color = c.sub, fontSize = 11.sp)
                QText(
                    "${r.config.appName}  ·  ${r.builtPackage.ifBlank { r.config.packageName }}  ·  v${r.builtVersionName.ifBlank { r.config.versionName }}",
                    color = c.sub, fontSize = 11.sp, maxLines = 2,
                )
            }
            QButton(L("安装"), onInstall, style = BtnStyle.Primary, height = 32.dp, fontSize = 12.sp, icon = "download")
            Spacer(Modifier.width(6.dp))
            QButton(L("分享"), onShare, style = BtnStyle.Outline, height = 32.dp, fontSize = 12.sp, icon = "share")
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 6,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = colors()
    QText(label, color = c.sub, fontSize = 12.sp)
    Spacer(Modifier.height(5.dp))
    QTextField(
        value, onChange, placeholder = placeholder, singleLine = singleLine, maxLines = maxLines,
        keyboardType = keyboardType, isPassword = isPassword, fontSize = 14.sp, trailing = trailing,
    )
}

@Composable
private fun ColorPicker(color: String, onChange: (String) -> Unit) {
    val c = colors()
    val presets = listOf("#2F6BFF", "#16A34A", "#0EA5E9", "#8B5CF6", "#F97316", "#EF4444", "#111827", "#F59E0B")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        presets.forEach { p ->
            val selected = p.equals(color, true)
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .background(parseColor(p))
                    .then(if (selected) Modifier.border(2.dp, c.text, CircleShape) else Modifier)
                    .tap { onChange(p) },
            )
            Spacer(Modifier.width(8.dp))
        }
    }
    Spacer(Modifier.height(6.dp))
    QTextField(
        color,
        { onChange(it.trim()) },
        placeholder = "#2F6BFF",
        leadingIcon = "code",
        fontSize = 12.sp,
    )
}

private fun copyPackAsset(srcPath: String, dest: File): String {
    if (srcPath.isBlank()) return ""
    return runCatching {
        val src = File(srcPath)
        if (!src.exists()) return ""
        dest.parentFile?.mkdirs()
        src.copyTo(dest, overwrite = true)
        dest.absolutePath
    }.getOrDefault("")
}

private fun parseColor(s: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(Color(0xFF2F6BFF))
