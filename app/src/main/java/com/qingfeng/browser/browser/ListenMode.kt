package com.qingfeng.browser.browser

import android.graphics.BitmapFactory
import android.speech.tts.TextToSpeech
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.tap
import kotlinx.coroutines.delay
import java.util.Locale

private fun fmtTime(sec: Float): String {
    val s = sec.toInt().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/** 全屏“收听模式”覆盖层：视频画面隐藏，只保留音频与封面/标题/进度控制。 */
@Composable
fun ListenModeOverlay() {
    val active by Listen.active.collectAsState()
    val visible by Listen.panelVisible.collectAsState()
    if (!active || !visible) return
    BackHandler { Listen.minimize() }
    val title by Listen.title.collectAsState()
    val host by Listen.host.collectAsState()
    val pos by Listen.position.collectAsState()
    val dur by Listen.duration.collectAsState()
    val paused by Listen.paused.collectAsState()
    val rate by Listen.rate.collectAsState()
    val cover by Listen.cover.collectAsState()
    val index by Listen.index.collectAsState()
    val count by Listen.count.collectAsState()
    val queue by Listen.items.collectAsState()
    val queueIndex by Listen.queueIndex.collectAsState()
    val thumbImages = Listen.thumbImages
    val caption by Listen.caption.collectAsState()
    var dragPos by remember { mutableStateOf<Float?>(null) }
    var pendingSeek by remember { mutableStateOf<Float?>(null) }
    var moreMenu by remember { mutableStateOf(false) }
    var speakCaptions by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val tts = remember {
        TextToSpeech(ctx) { }
    }
    DisposableEffect(Unit) {
        onDispose {
            try { tts.stop(); tts.shutdown() } catch (_: Exception) { }
        }
    }
    LaunchedEffect(caption, speakCaptions) {
        if (!speakCaptions || caption.isBlank()) return@LaunchedEffect
        try {
            val chinese = caption.any { it.code in 0x4E00..0x9FFF }
            tts.language = if (chinese) Locale.CHINESE else Locale.US
            tts.speak(caption, TextToSpeech.QUEUE_FLUSH, null, "qf-caption")
        } catch (_: Exception) { }
    }

    LaunchedEffect(index) { pendingSeek = null; dragPos = null }
    LaunchedEffect(active) {
        while (Listen.active.value) {
            delay(900)
            Listen.refresh()
        }
    }
    // base64 解码不能放在主线程：以前每次封面切换都在 Compose 组合里同步解码整张图，
    // 列表加载/切歌时会卡住 UI，还会让旧封面短暂残留在新封面上。
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, cover) {
        value = withContext(Dispatchers.IO) {
            try {
                cover?.substringAfter("base64,")?.let {
                    val bytes = Base64.decode(it, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            } catch (_: Exception) { null }
        }
    }
    val bg = Brush.verticalGradient(listOf(Color(0xFF0E1118), Color(0xFF1B2230), Color(0xFF0E1118)))
    Column(
        Modifier.fillMaxSize().background(bg).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            QIconButton("chevron_down", { Listen.minimize() }, tint = Color.White)
            QText(L("收听模式"), color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f), align = TextAlign.Center)
            QIconButton("more", { moreMenu = true }, tint = Color.White)
        }
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                // 封面不再被下方控制按钮挤成一小块；最大 260dp，窄屏按可用宽度缩放。
                val side = minOf(maxWidth, 260.dp)
                Box(
                    Modifier.size(side).clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF2B3550), Color(0xFF151A24))))
                        .pointerInput(Unit) {
                            var dy = 0f
                            detectVerticalDragGestures(
                                onDragStart = { dy = 0f },
                                onDragEnd = {
                                    if (dy < -90f) Listen.command("next")
                                    else if (dy > 90f) Listen.command("prev")
                                },
                            ) { _, amount -> dy += amount }
                        },
                ) {
                    val bmpNow = bmp
                    if (bmpNow != null) {
                        Image(
                            bmpNow, null, Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        )
                    } else {
                        Column(
                            Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon("music", tint = Color(0xFF8FA7FF), size = 84.dp)
                            Spacer(Modifier.height(12.dp))
                            QText(L("正在收听网页音频"), color = Color(0xFFC9D4FF), fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        QText(title.ifBlank { host }, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        QText(host, color = Color(0x99FFFFFF), fontSize = 12.sp, maxLines = 1)
        Spacer(Modifier.height(18.dp))
        QSlider(
            value = dragPos ?: pos.coerceIn(0f, dur.coerceAtLeast(1f)),
            onValueChange = { dragPos = it },
            valueRange = 0f..dur.coerceAtLeast(1f),
            onValueChangeFinished = {
                dragPos?.let { Listen.seek(it) }
                dragPos = null
            },
        )
        Row(Modifier.fillMaxWidth()) {
            QText(fmtTime(dragPos ?: pos), color = Color(0x99FFFFFF), fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            QText(fmtTime(dur), color = Color(0x99FFFFFF), fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            QIconButton("skip_previous", { Listen.command("prev") }, tint = Color.White, size = 52.dp, iconSize = 30.dp)
            Box(
                Modifier.size(70.dp).clip(CircleShape).background(Color.White).tap { Listen.command("toggle") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (paused) "play" else "pause", tint = Color(0xFF111827), size = 34.dp)
            }
            QIconButton("skip_next", { Listen.command("next") }, tint = Color.White, size = 52.dp, iconSize = 30.dp)
        }
        Spacer(Modifier.height(8.dp))
        QText(
            L("第 %d / %d 个视频").format(index + 1, count.coerceAtLeast(1)),
            color = Color(0x77FFFFFF), fontSize = 11.sp, modifier = Modifier.fillMaxWidth(), align = TextAlign.Center,
        )
        if (queue.size > 1) {
            Spacer(Modifier.height(10.dp))
            QText(
                L("本页共 %d 个视频，点击切换（切换时自动暂停上一个）").format(queue.size),
                color = Color(0x99FFFFFF), fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                queue.forEachIndexed { i, item ->
                    val active = i == queueIndex
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (active) Color(0x333B5BFF) else Color(0x14FFFFFF))
                            .tap { if (!active) Listen.selectQueue(i) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2B3550)),
                            contentAlignment = Alignment.Center,
                        ) {
                            val thumb = thumbImages[item.url]
                            if (thumb != null) {
                                Image(thumb, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                            } else {
                                Icon(if (item.audio) "volume" else "video", tint = Color(0xFF9DB2FF), size = 18.dp)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            QText(item.title.ifBlank { L("视频 %d").format(i + 1) }, color = Color.White, fontSize = 13.sp, maxLines = 1)
                            QText(if (item.audio) L("音频") else L("视频"), color = Color(0x77FFFFFF), fontSize = 10.sp)
                        }
                        if (active) QText(L("正在收听"), color = Color(0xFF9DB2FF), fontSize = 11.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { r ->
                val selected = kotlin.math.abs(rate - r) < 0.01f
                Box(
                    Modifier.weight(1f).height(34.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Color(0xFF3B5BFF) else Color(0x22FFFFFF))
                        .tap { Listen.setRate(r) },
                    contentAlignment = Alignment.Center,
                ) {
                    QText(
                        if (r == 1f) "1.0×" else "${r}×", color = Color.White, fontSize = 12.sp,
                        maxLines = 1, align = TextAlign.Center,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (caption.isNotBlank()) {
            QText(
                caption, color = Color(0xFFE6ECFF), fontSize = 14.sp, maxLines = 3,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Color(0x33000000)).padding(horizontal = 14.dp, vertical = 10.dp),
                align = TextAlign.Center,
            )
        } else {
            QText(
                L("上下滑动可切换视频；部分网站没有字幕轨道"), color = Color(0x55FFFFFF), fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth(), align = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ListenAction(if (speakCaptions) "volume" else "mute", if (speakCaptions) L("关闭字幕朗读") else L("字幕朗读")) {
                speakCaptions = !speakCaptions
                Listen.setMuted(speakCaptions)
                if (!speakCaptions) { try { tts.stop() } catch (_: Exception) { } }
                if (speakCaptions && caption.isBlank()) com.qingfeng.browser.core.Toasts.show(L("当前视频没有可读取的字幕"))
            }
            ListenAction("share", L("分享")) {
                shareText(App.ctx, Listen.pageUrl.value.ifBlank { "https://$host" })
            }
            ListenAction("copy", L("复制链接")) {
                copyToClipboard(App.ctx, Listen.pageUrl.value.ifBlank { "https://$host" })
            }
            ListenAction("video", L("看视频")) {
                Listen.stop()
            }
        }
        Spacer(Modifier.height(14.dp))
    }
    if (moreMenu) {
        ListMenu(
            items = listOf(
                MenuEntry("share", L("分享"), onClick = { shareText(App.ctx, Listen.pageUrl.value.ifBlank { "https://$host" }); moreMenu = false }),
                MenuEntry("copy", L("复制链接"), onClick = { copyToClipboard(App.ctx, Listen.pageUrl.value.ifBlank { "https://$host" }); moreMenu = false }),
                MenuEntry("video", L("回到视频"), onClick = { moreMenu = false; Listen.stop() }),
                MenuEntry("refresh", L("重新读取"), onClick = { moreMenu = false; Listen.reload() }),
            ),
            onDismiss = { moreMenu = false },
            title = L("更多操作"),
        )
    }
}

@Composable
fun ListenMiniBar(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val active by Listen.active.collectAsState()
    if (!active) return
    val visible by Listen.panelVisible.collectAsState()
    if (visible) return
    val title by Listen.title.collectAsState()
    val host by Listen.host.collectAsState()
    val paused by Listen.paused.collectAsState()
    val c = com.qingfeng.browser.ui.theme.colors()
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (c.isDark) Color(0xEE1B2230) else Color(0xF2FFFFFF))
            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF3B5BFF)),
            contentAlignment = Alignment.Center,
        ) { Icon("music", tint = Color.White, size = 19.dp) }
        Column(
            Modifier.weight(1f).padding(horizontal = 10.dp).tap { onClick() },
        ) {
            QText(title.ifBlank { host }.ifBlank { L("收听模式") }, fontSize = 13.sp, maxLines = 1, fontWeight = FontWeight.Medium)
            QText(
                if (paused) L("已暂停 · 点按返回播放页") else L("正在后台播放 · 点按返回播放页"),
                color = c.sub, fontSize = 11.sp, maxLines = 1,
            )
        }
        QIconButton(if (paused) "play" else "pause", { Listen.command("toggle") }, size = 36.dp, iconSize = 18.dp, tint = c.primary)
        QIconButton("close", { Listen.stop() }, size = 34.dp, iconSize = 16.dp, tint = c.sub)
    }
}

@Composable
private fun ListenAction(icon: String, label: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).tap { onClick() }.padding(horizontal = 18.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, tint = Color(0xCCFFFFFF), size = 21.dp)
        Spacer(Modifier.height(5.dp))
        QText(label, color = Color(0xCCFFFFFF), fontSize = 11.sp)
    }
}
