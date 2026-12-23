package com.qingfeng.browser.features.source

import android.net.Uri
import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

private const val MAX_BYTES = 5 * 1024 * 1024

/** 网页源码查看器；args[url] 为 URL 编码后的地址，args[tabId] 可选（用于实时 DOM） */
@Composable
fun SourceViewerScreen(args: Map<String, String>) {
    val c = colors()
    val url = remember { Uri.decode(args["url"] ?: "") }
    val tabId = args["tabId"]?.toIntOrNull()
    var mode by remember { mutableIntStateOf(if (tabId == null) 1 else 0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var finalUrl by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<Int>>(emptyList()) }
    var wrap by remember { mutableStateOf(true) }
    var matchIndex by remember { mutableIntStateOf(-1) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var parsing by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val horizontal = rememberScrollState()
    // 关闭换行时，所有行使用同一宽度并共享同一个横向滚动状态：
    // 拖动任意一行都是整片代码一起左右移动，而不是一行一行各自滚。
    val codeWidth = remember(lines) {
        ((lines.maxOfOrNull { it.length } ?: 1).coerceAtLeast(80) * 8.4f).dp
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun load() {
        loading = true
        error = null
        AppScope.launch {
            val res = withContext(Dispatchers.IO) { fetch(url) }
            loading = false
            res.fold(
                onSuccess = { text = it.first; finalUrl = it.second },
                onFailure = { error = it.message ?: L("加载失败") },
            )
        }
    }

    fun loadDom(silent: Boolean = false) {
        val id = tabId ?: return
        if (!silent) { loading = true; error = null }
        AppScope.launch {
            val raw = try {
                Tabs.evalJs(id, "document.documentElement.outerHTML")
            } catch (e: Exception) {
                null
            }
            val html = raw?.let { r ->
                try {
                    org.json.JSONArray("[$r]").optString(0)
                } catch (_: Exception) {
                    r
                }
            }
            if (!silent) loading = false
            if (html == null) { if (!silent) error = L("无法读取该标签页的页面内容") }
            else if (html != text) text = html
        }
    }

    LaunchedEffect(mode, tabId) {
        if (mode == 0) {
            loadDom()
            // 实时 DOM 不能只抓一次：页面脚本随时会改节点。每 3 秒静默比对一次，
            // 只有内容真的变化才替换，避免用户正在滚动时被反复重置。
            while (true) {
                kotlinx.coroutines.delay(3000)
                loadDom(silent = true)
            }
        } else load()
    }
    BackHandler { Router.pop() }

    // 5MB 源码在主线程 split 会直接 ANR；改到后台，并把超长单行切成小块，避免一行几十万字符把布局撑死。
    LaunchedEffect(text) {
        if (text.isEmpty()) { lines = emptyList(); parsing = false; return@LaunchedEffect }
        parsing = true
        lines = withContext(Dispatchers.Default) {
            val out = ArrayList<String>(4096)
            for (line in text.split("\n")) {
                if (line.length <= 4000) out.add(line)
                else {
                    var i = 0
                    while (i < line.length) {
                        out.add(line.substring(i, minOf(i + 4000, line.length)))
                        i += 4000
                    }
                }
            }
            out
        }
        parsing = false
    }
    // 源码可能有几万行，搜索必须在后台做，并且限制命中数量；否则每输入一个字符都会卡死/被系统杀掉。
    LaunchedEffect(lines, search) {
        if (search.isBlank()) {
            matches = emptyList()
            matchIndex = -1
            return@LaunchedEffect
        }
        val key = search
        val result = withContext(Dispatchers.Default) {
            val out = ArrayList<Int>(256)
            for (i in lines.indices) {
                if (lines[i].contains(key, ignoreCase = true)) {
                    out.add(i)
                    if (out.size >= 5000) break
                }
            }
            out
        }
        matches = result
        matchIndex = if (result.isEmpty()) -1 else 0
    }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("网页源码"), onBack = { Router.pop() }) {
            QText(
                if (wrap) L("换行：开") else L("换行：关"), fontSize = 12.sp, color = c.primary,
                modifier = Modifier.tap { wrap = !wrap }.padding(horizontal = 4.dp, vertical = 8.dp),
            )
            QIconButton("share", { shareText(com.qingfeng.browser.core.App.ctx, text.take(500_000), L("分享源码")) })
            QIconButton("copy", { copyToClipboard(com.qingfeng.browser.core.App.ctx, text.take(500_000), L("源码")) })
        }
        Column(Modifier.padding(horizontal = 12.dp)) {
            QText(finalUrl.ifBlank { url }, color = c.sub, fontSize = 12.sp, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            if (tabId == null) {
                QText(L("源码（该页面没有关联标签页，无法查看实时 DOM）"), color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
            } else {
                Segmented(listOf(L("源码"), L("实时 DOM")), mode, { mode = it })
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                QTextField(search, { search = it; matchIndex = -1 }, Modifier.weight(1f), placeholder = L("搜索源码"), leadingIcon = "search")
                Spacer(Modifier.width(8.dp))
                QText(
                    if (matches.isEmpty()) L("无匹配") else "${matchIndex + 1}/${matches.size}",
                    color = c.sub, fontSize = 12.sp,
                )
                Spacer(Modifier.width(4.dp))
                QIconButton("chevron_up", { jump(matches, matchIndex, -1) { matchIndex = it; scope.launch { listState.animateScrollToItem(it) } } }, size = 36.dp)
                QIconButton("chevron_down", { jump(matches, matchIndex, 1) { matchIndex = it; scope.launch { listState.animateScrollToItem(it) } } }, size = 36.dp)
            }
        }
        Spacer(Modifier.height(6.dp))
        when {
            loading || parsing -> Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) { Loading(); Spacer(Modifier.height(10.dp)); QText(L("正在加载…"), color = c.sub, fontSize = 13.sp) }
            error != null -> Column(Modifier.fillMaxWidth()) {
                EmptyView(error!!, icon = "warning")
                QButtonRetry { if (mode == 0) loadDom() else load() }
            }
            lines.isEmpty() -> EmptyView(L("内容为空"))
            else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                itemsIndexed(lines) { i, line ->
                    val hit = matchIndex >= 0 && matchIndex < matches.size && matches[matchIndex] == i
                    val bg = if (hit) c.chip else if (i % 2 == 1) c.card.copy(alpha = 0.5f) else c.card
                    val rowMod = if (wrap) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().horizontalScroll(horizontal)
                    Row(rowMod.background(bg)) {
                        QText("${i + 1}", Modifier.width(52.dp).padding(end = 8.dp), color = c.sub, fontSize = 12.sp, align = androidx.compose.ui.text.style.TextAlign.End)
                        BasicText(
                            line.ifEmpty { " " },
                            modifier = if (wrap) Modifier.weight(1f).padding(end = 8.dp) else Modifier.width(codeWidth),
                            style = TextStyle(color = c.text, fontSize = 13.sp, fontFamily = FontFamily.Monospace),
                        )
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

private fun jump(matches: List<Int>, cur: Int, step: Int, set: (Int) -> Unit) {
    if (matches.isEmpty()) return
    val next = if (cur < 0) 0 else (((cur + step) % matches.size) + matches.size) % matches.size
    set(next)
}

@Composable
private fun QButtonRetry(onClick: () -> Unit) {
    com.qingfeng.browser.ui.QButton(L("重试"), onClick, Modifier.padding(horizontal = 32.dp), style = com.qingfeng.browser.ui.BtnStyle.Primary)
}

/** 抓取原始源码（跟随重定向，使用浏览器 UA 与 Cookie，最多 5 MB） */
internal fun fetch(url: String): Result<Pair<String, String>> {
    return try {
        val builder = Request.Builder().url(url).header("User-Agent", Http.ua()).header("Accept", "text/html,*/*")
        CookieManager.getInstance().getCookie(url)?.let { builder.header("Cookie", it) }
        Http.client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return Result.failure(IllegalStateException("HTTP ${resp.code}"))
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            val capped = if (bytes.size > MAX_BYTES) bytes.copyOf(MAX_BYTES) else bytes
            val charset = resp.body?.contentType()?.charset() ?: Charsets.UTF_8
            Result.success(String(capped, charset) to resp.request.url.toString())
        }
    } catch (e: Exception) {
        Result.failure(e)
    }
}
