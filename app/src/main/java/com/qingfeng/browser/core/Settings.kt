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

        /** 用户只填了普通搜索地址、没写 {q} 时补上查询参数，避免保存按钮一直灰着。 */
        fun normalizeTemplate(raw: String): String {
            var u = raw.trim()
            if (u.isEmpty()) return u
            if (!(u.startsWith("http://") || u.startsWith("https://"))) {
                // 允许用户直接粘贴 baidu.com/s?wd={q} 这种省略协议的地址。
                if (!u.contains('.')) return u
                u = "https://$u"
            }
            if (u.contains("{q}")) return u
            return if (u.contains("?")) "$u&q={q}" else "$u?q={q}"
        }
    }

    /** 显示名跟随界面语言；空名称时根据网址自动识别（如 google.com → Google / 谷歌）。 */
    fun displayName(): String {
        val source = name.trim().ifBlank {
            derivedZhName().ifBlank {
                // 连域名都解析不出来时，至少给一个可辨认的名字，绝不显示空白行。
                key.trim().ifBlank { "搜索引擎" }
            }
        }
        return Strings.t(source).ifBlank { source }
    }

    /** 名称留空时由搜索地址推导；常见引擎用中文名，未知域名用首段域名。 */
    fun derivedZhName(): String {
        val host = try {
            // {q} 是非法 URI 字符，直接交给 URI 会抛异常，导致所有带模板的引擎都识别不出域名。
            val probe = (if (url.contains("://")) url else "https://$url").replace("{q}", "q")
            java.net.URI(probe).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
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
            h.contains("quark.") || h == "quark.sm.cn" || h.endsWith(".sm.cn") -> "夸克搜索"
            h.contains("douyin.") || h.contains("douyin.com") -> "抖音搜索"
            h.contains("toutiao.") -> "头条搜索"
            h.contains("so.com") || (h.contains("360") && h.contains("so.")) -> "360搜索"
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
    /** 浏览器内核：webview 系统内核 | gecko 满天星（实验） */
    val browserEngine: String = "gecko",
    val addressBarPosition: String = "bottom",   // top | bottom
    /** 单手模式：off | left | right，整体内容向一侧收窄 */
    val oneHandMode: String = "off",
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
    val webFilter: String = "none",              // none | grayscale | invert
    val fingerprintProtect: Boolean = false,     // 抹平部分 WebView/Canvas 指纹
    val forceOrientation: String = "auto",        // auto | portrait | landscape
    /** 浏览网页时保持屏幕常亮（视频播放/全屏另有独立的亮屏逻辑） */
    val keepScreenOn: Boolean = false,
    val uiFont: String = "",                     // 界面字体：空=系统，qfbuiltin:*=内置，其他=文件路径
    val webFont: String = "",                    // 网页字体：空=系统，qfbuiltin:*=内置，其他=文件路径
    val blockAds: Boolean = true,
    val blockMalware: Boolean = true,
    val openExternalConfirm: Boolean = true,     // 打开外部 App / 自动下载前询问
    /** 从当前网站跳到不同站点时提示，防止钓鱼/误触 */
    val domainWarn: Boolean = true,
    /** 从屏幕左右边缘滑动前进/后退；默认开启，可关闭防误触 */
    val swipeNav: Boolean = true,
    val videoFloating: Boolean = true,
    val autoFillPasswords: Boolean = true,
    val autoFillForms: Boolean = true,
    val telMailLinkify: Boolean = true,
    /** 网页表单自动保存草稿，刷新后恢复；密码框永不保存 */
    val formDraft: Boolean = true,
    /** 网页读取剪贴板时弹原生确认 */
    val clipboardPrompt: Boolean = true,
    /** 是否允许网页使用摄像头/麦克风（WebRTC 画面采集） */
    val webrtcEnabled: Boolean = true,
    /** 禁止网页建立 WebSocket 连接；关闭时只记录日志 */
    val blockWebSocket: Boolean = false,
    // ---- 网络代理（WebView 的 HTTP 代理；不是全局 VPN） ----
    val proxyEnabled: Boolean = false,
    val proxyHost: String = "",
    val proxyPort: Int = 8080,
    val proxyBypassLocal: Boolean = true,
    // ---- 隐私 ----
    /** 默认允许第三方 Cookie：图形验证码/登录 SDK 常在跨域 iframe 里跑，禁用会只画出半截。 */
    val thirdPartyCookies: Boolean = true,
    val clearHistoryOnExit: Boolean = false,
    val clearCacheOnExit: Boolean = false,
    val clearCookiesOnExit: Boolean = false,
    val clearDownloadsOnExit: Boolean = false,
    /** 无痕标签里下载的文件，退出无痕时自动删除；关闭则保留为普通下载 */
    val incognitoDownloadAutoDelete: Boolean = true,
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
    /** 全局弹窗外观：native_sharp / native_round / glass / compact */
    val dialogStyle: String = "glass",
) {
    /** 未手动指定时，默认搜索引擎跟随设备所在国家/地区。 */
    fun effectiveDefaultEngineKey(): String =
        if (defaultEngineCustomized) defaultEngine else RegionPresets.defaultEngineKey(DeviceRegion.country())

    fun engine(): SearchEngine {
        val key = effectiveDefaultEngineKey()
        val candidates = ArrayList<SearchEngine>()
        searchEngines.firstOrNull { it.key == key }?.let { candidates.add(it) }
        SearchEngine.presets.firstOrNull { it.key == key }?.let { candidates.add(it) }
        candidates.addAll(searchEngines)
        candidates.addAll(SearchEngine.presets)
        candidates.add(SearchEngine.GOOGLE)
        // 用户自建/编辑过的条目可能链接为空或不含 {q}；直接拿它搜索会打开空白页。
        // 先规范化模板，再挑第一个真正可用的引擎。
        for (e in candidates) {
            val t = SearchEngine.normalizeTemplate(e.url)
            if (t.contains("{q}")) return if (t == e.url) e else e.copy(url = t)
        }
        return SearchEngine.GOOGLE
    }
    fun toolbarEnabled(key: String): Boolean = toolbarItems.firstOrNull { it.key == key }?.enabled ?: false
}

/**
 * 1.0.6 → 1.0.7 的一次性迁移：只补“用户是否改过”的标记。
 * 绝不向 searchEngines 追加任何预设；用户删掉的引擎必须保持删除状态。
 */
internal fun migrateSettings107(
    s: Settings,
    hasStored: Boolean,
    alreadyDone: Boolean,
    hasCustomizationFlags: Boolean = false,
): Settings {
    if (!hasStored || alreadyDone) return s
    // 新版已明确保存过这两个标记时，原样保留，连“跟随地区(true/false)”也不能改。
    if (hasCustomizationFlags) return s
    // 只有从没有这两个字段的旧版本升级时才推断；推断后也只锁定旧值，不追加任何预设。
    return s.copy(
        quickSitesCustomized = s.quickSitesCustomized || s.quickSites.isNotEmpty(),
        defaultEngineCustomized = true,
    )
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
        // 旧版快捷站点/默认引擎迁移只执行一次；绝不能每次启动重算，
        // 更不能把用户主动删除的预设搜索引擎自动加回来。
        // 1.4.1 兼容迁移：图形验证码/登录 SDK 常在跨域 iframe 中运行，
        // 旧默认值 false 会让验证码只画出一半；一次性打开，用户之后仍可在设置里关闭。
        if (!sp.getBoolean("thirdPartyCookiesCompat141", false)) {
            if (!_settings.value.thirdPartyCookies) {
                _settings.value = _settings.value.copy(thirdPartyCookies = true)
                sp.edit().putString("json", json.encodeToString(_settings.value)).commit()
            }
            sp.edit().putBoolean("thirdPartyCookiesCompat141", true).apply()
        }
        if (!sp.getBoolean("settingsMigration107", false)) {
            if (raw != null) {
                val hasFlags = raw.contains("\"defaultEngineCustomized\"") && raw.contains("\"quickSitesCustomized\"")
                val cur = migrateSettings107(
                    _settings.value,
                    hasStored = true,
                    alreadyDone = false,
                    hasCustomizationFlags = hasFlags,
                )
                if (cur != _settings.value) {
                    _settings.value = cur
                    sp.edit().putString("json", json.encodeToString(cur)).commit()
                }
            }
            // 全新安装也必须落标记，否则用户第一次选择“跟随地区”后重启会被迁移覆盖。
            sp.edit().putBoolean("settingsMigration107", true).commit()
        }
        // 旧版布局迁移会覆盖用户主动选择的地址栏位置/首页搜索框位置，已废弃。
        // 只保留标记，避免以后误判；不再修改任何现有设置。
        if (!sp.getBoolean("layoutV2Migrated", false)) {
            sp.edit().putBoolean("layoutV2Migrated", true).apply()
        }
    }

    fun update(block: (Settings) -> Settings) {
        val s = block(_settings.value)
        _settings.value = s
        try {
            // 删除搜索引擎后立刻清进程也必须保留；同步提交这份很小的 JSON。
            sp.edit().putString("json", json.encodeToString(s)).commit()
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
