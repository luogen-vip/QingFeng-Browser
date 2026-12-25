package com.qingfeng.browser.features.packer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.glassSurface
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors

/** 配置页里的实时预览卡：所有字段都直接来自当前 cfg，改一个选项下一次组合就刷新。 */
@Composable
fun PackerPreviewCard(
    cfg: PackConfig,
    icon: Bitmap?,
    splash: Bitmap?,
    onOpen: () -> Unit,
) {
    val c = colors()
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            .glassSurface(c, 18.dp, 10.dp)
            .tap(onClick = onOpen)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                QText(L("实时预览"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                QText(L("预览与打包共用同一份配置，改任何外观选项都会立即反映"), color = c.sub, fontSize = 11.sp, maxLines = 2)
            }
            QText(L("全屏查看"), color = c.primary, fontSize = 12.sp)
            Spacer(Modifier.width(2.dp))
            com.qingfeng.browser.ui.Icon("chevron_right", tint = c.primary, size = 16.dp)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiniPhone(cfg, icon, splash)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                PreviewLine(L("应用名"), cfg.appName.ifBlank { L("未命名") })
                PreviewLine(L("包名"), cfg.packageName.ifBlank { L("未设置") })
                PreviewLine(L("底部导航"), if (cfg.bottomNav.size > 1) String.format(L("%d 页"), cfg.bottomNav.size) else L("单页"))
                PreviewLine(L("启动页"), if (cfg.splash) L("已开启") else L("已关闭"))
                PreviewLine(L("屏幕方向"), when (cfg.orientation) { "portrait" -> L("竖屏"); "landscape" -> L("横屏"); else -> L("自动") })
            }
        }
    }
}

@Composable
private fun PreviewLine(k: String, v: String) {
    val c = colors()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        QText(k, color = c.sub, fontSize = 11.sp, modifier = Modifier.width(58.dp))
        QText(v, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MiniPhone(cfg: PackConfig, icon: Bitmap?, splash: Bitmap?) {
    val landscape = cfg.orientation == "landscape"
    val w = if (landscape) 190.dp else 126.dp
    val h = if (landscape) 106.dp else 242.dp
    val designW: Dp = if (landscape) 330.dp else 220.dp
    val designH: Dp = if (landscape) 180.dp else 420.dp
    val scale = if (landscape) 0.575f else 0.575f
    Box(
        Modifier.size(w, h).clip(RoundedCornerShape(18.dp)).background(Color(0xFF0B0F16))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)),
    ) {
        Box(
            Modifier.size(designW, designH)
                .graphicsLayer(scaleX = scale, scaleY = scale, transformOrigin = TransformOrigin(0f, 0f)),
        ) { PhoneShot(cfg, icon, splash, scene = if (cfg.splash) 0 else 1) }
    }
}

@Composable
fun PackerPreviewDialog(cfg: PackConfig, icon: Bitmap?, splash: Bitmap?, onDismiss: () -> Unit) {
    val c = colors()
    var scene by remember { mutableStateOf(if (cfg.splash) 0 else 1) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true)) {
        Column(
            Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    QText(L("打包效果预览"), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    QText(L("以下画面由当前配置实时生成，修改配置后再回来会同步更新"), color = c.sub, fontSize = 11.5.sp, maxLines = 3)
                }
                QIconButton("close", onDismiss)
            }
            Spacer(Modifier.height(12.dp))
            Segmented(listOf(L("启动页"), L("应用界面"), L("桌面图标")), scene, { scene = it })
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (scene == 2) {
                    LauncherPreview(cfg, icon)
                } else {
                    val landscape = cfg.orientation == "landscape"
                    Box(
                        Modifier
                            .width(if (landscape) 330.dp else 232.dp)
                            .height(if (landscape) 180.dp else 440.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .background(Color(0xFF0B0F16))
                            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(26.dp))
                            .padding(3.dp),
                    ) {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(23.dp))) {
                            PhoneShot(cfg, icon, splash, scene = scene)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            PreviewSummary(cfg)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QButton(L("返回修改"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
                QButton(L("关闭预览"), onDismiss, Modifier.weight(1f), style = BtnStyle.Primary)
            }
        }
    }
}

@Composable
private fun PreviewSummary(cfg: PackConfig) {
    val c = colors()
    Column(
        Modifier.fillMaxWidth().glassSurface(c, 14.dp, 5.dp).padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PreviewLine(L("应用名称"), cfg.appName.ifBlank { L("未命名") })
        PreviewLine(L("包名/版本"), "${cfg.packageName.ifBlank { L("未设置") }} · v${cfg.versionName}")
        PreviewLine(L("主题色"), cfg.themeColor)
        PreviewLine(L("导航栏色"), cfg.navColor)
        PreviewLine(L("文字缩放"), "${cfg.textZoom}%")
        PreviewLine(L("弹窗样式"), if (cfg.dialogStyle == "system_round") L("系统圆角原生") else L("系统直角原生"))
        PreviewLine(L("全屏/返回"), (if (cfg.fullScreen) L("沉浸式全屏") else L("显示系统栏")) + " · " + when (cfg.backBehavior) {
            "exit" -> L("直接退出")
            "minimize" -> L("最小化")
            else -> L("确认退出")
        })
    }
}

@Composable
private fun PhoneShot(cfg: PackConfig, icon: Bitmap?, splash: Bitmap?, scene: Int) {
    val dark = cfg.darkMode
    val pageBg = if (dark) Color(0xFF0F1115) else Color(0xFFF8FAFF)
    val text = if (dark) Color(0xFFE8EDF5) else Color(0xFF17202C)
    val sub = if (dark) Color(0xFF9AA6B5) else Color(0xFF77808C)
    val theme = parseColor(cfg.themeColor, 0xFF2F6BFF.toInt())
    val nav = parseColor(cfg.navColor, 0xFFFFFFFF.toInt())
    val zoom = (cfg.textZoom / 100f).coerceIn(0.8f, 1.5f)
    Column(Modifier.fillMaxSize().background(pageBg)) {
        if (!cfg.fullScreen) {
            Row(
                Modifier.fillMaxWidth().height(18.dp).padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QText("9:41", color = if (dark) Color.White else Color(0xFF111827), fontSize = 7.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                QText("●  ●  ▰", color = if (dark) Color.White.copy(alpha = 0.8f) else Color(0xFF111827).copy(alpha = 0.75f), fontSize = 6.sp)
            }
        }
        if (scene == 0) {
            if (cfg.splash) SplashShot(cfg, icon, splash, theme)
            else Box(Modifier.fillMaxSize().background(pageBg), contentAlignment = Alignment.Center) {
                QText(L("启动页已关闭，安装后直接进入应用界面"), color = sub, fontSize = 10.sp)
            }
        } else {
            AppShot(cfg, theme, nav, text, sub, zoom, dark)
        }
    }
}

@Composable
private fun SplashShot(cfg: PackConfig, icon: Bitmap?, splash: Bitmap?, theme: Color) {
    val splashBg = parseColor(
        if (cfg.darkMode && cfg.splashColor.equals("#F7FAFF", true)) "#0F1115" else cfg.splashColor,
        0xFFF7FAFF.toInt(),
    )
    Box(Modifier.fillMaxSize().background(splashBg), contentAlignment = Alignment.Center) {
        val fallback = remember(cfg.appName, cfg.themeColor) {
            PackerIcons.avatar(cfg.appName.ifBlank { "Q" }, cfg.themeColor)
        }
        val b = splash ?: icon ?: fallback
        if (splash != null) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(
                Modifier.size(58.dp).clip(RoundedCornerShape(16.dp)).background(theme.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(b.asImageBitmap(), null, Modifier.size(50.dp), contentScale = ContentScale.Fit)
            }
        }
    }
}

@Composable
private fun AppShot(
    cfg: PackConfig,
    theme: Color,
    nav: Color,
    text: Color,
    sub: Color,
    zoom: Float,
    dark: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        if (cfg.showProgress) Box(Modifier.fillMaxWidth().height(2.dp).background(theme))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                QText(hostOfPack(cfg.startUrl()), color = text, fontSize = (12f * zoom).sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                QText(L("网页界面"), color = sub, fontSize = (8f * zoom).sp, maxLines = 1)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (dark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.04f)).padding(9.dp)) {
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(sub.copy(alpha = 0.35f)))
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.fillMaxWidth(0.72f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(sub.copy(alpha = 0.22f)))
                }
                Spacer(Modifier.height(5.dp))
                QText(L("网页内容区域（安装后加载真实网页）"), color = sub, fontSize = (7.5f * zoom).sp, maxLines = 1)
            }
        }
        if (cfg.bottomNav.size > 1) {
            Row(
                Modifier.fillMaxWidth().height(34.dp).background(nav).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                cfg.bottomNav.forEachIndexed { i, item ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        QText(item.label.ifBlank { L("页面") }, color = if (i == 0) theme else if (isLightColor(nav)) Color(0xFF77808C) else Color.White.copy(alpha = 0.8f), fontSize = (8f * zoom).sp, fontWeight = if (i == 0) FontWeight.SemiBold else null, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun LauncherPreview(cfg: PackConfig, icon: Bitmap?) {
    val fallback = remember(cfg.appName, cfg.themeColor) { PackerIcons.avatar(cfg.appName.ifBlank { "Q" }, cfg.themeColor) }
    val b = icon ?: fallback
    val dark = cfg.darkMode
    Box(
        Modifier.fillMaxWidth().height(360.dp).clip(RoundedCornerShape(24.dp)).background(
            Brush.verticalGradient(
                if (dark) listOf(Color(0xFF0B1120), Color(0xFF111827))
                else listOf(Color(0xFFDCE8FF), Color(0xFFF7FAFF)),
            ),
        ).padding(20.dp),
    ) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(b.asImageBitmap(), null, Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)))
            Spacer(Modifier.height(8.dp))
            QText(cfg.appName.ifBlank { L("网页应用") }, color = if (dark) Color.White else Color(0xFF17202C), fontSize = 13.sp, maxLines = 1)
            if (cfg.widget) {
                Spacer(Modifier.height(24.dp))
                Row(
                    Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (dark) Color(0xFF1E293B) else Color.White.copy(alpha = 0.88f))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(b.asImageBitmap(), null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        QText(cfg.appName.ifBlank { L("网页应用") }, color = if (dark) Color.White else Color(0xFF17202C), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Spacer(Modifier.height(3.dp))
                        QText(L("桌面小组件 4x2"), color = if (dark) Color(0xFF94A3B8) else Color(0xFF77808C), fontSize = 10.sp)
                    }
                }
            }
            if (cfg.autoShortcut) {
                Spacer(Modifier.height(10.dp))
                QText(L("安装后请求创建桌面快捷方式"), color = if (dark) Color(0xFF94A3B8) else Color(0xFF77808C), fontSize = 10.sp)
            }
        }
    }
}

private fun PackConfig.startUrl(): String =
    bottomNav.firstOrNull()?.url?.ifBlank { url } ?: url

private fun hostOfPack(raw: String): String =
    runCatching { java.net.URI(raw).host.orEmpty().removePrefix("www.") }.getOrDefault("").ifBlank { raw }

private fun parseColor(hex: String, fallback: Int): Color =
    try { Color(android.graphics.Color.parseColor(hex.trim())) } catch (_: Exception) { Color(fallback) }

private fun isLightColor(c: Color): Boolean {
    val l = 0.299 * c.red + 0.587 * c.green + 0.114 * c.blue
    return l > 0.72f
}
