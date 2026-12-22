package com.qingfeng.browser.browser

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.SearchEngine
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ChoiceDialog
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.glassSurface
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap

/** 识别当前搜索结果页使用的引擎与关键词，便于不离开页面直接换引擎重搜。 */
object SearchSwitch {
    data class Match(val engine: SearchEngine, val query: String)

    fun match(url: String, engines: List<SearchEngine>): Match? {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val pageHost = uri.host?.lowercase()?.removePrefix("www.") ?: return null
        if (pageHost.isBlank()) return null
        for (e in engines) {
            if (e.url.isBlank() || !e.url.contains("{q}")) continue
            val t = runCatching { Uri.parse(e.url.replace("{q}", "__qf_query__")) }.getOrNull() ?: continue
            val tHost = t.host?.lowercase()?.removePrefix("www.") ?: continue
            if (pageHost != tHost && !pageHost.endsWith(".$tHost")) continue
            val key = t.queryParameterNames.firstOrNull { t.getQueryParameter(it) == "__qf_query__" }
                ?: listOf("q", "wd", "word", "query", "text", "keyword", "search_query")
                    .firstOrNull { !uri.getQueryParameter(it).isNullOrBlank() }
                ?: continue
            val q = uri.getQueryParameter(key)?.trim().orEmpty()
            if (q.isNotBlank()) return Match(e, q)
        }
        return null
    }

    fun switchTo(engine: SearchEngine, query: String): String =
        engine.url.replace("{q}", Uri.encode(query))
}

@Composable
fun SearchSwitchChip(tab: Tab, modifier: Modifier = Modifier) {
    val settings by App.settings.collectAsState()
    val page = tab.page
    val match = remember(page.url, settings.searchEngines) {
        SearchSwitch.match(page.url, settings.searchEngines)
    } ?: return
    if (settings.searchEngines.size < 2) return
    var picking by remember(tab.id) { mutableStateOf(false) }
    val c = colors()
    androidx.compose.foundation.layout.Row(
        modifier
            .glassSurface(c, 16.dp, 6.dp)
            .tap { picking = true }
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Icon("search", tint = c.primary, size = 14.dp)
        QText(
            L("换搜索引擎"),
            fontSize = 12.sp,
            color = c.text,
            modifier = Modifier.padding(start = 5.dp),
        )
    }
    if (picking) {
        ChoiceDialog(
            title = L("用其他搜索引擎重新搜索"),
            options = settings.searchEngines.filter { it.url.isNotBlank() }
                .map { it.key to it.displayName().ifBlank { it.url } },
            selected = match.engine.key,
            onSelect = { key ->
                picking = false
                val target = settings.searchEngines.firstOrNull { it.key == key } ?: return@ChoiceDialog
                Tabs.load(tab, SearchSwitch.switchTo(target, match.query))
                Toasts.show(String.format(L("已用 %s 重新搜索"), target.displayName()))
            },
            onDismiss = { picking = false },
        )
    }
}
