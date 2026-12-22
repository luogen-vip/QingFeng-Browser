package com.qingfeng.browser.features.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

private const val MAX_TEXT = 2 * 1024 * 1024

/** 读取文本：UTF-8 严格解码，失败时回退 GBK；超长截断 */
internal fun readTextSmart(file: File): Pair<String, Boolean> {
    val f = file.inputStream().use { ins ->
        val buf = ByteArray(minOf(file.length(), MAX_TEXT.toLong()).toInt())
        var n = 0
        while (n < buf.size) {
            val r = ins.read(buf, n, buf.size - n)
            if (r < 0) break
            n += r
        }
        buf.copyOf(n)
    }
    val truncated = file.length() > MAX_TEXT
    fun dec(b: ByteArray, cs: Charset): String? = try {
        cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b)).toString()
    } catch (_: Exception) {
        null
    }
    var s = dec(f, Charsets.UTF_8)
    if (s == null && truncated) {
        for (drop in 1..3) if (f.size > drop) {
            s = dec(f.copyOf(f.size - drop), Charsets.UTF_8)
            if (s != null) break
        }
    }
    if (s == null) s = dec(f, charset("GBK")) ?: String(f, Charsets.UTF_8)
    return (if (truncated) s + "\n…" else s) to truncated
}

/** 文本预览：等宽显示、搜索高亮（上一个 / 下一个） */
@Composable
fun TextPreview(path: String) {
    val c = colors()
    var text by remember(path) { mutableStateOf<String?>(null) }
    LaunchedEffect(path) { text = withContext(Dispatchers.IO) { try { readTextSmart(File(path)).first } catch (_: Exception) { null } } }
    val lines = remember(text) { (text ?: "").split('\n') }
    var query by remember { mutableStateOf("") }
    var hit by remember { mutableIntStateOf(-1) }
    val hits = remember(lines, query) {
        if (query.isEmpty()) emptyList() else lines.indices.filter { lines[it].contains(query, ignoreCase = true) }
    }
    val state = rememberLazyListState()
    LaunchedEffect(hits, hit) {
        if (hit in hits.indices) state.animateScrollToItem(hits[hit].coerceAtLeast(0))
    }
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.bg, c.bg2)))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            QTextField(query, { query = it; hit = if (query.isEmpty()) -1 else 0 }, Modifier.weight(1f), placeholder = L("搜索"), leadingIcon = "search")
            Spacer(Modifier.width(6.dp))
            QText(if (query.isEmpty()) "" else if (hits.isEmpty()) L("无结果") else "${hit + 1}/${hits.size}", color = c.sub, fontSize = 12.sp)
            Spacer(Modifier.width(2.dp))
            QIconButton("chevron_up", { if (hits.isNotEmpty()) hit = (hit - 1 + hits.size) % hits.size }, enabled = hits.isNotEmpty())
            QIconButton("chevron_down", { if (hits.isNotEmpty()) hit = (hit + 1) % hits.size }, enabled = hits.isNotEmpty())
        }
        val t = text
        when {
            t == null -> QText(L("正在读取…"), color = c.sub, modifier = Modifier.padding(16.dp))
            else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = state) {
                itemsIndexed(lines) { i, line ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                        QText((i + 1).toString(), color = c.sub, fontSize = 12.sp, modifier = Modifier.width(44.dp))
                        androidx.compose.foundation.text.BasicText(
                            highlight(line, query, i == hits.getOrNull(hit)),
                            style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = c.text),
                        )
                    }
                }
            }
        }
    }
}

private fun highlight(line: String, q: String, current: Boolean): AnnotatedString = buildAnnotatedString {
    append(line)
    if (q.isEmpty()) return@buildAnnotatedString
    val lower = line.lowercase()
    val ql = q.lowercase()
    var i = lower.indexOf(ql)
    while (i >= 0) {
        addStyle(SpanStyle(background = androidx.compose.ui.graphics.Color(if (current) 0xFFFFB020 else 0x66FFD54F)), i, i + q.length)
        i = lower.indexOf(ql, i + q.length)
    }
}
