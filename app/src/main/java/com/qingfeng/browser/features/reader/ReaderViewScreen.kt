package com.qingfeng.browser.features.reader

import android.content.Intent
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.launch
import com.qingfeng.browser.ui.tap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 音量键翻页：Activity 收到音量键后写入，阅读视图消费一次。 */
object ReaderViewScroll {
    val delta = kotlinx.coroutines.flow.MutableStateFlow(0)
    fun turn(dir: Int) { delta.value += dir }
}

private data class ReaderPage(
    val title: String = "",
    val paragraphs: List<String> = emptyList(),
)

/** 干净阅读视图：正文抽取 + 排版调整 + TXT/Markdown 导出 */
@Composable
fun ReaderViewScreen(args: Map<String, String>) {
    val c = colors()
    val tabId = args["tabId"]?.toIntOrNull()
    val url = args["url"].orEmpty()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var paragraphs by remember { mutableStateOf<List<String>>(emptyList()) }
    var font by remember { mutableFloatStateOf(17f) }
    var lineHeight by remember { mutableFloatStateOf(1.75f) }
    var padding by remember { mutableIntStateOf(18) }
    var bg by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val pageTurn by ReaderViewScroll.delta.collectAsState()
    LaunchedEffect(pageTurn) {
        if (pageTurn != 0) {
            val h = listState.layoutInfo.viewportSize.height
            if (h > 0) listState.animateScrollBy(h * 0.82f * pageTurn)
            ReaderViewScroll.delta.value = 0
        }
    }

    val paper = when (bg) {
        0 -> Color(0xFFF7F1E3) to Color(0xFF3A3026)
        1 -> Color(0xFF0E1116) to Color(0xFFD7DEE8)
        2 -> Color(0xFFEFF1F4) to Color(0xFF30343B)
        else -> Color(0xFFF7F1E3) to Color(0xFF3A3026)
    }

    fun load() {
        if (tabId == null) {
            error = L("没有可读取的页面")
            loading = false
            return
        }
        loading = true
        error = null
        com.qingfeng.browser.core.AppScope.launch {
            var parsed: ReaderPage? = null
            repeat(3) {
                val raw = try {
                    Tabs.evalJs(tabId, Reader.EXTRACTION_JS)
                } catch (_: Exception) {
                    null
                }
                val p = parseExtraction(raw)
                if (p.paragraphs.isNotEmpty()) {
                    parsed = p
                    return@repeat
                }
                kotlinx.coroutines.delay(700)
            }
            val result = parsed
            if (result == null || result.paragraphs.isEmpty()) {
                error = L("没有提取到正文，可能是视频页、登录页或纯图片页")
                loading = false
            } else {
                title = result.title.ifBlank { L("阅读模式") }
                paragraphs = result.paragraphs
                loading = false
            }
        }
    }

    LaunchedEffect(tabId) { load() }

    Column(Modifier.fillMaxSize().background(paper.first)) {
        ActionBar(L("阅读模式"), { Router.pop() }) {
            QIconButton("text_size", { settingsOpen = !settingsOpen }, tint = paper.second)
            QIconButton("download", {
                val body = buildString {
                    append("# ").append(title).append("\n\n")
                    if (url.isNotBlank()) append(url).append("\n\n")
                    paragraphs.forEach { append(it).append("\n\n") }
                }
                exportReader(title, body)
            }, tint = paper.second)
            QIconButton("share", {
                val body = buildString {
                    append(title).append("\n\n")
                    paragraphs.forEach { append(it).append("\n\n") }
                    if (url.isNotBlank()) append(url)
                }
                shareText(App.ctx, body)
            }, tint = paper.second)
        }

        if (settingsOpen) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
                TextPx(L("字号"), paper.second)
                QSlider((font - 12f) / 12f, { v -> font = 12f + v * 12f }, Modifier.fillMaxWidth())
                TextPx(L("行距"), paper.second)
                QSlider((lineHeight - 1.2f) / 1.2f, { v -> lineHeight = 1.2f + v * 1.2f }, Modifier.fillMaxWidth())
                TextPx(L("页边距"), paper.second)
                QSlider(padding / 40f, { v -> padding = (v * 40).toInt().coerceAtLeast(8) }, Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextPx(L("背景"), paper.second)
                    Spacer(Modifier.width(8.dp))
                    QButton(L("护眼黄"), { bg = 0 }, style = if (bg == 0) BtnStyle.Primary else BtnStyle.Outline, height = 30.dp, fontSize = 12.sp)
                    Spacer(Modifier.width(4.dp))
                    QButton(L("深黑"), { bg = 1 }, style = if (bg == 1) BtnStyle.Primary else BtnStyle.Outline, height = 30.dp, fontSize = 12.sp)
                    Spacer(Modifier.width(4.dp))
                    QButton(L("柔和灰"), { bg = 2 }, style = if (bg == 2) BtnStyle.Primary else BtnStyle.Outline, height = 30.dp, fontSize = 12.sp)
                }
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Loading() }
            error != null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyView(error!!)
                QButton(L("重试"), { load() }, style = BtnStyle.Outline)
            }
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = padding.dp),
                state = listState,
            ) {
                item {
                    BasicText(
                        title,
                        style = TextStyle(
                            color = paper.second,
                            fontSize = (font + 7).sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = (font + 7).sp * 1.35f,
                        ),
                        modifier = Modifier.padding(top = 12.dp, bottom = 14.dp),
                    )
                }
                items(paragraphs) { p ->
                    BasicText(
                        p,
                        style = TextStyle(
                            color = paper.second,
                            fontSize = font.sp,
                            lineHeight = (font * lineHeight).sp,
                        ),
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                item {
                    BasicText(
                        url,
                        style = TextStyle(
                            color = paper.second.copy(alpha = 0.55f),
                            fontSize = 11.sp,
                        ),
                        modifier = Modifier.padding(top = 16.dp, bottom = 32.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TextPx(text: String, color: Color) {
    QText(text, color = color, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
}

private fun parseExtraction(raw: String?): ReaderPage {
    if (raw.isNullOrBlank()) return ReaderPage()
    return try {
        var obj = try { JSONObject(raw) } catch (_: Exception) { null }
        if (obj == null) {
            val text = JSONObject("{\"v\":$raw}").optString("v")
            obj = JSONObject(text)
        }
        val arr = obj?.optJSONArray("paragraphs") ?: JSONArray()
        val list = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val p = arr.optString(i).trim()
            if (p.isNotEmpty()) list += p
        }
        ReaderPage(obj?.optString("title").orEmpty(), list)
    } catch (_: Exception) {
        ReaderPage()
    }
}

private fun exportReader(title: String, body: String) {
    val name = title.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(40).ifBlank { "reader" }
    val file = File(App.ctx.filesDir, "$name.txt")
    try {
        file.writeText(body)
        val uri = FileProvider.getUriForFile(App.ctx, "${App.ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        App.ctx.startActivity(Intent.createChooser(intent, L("导出阅读正文")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toasts.show(L("导出失败，已改为直接分享文字"))
        shareText(App.ctx, body)
    }
}
