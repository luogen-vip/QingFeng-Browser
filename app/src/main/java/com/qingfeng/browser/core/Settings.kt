package com.qingfeng.browser.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SearchEngine(
    val key: String,
    val name: String,
    /** 搜索地址模板，{q} 会被替换为 URL 编码后的关键词 */
    val url: String,
    /** 联想接口模板，{q} 为关键词；为空则不联网联想 */
    val suggestUrl: String = "",
    val iconUrl: String = "",
    val builtin: Boolean = false,
) {
    companion object {
        val BAIDU = SearchEngine("baidu", "百度", "https://www.baidu.com/s?wd={q}", "qf-baidu")
        val BING = SearchEngine("bing", "必应", "https://cn.bing.com/search?q={q}", "https://api.bing.com/qsonh.aspx?form=QBLH&q={q}")
        val DUCK = SearchEngine("duck", "DuckDuckGo", "https://duckduckgo.com/?q={q}", "https://duckduckgo.com/ac/?q={q}&type=list")
        val GOOGLE = SearchEngine("google", "谷歌", "https://www.google.com/search?q={q}", "https://suggestqueries.google.com/complete/search?client=firefox&q={q}")
        val YANDEX = SearchEngine("yandex", "Yandex", "https://yandex.com/search/?text={q}", "")
        val NAVER = SearchEngine("naver", "Naver", "https://search.naver.com/search.naver?query={q}", "")
        val presets = listOf(BAIDU, BING, DUCK, GOOGLE, YANDEX, NAVER)
    }

    /** 显示名跟随界面语言；空名称时根据网址自动识别（如 google.com → Google / 谷歌）。 */
    fun displayName(): String {
        val source = name.ifBlank { derivedZhName() }
        return Strings.t(source).ifBlank { source }
    }

    private fun derivedZhName(): String {
        val host = try { java.net.URI(if (url.contains("://")) url else "https://$url").host.orEmpty() } catch (_: Exception) { "" }
        val h = host.removePrefix("www.").lowercase()
        return when {
            h.contains("baidu.") -> "百度"
            h.contains("bing.") -> "必应"
            h.contains("google.") -> "谷歌"
            h.contains("duckduckgo.") -> "DuckDuckGo"
            h.contains("yandex.") -> "Yandex"
            h.contains("naver.") -> "Naver"
            h.contains("yahoo.") -> "Yahoo"
            h.contains("sogou.") -> "搜狗"
            h.contains("so.") && h.contains("360") -> "360搜索"
            h.isBlank() -> ""
            else -> h.substringBefore('.').replaceFirstChar { it.uppercase() }
        }
    }
}

@Serializable
data class QuickSite(
    val title: String,
    val url: String,
    /** 图标：http 地址或本地文件路径，空则自动抓取 */
    val icon: String = "",
    /** 内置地区站点标识；非空时标题随界面语言变化 */
    val regionalKey: String = "",
)

@Serializable
data class ToolbarItem(val key: String, val enabled: Boolean = true)

/**
 * 全局设置。所有字段均有默认值；修改请使用 [SettingsStore.update]。
 */
@Serializable
data class Settings(
    // ---- 通用 ----
    val language: String = "zh",                 // zh | en | system | pack:<id>
    /** 启用自定义语言包前使用的内置语言，停用语言包时恢复 */
    val languageBeforePack: String = "zh",
    val themeMode: String = "system",            // light | dark | system
    val addressBarPosition: String = "bottom",   // top | bottom
    val exitPolicy: String = "keep",             // keep 退出保留标签 | close 退出关闭所有标签
    val startupPolicy: String = "restore",       // restore 恢复上次页面 | home 打开新标签页
    val newLinkBehavior: String = "current",     // current | foreground | background
    val homepageMode: String = "grid",           // blank | grid
    val homeSearchBoxPosition: String = "top",    // top | center | bottom
    val quickSites: List<QuickSite> = emptyList(),
    /** 用户是否手动增删/替换过快捷网站；未改过时按所在地区自动生成 */
    val quickSitesCustomized: Boolean = false,
    val showWeather: Boolean = false,
    val weatherUseLocation: Boolean = true,
    val weatherCity: String = "",
    val weatherLat: Double = 0.0,
    val weatherLon: Double = 0.0,
    val rssEnabled: Boolean = false,
    val autoHideToolbar: Boolean = true,
    /** 工具栏按钮：可选 back forward home refresh tabs incognito bookmarks downloads share add split */
    val toolbarItems: List<ToolbarItem> = listOf(
        ToolbarItem("back"), ToolbarItem("forward"), ToolbarItem("home"), ToolbarItem("refresh", false),
        ToolbarItem("tabs"), ToolbarItem("incognito", false), ToolbarItem("bookmarks", false),
        ToolbarItem("downloads", false), ToolbarItem("share", false), ToolbarItem("add", false), ToolbarItem("split", false),
    ),
    // ---- 网页浏览 ----
    val searchEngines: List<SearchEngine> = SearchEngine.presets,
    val defaultEngine: String = "baidu",
    /** 用户是否手动改过默认搜索引擎；未改过时按所在地区自动选择 */
    val defaultEngineCustomized: Boolean = false,
    /** 所在地区：auto 或 ISO 国家码 */
    val regionCode: String = "auto",
    val searchSuggest: Boolean = true,
    val javaScript: Boolean = true,
    val loadImages: Boolean = true,
    val forceZoom: Boolean = false,
    val textZoom: Int = 100,
    val pullToRefresh: Boolean = true,
    val desktopMode: Boolean = false,            // 手机模式 / 电脑模式
    val userAgentMode: String = "mobile",        // mobile | desktop | custom
    val customUA: String = "",
    val webDarkMode: Boolean = false,            // 网页强制深色
    val uiFont: String = "",                     // 界面字体文件路径
    val webFont: String = "",                    // 网页默认字体文件路径
    val blockAds: Boolean = true,
    val blockMalware: Boolean = true,
    val openExternalConfirm: Boolean = true,     // 打开外部 App / 自动下载前询问
    val videoFloating: Boolean = true,
    val autoFillPasswords: Boolean = true,
    val autoFillForms: Boolean = true,
    val telMailLinkify: Boolean = true,
    // ---- 隐私 ----
    val thirdPartyCookies: Boolean = false,
    val clearHistoryOnExit: Boolean = false,
    // ---- 下载 ----
    val downloadDir: String = "",                // SAF 目录树 URI，空为应用默认目录
    val askDownloadLocation: Boolean = false,
    val mobileDataWarned: Boolean = false,       // 移动数据提示“不再提示”
    val mobileDataWarn: Boolean = true,
    /** 用哪个已安装应用处理网页下载；空为内置下载器 */
    val externalDownloader: String = "",
    // ---- 扩展能力 ----
    val mcpEnabled: Boolean = false,
    val mcpPort: Int = 9222,
    val mcpToken: String = "",
    val clipboardSyncEnabled: Boolean = false,
    // ---- 更新 ----
    val autoCheckUpdate: Boolean = true,
    val updateRepo: String = "luogen-vip/QingFeng-Browser",
    val lastUpdateCheck: Long = 0L,
    val ignoredUpdate: String = "",
    // ---- 个人 ----
    val profileName: String = "",
    val profileAvatar: String = "",
    // ---- 首页背景与节日 ----
    val homeBackground: String = "",              // 用户自定义首页背景图片路径
    val festivalEnabled: Boolean = true,          // 节日祝福、皮肤、背景、图标
    val festivalCountry: String = "auto",         // auto 或 ISO 国家码
    val festivalTestId: String = "",              // 仅调试/测试版使用：强制预览某个节日
    val lastFestivalGreeted: String = "",         // 已弹过祝福的节日标识，避免同一天重复弹
    // 标签页总览是否使用宫格（true）或单卡左右滑动（false）
    val tabOverviewGrid: Boolean = false,
) {
    /** 未手动指定时，默认搜索引擎跟随设备所在国家/地区。 */
    fun effectiveDefaultEngineKey(): String =
        if (defaultEngineCustomized) defaultEngine else RegionPresets.defaultEngineKey(DeviceRegion.country())

    fun engine(): SearchEngine {
        val key = effectiveDefaultEngineKey()
        return searchEngines.firstOrNull { it.key == key }
            ?: SearchEngine.presets.firstOrNull { it.key == key }
            ?: searchEngines.firstOrNull { it.key == "google" }
            ?: SearchEngine.GOOGLE
    }
    fun toolbarEnabled(key: String): Boolean = toolbarItems.firstOrNull { it.key == key }?.enabled ?: false
}

object SettingsStore {
    private lateinit var sp: SharedPreferences
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val raw = sp.getString("json", null)
        if (raw != null) {
            try {
                _settings.value = json.decodeFromString(Settings.serializer(), raw)
            } catch (_: Exception) {
            }
        }
        // 1.0.7 起默认快捷站点和默认搜索引擎按地区自动生成；只有用户确实改过才保留。
        run {
            val legacy = listOf(
                QuickSite("百度", "https://www.baidu.com"), QuickSite("哔哩哔哩", "https://www.bilibili.com"),
                QuickSite("淘宝", "https://www.taobao.com"), QuickSite("京东", "https://www.jd.com"),
                QuickSite("知乎", "https://www.zhihu.com"), QuickSite("微博", "https://weibo.com"),
                QuickSite("GitHub", "https://github.com"), QuickSite("天猫", "https://www.tmall.com"),
            )
            val s = _settings.value
            val customSites = s.quickSites.isNotEmpty() && s.quickSites != legacy
            // 1.0.6 及以前默认是百度；存成其它值说明用户手动改过，升级后不要被地区默认覆盖。
            val customEngine = s.defaultEngine != "baidu"
            var cur = s
            val regionalPresets = listOf(SearchEngine.YANDEX, SearchEngine.NAVER)
            val missingRegional = regionalPresets.filter { p -> cur.searchEngines.none { it.key == p.key } }
            if (missingRegional.isNotEmpty()) cur = cur.copy(searchEngines = cur.searchEngines + missingRegional)
            if (customSites != cur.quickSitesCustomized || customEngine != cur.defaultEngineCustomized) {
                cur = cur.copy(quickSitesCustomized = customSites, defaultEngineCustomized = customEngine)
            }
            if (cur != s) {
                _settings.value = cur
                sp.edit().putString("json", json.encodeToString(cur)).apply()
            }
        }
        // 1.0.3 曾把首页搜索框迁移到居中；1.0.8 按产品要求恢复“搜索框靠上、地址栏底部”。
        // 老用户只迁移一次，之后仍可在设置里自行改回。
        if (!sp.getBoolean("homeSearchCenterMigrated", false)) {
            sp.edit().putBoolean("homeSearchCenterMigrated", true).apply()
        }
        if (!sp.getBoolean("layoutV2Migrated", false)) {
            _settings.value = _settings.value.copy(addressBarPosition = "bottom", homeSearchBoxPosition = "top")
            sp.edit().putBoolean("layoutV2Migrated", true)
                .putString("json", json.encodeToString(_settings.value)).apply()
        }
    }

    fun update(block: (Settings) -> Settings) {
        val s = block(_settings.value)
        _settings.value = s
        try {
            sp.edit().putString("json", json.encodeToString(s)).apply()
        } catch (_: Exception) {
        }
    }

    fun replace(s: Settings) {
        _settings.value = s
        try {
            sp.edit().putString("json", json.encodeToString(s)).apply()
        } catch (_: Exception) {
        }
    }
}
