package com.qingfeng.browser.browser

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.normalizeInput
import com.qingfeng.browser.features.ads.Suggestions
import com.qingfeng.browser.features.bookmarks.Bookmarks
import com.qingfeng.browser.ui.ChoiceDialog
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.glassSurface
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap
import kotlinx.coroutines.delay

data class Suggestion(val icon: String, val text: String, val sub: String, val kind: String)

/** 地址栏输入界面（覆盖在网页之上） */
@Composable
fun AddressInput(tab: Tab, initial: String, onDismiss: () -> Unit) {
    val settings by App.settings.collectAsState()
    val c = colors()
    var text by remember { mutableStateOf(initial) }
    var enginePicker by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.requestFocus() }

    fun go(input: String) {
        // !b 关键词 / !g 关键词：临时切换搜索引擎，不写入默认引擎。
        val bang = Regex("^!(\\w+)\\s+(.+)$").find(input.trim())
        if (bang != null) {
            val code = bang.groupValues[1].lowercase()
            val key = when (code) {
                "b", "baidu" -> "baidu"
                "g", "google" -> "google"
                "d", "ddg", "duck", "duckduckgo" -> "duck"
                "y", "yandex" -> "yandex"
                "n", "naver" -> "naver"
                "s", "sogou" -> "sogou"
                "t", "toutiao" -> "toutiao"
                "q", "quark" -> "quark"
                else -> code
            }
            val engine = settings.searchEngines.firstOrNull { it.key.equals(key, true) }
                ?: settings.searchEngines.firstOrNull { it.key.startsWith(key, true) }
            if (engine != null) {
                val term = bang.groupValues[2]
                if (!tab.incognito) SearchHistory.add(term)
                Tabs.loadActive(tab, engine.url.replace("{q}", Uri.encode(term)))
                onDismiss()
                return
            }
        }
        val n = normalizeInput(input)
        if (n.isEmpty()) return
        val url = if (n.startsWith("search:")) {
            val term = n.removePrefix("search:")
            if (!tab.incognito) SearchHistory.add(term)
            settings.engine().url.replace("{q}", Uri.encode(term))
        } else n
        Tabs.loadActive(tab, url)
        onDismiss()
    }

    val remote = remember(text) { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(text, settings.searchSuggest) {
        val q = text.trim()
        remote.value = emptyList()
        if (!settings.searchSuggest || q.length < 2) return@LaunchedEffect
        delay(220)
        try { remote.value = Suggestions.fetch(settings.engine(), q).take(8) } catch (_: Exception) { }
    }
    val local = remember(text) { mutableStateOf<List<Suggestion>>(emptyList()) }
    LaunchedEffect(text) {
        val q = text.trim()
        if (q.isEmpty()) {
            local.value = if (tab.incognito) emptyList() else SearchHistory.all(10).map { Suggestion("clock", it, L("搜索历史"), "search") }
        } else {
            delay(60)
            local.value = localMatches(q, tab.incognito)
        }
    }
    val suggestions = ArrayList<Suggestion>()
    if (text.isNotBlank()) suggestions.add(Suggestion("search", text, settings.engine().displayName(), "search"))
    suggestions.addAll(local.value)
    remote.value.forEach { s -> if (local.value.none { it.text.equals(s, true) }) suggestions.add(Suggestion("search", s, L("搜索建议"), "search")) }

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(c.bg, c.bg2)))
            .statusBarsPadding().imePadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 9.dp, top = 6.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QIconButton("back", onDismiss)
            Row(
                Modifier.weight(1f).height(48.dp).glassSurface(c, 24.dp, 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.tap { enginePicker = true }.padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QText(settings.engine().displayName(), fontSize = 14.sp)
                    Icon("expand_more", tint = c.sub, size = 16.dp)
                }
                QTextField(
                    text, { text = it }, Modifier.weight(1f).focusRequester(fr).padding(end = 4.dp),
                    placeholder = L("搜索或输入网址"), keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go,
                    bg = Color.Transparent, singleLine = true,
                    onDone = { go(text) },
                    trailing = {
                        if (text.isNotEmpty()) QIconButton("clear", { text = "" }, size = 32.dp, iconSize = 16.dp)
                        else if (tab.page.security == com.qingfeng.browser.browser.Security.HTTPS) Icon("lock", tint = c.success, size = 16.dp)
                    },
                )
            }
            QText(
                L("取消"), color = c.primary, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                modifier = Modifier.tap { onDismiss() }
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.primary.copy(alpha = 0.08f))
                    .padding(horizontal = 13.dp, vertical = 8.dp),
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 6.dp, bottom = 18.dp),
        ) {
            if (suggestions.isEmpty() && text.isEmpty() && !tab.incognito) {
                item { QText(L("搜索历史与书签匹配仅保存在本机"), color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(16.dp)) }
            }
            items(suggestions) { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 3.dp)
                        .glassSurface(c, 16.dp, 6.dp)
                        .tap {
                            when (s.kind) {
                                "search" -> go("search:" + s.text)
                                else -> go(s.text)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(s.icon, tint = if (s.kind == "search") c.primary else c.sub, size = 17.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        QText(s.text, fontSize = 15.sp, maxLines = 1)
                        if (s.sub.isNotBlank()) QText(s.sub, fontSize = 12.sp, color = c.sub, maxLines = 1)
                    }
                    Icon(
                        "arrow_up", tint = c.sub, size = 14.dp,
                        modifier = Modifier.tap { text = s.text }
                            .clip(RoundedCornerShape(8.dp)).background(c.field.copy(alpha = 0.7f))
                            .padding(5.dp),
                    )
                }
            }
            if (text.isBlank() && !tab.incognito && SearchHistory.all(1).isNotEmpty()) {
                item {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                            .glassSurface(c, 16.dp, 6.dp)
                            .tap { SearchHistory.clear(); local.value = emptyList() }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon("trash", tint = c.sub, size = 16.dp)
                        Spacer(Modifier.width(8.dp))
                        QText(L("清除搜索历史"), color = c.sub, fontSize = 13.sp)
                    }
                }
            }
        }
    }

    if (enginePicker) {
        ChoiceDialog(
            title = L("搜索引擎"),
            options = settings.searchEngines
                .filter { it.url.isNotBlank() }
                .map { it.key to it.displayName().ifBlank { it.url } } + ("__manage" to L("管理搜索引擎")),
            selected = settings.effectiveDefaultEngineKey(),
            onSelect = { key ->
                enginePicker = false
                if (key == "__manage") Router.push("search_engines") else SettingsStore.update { it.copy(defaultEngine = key, defaultEngineCustomized = true) }
            },
            onDismiss = { enginePicker = false },
        )
    }
    Box {}
}

/** 本地匹配：历史记录 + 书签（含搜索历史） */
private fun localMatches(q: String, incognito: Boolean): List<Suggestion> {
    val out = ArrayList<Suggestion>()
    val like = "%" + q.replace("%", "").replace("_", "") + "%"
    try {
        if (!incognito) {
            App.db.q("SELECT DISTINCT url, title FROM history WHERE title LIKE ? OR url LIKE ? ORDER BY time DESC LIMIT 8", arrayOf(like, like)).use { c ->
                while (c.moveToNext()) out.add(Suggestion("history", c.getString(0), c.getString(1), "url"))
            }
            SearchHistory.all(50).filter { it.contains(q, true) }.take(5).forEach { out.add(Suggestion("clock", it, L("搜索历史"), "search")) }
        }
        Bookmarks.search(q).filter { it.url.isNotBlank() }.take(6).forEach { out.add(Suggestion("bookmark", it.url, it.title, "url")) }
    } catch (_: Exception) { }
    return out.distinctBy { it.text }.take(14)
}
