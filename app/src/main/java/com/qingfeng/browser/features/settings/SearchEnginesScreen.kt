package com.qingfeng.browser.features.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.SiteIcon
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SearchEngine
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QRadio
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors

/** 搜索引擎列表（route "search_engines"） */
@Composable
fun SearchEnginesScreen() {
    val s by SettingsStore.settings.collectAsState()
    val c = colors()
    var confirmDelete by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<SearchEngine?>(null) }
    var hint by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("搜索引擎"), { Router.pop() }) {
            QIconButton("plus", { Router.push("search_engine_edit", mapOf("key" to "custom_" + System.currentTimeMillis())) })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                SettingGroup(title = L("点击切换默认搜索引擎，点击右侧编辑")) {
                    Column {
                        s.searchEngines.forEachIndexed { i, e ->
                            if (i > 0) Divider()
                            androidx.compose.foundation.layout.Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                QRadio(e.key == s.effectiveDefaultEngineKey(), {
                                    SettingsStore.update { it.copy(defaultEngine = e.key, defaultEngineCustomized = true) }
                                })
                                Spacer(Modifier.width(8.dp))
                                // 有图标地址就用图标地址；否则按搜索引擎域名取站点 favicon，识别不出来时显示首字母。
                                SiteIcon(e.iconUrl.ifBlank { e.url }, 30.dp, radius = 8.dp, placeholder = "search", direct = e.iconUrl.isNotBlank())
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f).tap {
                                    SettingsStore.update { it.copy(defaultEngine = e.key, defaultEngineCustomized = true) }
                                }) {
                                    QText(e.displayName(), fontSize = 15.sp)
                                    Spacer(Modifier.height(2.dp))
                                    QText(e.url, color = c.sub, fontSize = 12.sp, maxLines = 1)
                                }
                                QIconButton("edit", { Router.push("search_engine_edit", mapOf("key" to e.key)) }, iconSize = 18.dp)
                                QIconButton("trash", { if (s.searchEngines.size <= 1) hint = L("至少保留一个搜索引擎") else confirmDelete = e }, iconSize = 18.dp, tint = c.danger)
                            }
                        }
                    }
                }
                if (hint != null) {
                    QText(hint!!, color = c.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
                }
                SettingGroup(footer = L("“恢复预设”会把内置的百度、必应、DuckDuckGo、谷歌、Yandex、Naver 重新加入列表")) {
                    com.qingfeng.browser.ui.QButton(
                        L("跟随所在地区自动选择"), {
                            SettingsStore.update { it.copy(defaultEngineCustomized = false) }
                        }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    Divider()
                    com.qingfeng.browser.ui.QButton(
                        L("恢复预设"), {
                            SettingsStore.update { st ->
                                val missing = SearchEngine.presets.filter { p -> st.searchEngines.none { it.key == p.key } }
                                st.copy(searchEngines = st.searchEngines + missing)
                            }
                        },
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                SettingGroup {
                    SwitchRow(L("网络搜索联想"), s.searchSuggest, { v -> SettingsStore.update { it.copy(searchSuggest = v) } },
                        Modifier.padding(horizontal = 0.dp))
                }
            }
        }
    }
    confirmDelete?.let { e ->
        ConfirmDialog(
            title = L("删除搜索引擎"), message = String.format(L("确定删除“%s”吗？"), e.displayName()),
            onConfirm = {
                val key = e.key
                confirmDelete = null
                SettingsStore.update { st ->
                    val list = st.searchEngines.filter { it.key != key }
                    val def = if (st.effectiveDefaultEngineKey() == key) (list.firstOrNull()?.key ?: "baidu") else st.defaultEngine
                    st.copy(searchEngines = list, defaultEngine = def, defaultEngineCustomized = st.defaultEngineCustomized || st.effectiveDefaultEngineKey() == key)
                }
            },
            onDismiss = { confirmDelete = null }, danger = true, confirmText = L("删除"),
        )
    }
}

/** 搜索引擎编辑页（route "search_engine_edit", args key） */
@Composable
fun SearchEngineEditScreen(args: Map<String, String>) {
    val key = args["key"] ?: ""
    val s by SettingsStore.settings.collectAsState()
    val existing = s.searchEngines.firstOrNull { it.key == key }
    var name by androidx.compose.runtime.remember(existing) { androidx.compose.runtime.mutableStateOf(existing?.name ?: "") }
    var url by androidx.compose.runtime.remember(existing) { androidx.compose.runtime.mutableStateOf(existing?.url ?: "") }
    var suggest by androidx.compose.runtime.remember(existing) { androidx.compose.runtime.mutableStateOf(existing?.suggestUrl ?: "") }
    var icon by androidx.compose.runtime.remember(existing) { androidx.compose.runtime.mutableStateOf(existing?.iconUrl ?: "") }
    val c = colors()
    BackHandler { Router.pop() }
    val valid = url.contains("{q}")
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("编辑搜索引擎"), { Router.pop() }) {
            com.qingfeng.browser.ui.QButton(L("保存"), {
                val e = SearchEngine(key, name.trim(), url.trim(), suggest.trim(), icon.trim(), existing?.builtin ?: false)
                SettingsStore.update { st ->
                    val list = if (existing == null) st.searchEngines + e else st.searchEngines.map { if (it.key == key) e else it }
                    st.copy(searchEngines = list)
                }
                Router.pop()
            }, enabled = valid, height = 34.dp, style = com.qingfeng.browser.ui.BtnStyle.Primary)
        }
        Column(Modifier.fillMaxSize()) {
            SettingGroup(title = L("名称")) {
                com.qingfeng.browser.ui.QTextField(name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), placeholder = L("留空则按网址自动识别，如 Google"))
            }
            SettingGroup(title = L("搜索地址模板"), footer = L("用 {q} 表示搜索词，例如 https://www.baidu.com/s?wd={q}")) {
                com.qingfeng.browser.ui.QTextField(url, { url = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), placeholder = "https://example.com/s?q={q}")
            }
            SettingGroup(title = L("联想接口模板（可选）"), footer = L("用 {q} 表示搜索词，接口需返回 JSON 数组")) {
                com.qingfeng.browser.ui.QTextField(suggest, { suggest = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), placeholder = "https://example.com/sug?q={q}")
            }
            SettingGroup(title = L("图标地址（可选）"), footer = L("填入可直接打开的图片地址（含 ico、svg、webp 等），保存后列表会优先显示这张图")) {
                com.qingfeng.browser.ui.QTextField(icon, { icon = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), placeholder = "https://example.com/favicon.ico")
                if (icon.isNotBlank()) {
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteIcon(icon.trim(), 40.dp, radius = 10.dp, placeholder = "image", direct = true)
                        Spacer(Modifier.width(12.dp))
                        QText(L("图标预览"), color = c.sub, fontSize = 12.sp)
                    }
                }
            }
            if (!valid) QText(L("搜索地址需包含 {q}"), color = c.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
        }
    }
}
