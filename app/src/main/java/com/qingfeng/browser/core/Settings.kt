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
        val presets = listOf(BAIDU, BING, DUCK, GOOGLE)
    }
}

@Serializable
data class QuickSite(val title: String, val url: String, /** 图标：http 地址或本地文件路径，空则自动抓取 */ val icon: String = "")

@Serializable
data class ToolbarItem(val key: String, val enabled: Boolean = true)

/**
 * 全局设置。所有字段均有默认值；修改请使用 [SettingsStore.update]。
 */
@Serializable
data class Settings(
    // ---- 通用 ----
    val language: String = "zh",                 // zh | en | system
    val themeMode: String = "system",            // light | dark | system
    val addressBarPosition: String = "top",      // top | bottom
    val exitPolicy: String = "keep",             // keep 退出保留标签 | close 退出关闭所有标签
    val startupPolicy: String = "restore",       // restore 恢复上次页面 | home 打开新标签页
    val newLinkBehavior: String = "current",     // current | foreground | background
    val homepageMode: String = "grid",           // blank | grid
    val homeSearchBoxPosition: String = "center", // top | center | bottom
    val quickSites: List<QuickSite> = listOf(
        QuickSite("百度", "https://www.baidu.com"),
        QuickSite("哔哩哔哩", "https://www.bilibili.com"),
        QuickSite("淘宝", "https://www.taobao.com"),
        QuickSite("京东", "https://www.jd.com"),
        QuickSite("知乎", "https://www.zhihu.com"),
        QuickSite("微博", "https://weibo.com"),
        QuickSite("GitHub", "https://github.com"),
        QuickSite("天猫", "https://www.tmall.com"),
    ),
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
    fun engine(): SearchEngine = searchEngines.firstOrNull { it.key == defaultEngine } ?: SearchEngine.BAIDU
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
        // 1.0.3 起首页搜索框默认居中；老用户只迁移一次，之后仍可自行在设置里改。
        if (!sp.getBoolean("homeSearchCenterMigrated", false)) {
            _settings.value = _settings.value.copy(homeSearchBoxPosition = "center")
            sp.edit().putBoolean("homeSearchCenterMigrated", true)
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
