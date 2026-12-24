package com.qingfeng.browser.features.packer

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private data class DeviceProfile(
    val label: String,
    val name: String,
    val model: String,
    val width: Int,
    val height: Int,
    val dpr: Float,
)

private val deviceProfiles = listOf(
    DeviceProfile("iPhone 17 Pro Max", "iPhone 17 Pro Max", "iPhone18,2", 440, 956, 3f),
    DeviceProfile("iPhone 17", "iPhone 17", "iPhone18,1", 402, 874, 3f),
    DeviceProfile("Galaxy S26 Ultra", "Galaxy S26 Ultra", "SM-S948B", 500, 1100, 3f),
    DeviceProfile("Xiaomi 17", "Xiaomi 17", "25113PN0EC", 420, 920, 2.75f),
    DeviceProfile("Pura 90 Pro", "HUAWEI Pura 90 Pro", "HUAWEI Pura 90 Pro", 440, 992, 3f),
    DeviceProfile("Mate 70 Pro+", "HUAWEI Mate 70 Pro+", "HUAWEI Mate 70 Pro+", 440, 1000, 3f),
    DeviceProfile("OnePlus 15", "OnePlus 15", "CPH2745", 450, 1000, 3f),
    DeviceProfile("Find X9 Ultra", "OPPO Find X9 Ultra", "OPPO Find X9 Ultra", 440, 1000, 3f),
    DeviceProfile("X300 Ultra", "vivo X300 Ultra", "vivo X300 Ultra", 450, 1000, 3f),
    DeviceProfile("Magic 8 Pro", "HONOR Magic8 Pro", "HONOR Magic8 Pro", 440, 1000, 3f),
    DeviceProfile("Xperia 1 VII", "Sony Xperia 1 VII", "Xperia 1 VII", 384, 960, 3f),
    DeviceProfile("Nothing Phone (3)", "Nothing Phone (3)", "A024", 420, 920, 2.75f),
    DeviceProfile("Edge 50 Ultra", "motorola Edge 50 Ultra", "motorola Edge 50 Ultra", 440, 1000, 3f),
    DeviceProfile("Pixel 9 Pro XL", "Google Pixel 9 Pro XL", "Pixel 9 Pro XL", 448, 999, 2.625f),
    DeviceProfile("iPad Pro 13", "iPad Pro 13-inch (M4)", "iPad16,6", 1032, 1376, 2f),
    DeviceProfile("MacBook Pro 16", "MacBook Pro 16-inch", "Mac16,1", 1728, 1117, 2f),
    DeviceProfile("Windows 11 笔记本", "Windows 11 Desktop", "Windows NT 10.0; Win64; x64", 1920, 1080, 1f),
)

@Composable
fun PackerAdvancedScreen(args: Map<String, String>) {
    val ctx = LocalContext.current
    val c = colors()
    val id = args["id"].orEmpty()
    val initial = remember(id) { PackStore.get(id) }
    if (initial == null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            QText(L("打包记录不存在"), color = c.sub, modifier = Modifier.padding(24.dp))
        }
        return
    }
    var record by remember(id) { mutableStateOf(initial) }
    var cfg by remember(id) { mutableStateOf(initial.config.copy()) }
    var deviceOpen by remember { mutableStateOf(false) }
    fun save() {
        record.config = cfg
        PackStore.update(record)
    }
    LaunchedEffect(cfg) {
        delay(250)
        save()
    }
    BackHandler { save(); Router.pop() }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("扩展网络"), { save(); Router.pop() }, actions = {
            QButton(L("保存"), { save(); Toasts.show(L("扩展网络设置已保存")) }, style = BtnStyle.Text, height = 36.dp, fontSize = 13.sp)
        })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 36.dp)) {
            QText(L("这些设置会写进本次打包的 APK，只对打包产物生效。"), color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            SettingGroup(title = L("设备伪装")) {
                Column(Modifier.padding(14.dp)) {
                    QText(L("让网页看到的屏幕尺寸、像素密度、机型标识更接近真实设备；关闭后使用系统真实值。"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QButton(L("真实设备"), {
                            cfg = cfg.copy(deviceName = "", deviceModel = "", deviceWidth = 0, deviceHeight = 0, deviceDpr = 0f)
                        }, style = if (cfg.deviceModel.isBlank() && cfg.deviceWidth == 0) BtnStyle.Primary else BtnStyle.Outline, height = 34.dp, fontSize = 12.sp)
                        QButton(if (deviceOpen) L("收起预设") else L("选择热门设备"), { deviceOpen = !deviceOpen }, style = BtnStyle.Outline, height = 34.dp, fontSize = 12.sp)
                    }
                    if (deviceOpen) {
                        Spacer(Modifier.height(8.dp))
                        deviceProfiles.forEach { p ->
                            QButton(p.label, {
                                cfg = cfg.copy(deviceName = p.name, deviceModel = p.model, deviceWidth = p.width, deviceHeight = p.height, deviceDpr = p.dpr)
                            }, style = if (cfg.deviceModel == p.model) BtnStyle.Primary else BtnStyle.Outline, height = 34.dp, fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(5.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    AdvField(L("设备名称"), cfg.deviceName, { cfg = cfg.copy(deviceName = it) }, "例如 iPhone 17 Pro Max")
                    AdvField(L("设备型号标识"), cfg.deviceModel, { cfg = cfg.copy(deviceModel = it) }, "例如 iPhone18,2 / SM-S948B")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AdvField(L("宽度 px"), cfg.deviceWidth.toString(), { v -> cfg = cfg.copy(deviceWidth = v.filter { it.isDigit() }.toIntOrNull() ?: 0) }, "440", Modifier.weight(1f), KeyboardType.Number)
                        AdvField(L("高度 px"), cfg.deviceHeight.toString(), { v -> cfg = cfg.copy(deviceHeight = v.filter { it.isDigit() }.toIntOrNull() ?: 0) }, "956", Modifier.weight(1f), KeyboardType.Number)
                    }
                    AdvField(L("像素密度 DPR"), if (cfg.deviceDpr == 0f) "" else cfg.deviceDpr.toString(), { v ->
                        cfg = cfg.copy(deviceDpr = v.toFloatOrNull()?.coerceIn(0f, 8f) ?: 0f)
                    }, "3.0", keyboardType = KeyboardType.Decimal)
                }
            }

            SettingGroup(title = L("浏览器伪装")) {
                Column(Modifier.padding(14.dp)) {
                    QText(L("选择浏览器 UA 预设；自定义时填写完整 User-Agent。"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    val uas = listOf(
                        "system" to L("系统默认"), "chrome_mobile" to "Chrome 手机",
                        "edge_mobile" to "Edge 手机", "samsung_mobile" to "三星浏览器",
                        "firefox_mobile" to "Firefox 手机", "safari_mobile" to "Safari 手机",
                        "chrome_desktop" to "Chrome 电脑", "edge_desktop" to "Edge 电脑",
                        "firefox_desktop" to "Firefox 电脑", "safari_desktop" to "Safari 电脑",
                        "custom" to L("自定义"),
                    )
                    uas.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { (value, label) ->
                                QButton(label, { cfg = cfg.copy(browserUa = value) },
                                    style = if (cfg.browserUa == value) BtnStyle.Primary else BtnStyle.Outline,
                                    height = 34.dp, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    if (cfg.browserUa == "custom") {
                        AdvField(L("自定义 UA"), cfg.customUa, { cfg = cfg.copy(customUa = it) }, "Mozilla/5.0 ...", keyboardType = KeyboardType.Ascii)
                    }
                }
            }

            SettingGroup(title = L("视口与显示")) {
                Column(Modifier.padding(14.dp)) {
                    QText(L("视口模式"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf(L("标准"), "Unity", "980px", L("自定义")),
                        when (cfg.viewportMode) { "unity" -> 1; "980" -> 2; "custom" -> 3; else -> 0 },
                        { i -> cfg = cfg.copy(viewportMode = when (i) { 1 -> "unity"; 2 -> "980"; 3 -> "custom"; else -> "standard" }) },
                    )
                    if (cfg.viewportMode == "custom") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdvField(L("视口宽"), cfg.viewportWidth.toString(), { v -> cfg = cfg.copy(viewportWidth = v.filter { it.isDigit() }.toIntOrNull() ?: 0) }, "980", Modifier.weight(1f), KeyboardType.Number)
                            AdvField(L("视口高"), cfg.viewportHeight.toString(), { v -> cfg = cfg.copy(viewportHeight = v.filter { it.isDigit() }.toIntOrNull() ?: 0) }, "0", Modifier.weight(1f), KeyboardType.Number)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    QText(L("初始页面缩放 ${cfg.initialScale}%"), color = c.sub, fontSize = 12.sp)
                    QSlider(cfg.initialScale / 100f, { cfg = cfg.copy(initialScale = (it * 100).roundToInt().coerceIn(25, 300)) }, valueRange = 0.5f..2f)
                    QText(L("网页字体大小 ${cfg.textZoom}%"), color = c.sub, fontSize = 12.sp)
                    QSlider(cfg.textZoom / 100f, { cfg = cfg.copy(textZoom = (it * 100).roundToInt().coerceIn(50, 250)) }, valueRange = 0.5f..2.5f)
                }
            }

            SettingGroup(title = L("浏览体验与存储")) {
                Column {
                    SwitchRow(L("图片修复 / 防防盗链"), cfg.imageRepair, { cfg = cfg.copy(imageRepair = it) }, summary = L("图片因 Referer 被拒绝时，自动用当前页面地址重新拉取。"))
                    SwitchRow(L("滚动位置记忆"), cfg.scrollMemory, { cfg = cfg.copy(scrollMemory = it) }, summary = L("切后台或重新进入时恢复上次阅读位置。"))
                    SwitchRow(L("返回状态保留"), cfg.backState, { cfg = cfg.copy(backState = it) }, summary = L("返回上一页时保留原网页的前进/后退历史。"))
                    SwitchRow(L("Cookie 持久化"), cfg.cookiePersist, { cfg = cfg.copy(cookiePersist = it) }, summary = L("关闭后退出应用时清空 Cookie；开启时保存登录态。"))
                    SwitchRow(L("数据库存储"), cfg.databaseStorage, { cfg = cfg.copy(databaseStorage = it) }, summary = L("允许网页使用 IndexedDB/WebSQL 等本地数据库。"))
                    SwitchRow(L("第三方 Cookie"), cfg.thirdPartyCookies, { cfg = cfg.copy(thirdPartyCookies = it) }, summary = L("允许嵌入的第三方登录/支付/统计组件读取 Cookie。"))
                    SwitchRow(L("跟随系统深浅色"), cfg.darkMode, { cfg = cfg.copy(darkMode = it) }, summary = L("壳和网页统一使用深色背景。"))
                }
            }

            SettingGroup(title = L("API 桥接")) {
                Column {
                    SwitchRow(L("剪贴板 API 桥接"), cfg.clipboardBridge, { cfg = cfg.copy(clipboardBridge = it) }, summary = L("把 navigator.clipboard 接到系统剪贴板。"))
                    SwitchRow(L("通知 API 桥接"), cfg.notificationBridge, { cfg = cfg.copy(notificationBridge = it) }, summary = L("网页 Notification 使用本地系统通知。"))
                    SwitchRow(L("网页分享"), cfg.webShare, { cfg = cfg.copy(webShare = it) }, summary = L("支持 navigator.share 调起系统分享。"))
                    SwitchRow(L("接收分享内容"), cfg.receiveShare, { cfg = cfg.copy(receiveShare = it) }, summary = L("其他应用分享文本/链接到本应用时自动打开。"))
                    SwitchRow(L("应用回跳"), cfg.appCallback, { cfg = cfg.copy(appCallback = it) }, summary = L("第三方登录/支付完成后，通过回跳链接带 url 参数返回本应用。"))
                    SwitchRow(L("注册为文件打开方式"), cfg.openFile, { cfg = cfg.copy(openFile = it) }, summary = L("让系统“用其他应用打开”列表出现本应用（需重新打包生效）。"))
                    SwitchRow(L("Base64 解码"), cfg.base64Decode, { cfg = cfg.copy(base64Decode = it) }, summary = L("允许网页通过原生桥解码 Base64 内容。"))
                    SwitchRow(L("Blob 下载"), cfg.blobDownload, { cfg = cfg.copy(blobDownload = it) }, summary = L("网页生成的 blob: 文件可直接保存，不再点了没反应。"))
                    SwitchRow(L("跨域请求绕过 CORS"), cfg.corsBypass, { cfg = cfg.copy(corsBypass = it) }, summary = L("需要网页 API 跨域且服务端不放行时使用；会增加请求风险。"))
                }
            }

            SettingGroup(title = L("下载与兼容")) {
                Column(Modifier.padding(14.dp)) {
                    QText(L("下载位置"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf(L("系统下载"), L("应用私有"), L("每次选择")),
                        when (cfg.downloadLocation) { "app" -> 1; "ask" -> 2; else -> 0 },
                        { i -> cfg = cfg.copy(downloadLocation = when (i) { 1 -> "app"; 2 -> "ask"; else -> "system" }) },
                    )
                    Spacer(Modifier.height(10.dp))
                    QText(L("混合内容"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf(L("禁止"), L("兼容"), L("全部允许")),
                        when (cfg.mixedContent) { "never" -> 0; "always" -> 2; else -> 1 },
                        { i -> cfg = cfg.copy(mixedContent = when (i) { 0 -> "never"; 2 -> "always"; else -> "compatibility" }) },
                    )
                    Spacer(Modifier.height(10.dp))
                    QText(L("键盘调整模式"), color = c.sub, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        listOf(L("推起页面"), L("覆盖页面")),
                        if (cfg.keyboardMode == "overlay") 1 else 0,
                        { i -> cfg = cfg.copy(keyboardMode = if (i == 1) "overlay" else "resize") },
                    )
                    SwitchRow(L("浏览器内核伪装"), cfg.kernelSpoof, { cfg = cfg.copy(kernelSpoof = it) }, summary = L("补 Chrome 对象、隐藏 webdriver 标记，降低被识别为 WebView 的概率。"))
                }
            }
        }
    }
}

@Composable
private fun AdvField(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    Column(modifier.padding(vertical = 4.dp)) {
        QText(label, color = colors().sub, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        QTextField(value, onValue, Modifier.fillMaxWidth(), placeholder, keyboardType = keyboardType)
    }
}
