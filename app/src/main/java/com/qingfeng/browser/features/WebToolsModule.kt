package com.qingfeng.browser.features

import android.content.Context
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.PageScripts
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.features.ads.AdBlocker
import com.qingfeng.browser.features.ads.AdRulesScreen
import com.qingfeng.browser.features.ads.MalwareGuard
import com.qingfeng.browser.features.mcp.McpScreen
import com.qingfeng.browser.features.mcp.McpServer
import com.qingfeng.browser.features.reader.Reader
import com.qingfeng.browser.features.reader.ReaderService
import com.qingfeng.browser.features.reader.ReaderViewScreen
import com.qingfeng.browser.features.rss.Rss
import com.qingfeng.browser.features.rss.RssScreen
import com.qingfeng.browser.features.source.SourceViewerScreen
import com.qingfeng.browser.features.userscripts.UserScriptGm
import com.qingfeng.browser.features.userscripts.UserscriptEditScreen
import com.qingfeng.browser.features.userscripts.Userscripts
import com.qingfeng.browser.features.userscripts.UserscriptsScreen
import com.qingfeng.browser.features.weather.Weather
import com.qingfeng.browser.features.weather.WeatherScreen
import com.qingfeng.browser.ui.Icons
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** 本模块组（广告拦截 / RSS / 天气 / 朗读 / 调试接口 / 用户脚本 / 源码）的统一入口 */
object WebToolsModule {
    fun init(ctx: Context) {
        Icons.extra["terminal"] = "M4 5h16a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM7 9l3 3-3 3M12 15h5"
        Icons.extra["wind"] = "M3 8h9a3 3 0 1 0-3-3M3 12h14a3 3 0 1 1-3 3M3 16h7a2.5 2.5 0 1 1-2.5 2.5"
        Icons.extra["source"] = "M8 7l-5 5 5 5M16 7l5 5-5 5M13 4l-2 16"

        AdBlocker.init(ctx)
        MalwareGuard.init(ctx)
        Rss.init(ctx)
        Weather.init(ctx)
        Reader.init(ctx)
        // 划词朗读条常驻注入：选中文字后页面底部出现“朗读选中 / 整段 / 复制”。
        PageScripts.end.add { url ->
            if (url.startsWith("http")) Reader.SELECTION_JS else null
        }
        Userscripts.init(ctx)
        UserScriptGm.init()

        com.qingfeng.browser.core.Router.register("ad_rules") { AdRulesScreen(it) }
        com.qingfeng.browser.core.Router.register("rss") { RssScreen(it) }
        com.qingfeng.browser.core.Router.register("weather") { WeatherScreen(it) }
        com.qingfeng.browser.core.Router.register("mcp") { McpScreen(it) }
        com.qingfeng.browser.core.Router.register("userscripts") { UserscriptsScreen(it) }
        com.qingfeng.browser.core.Router.register("userscript_edit") { UserscriptEditScreen(it) }
        com.qingfeng.browser.core.Router.register("source") { SourceViewerScreen(it) }
        com.qingfeng.browser.core.Router.register("reader_view") { ReaderViewScreen(it) }
        com.qingfeng.browser.core.Router.register("qr_code") { com.qingfeng.browser.features.qr.QrScreen(it) }
        com.qingfeng.browser.core.Router.register("offline_pages") { com.qingfeng.browser.features.offline.OfflinePagesScreen() }
        com.qingfeng.browser.core.Router.register("offline_reader") { com.qingfeng.browser.features.offline.OfflineReaderScreen(it) }
        com.qingfeng.browser.core.Router.register("offline_page") { com.qingfeng.browser.features.offline.OfflinePageScreen(it) }
        com.qingfeng.browser.core.Router.register("media_viewer") { com.qingfeng.browser.features.preview.RemoteMediaViewerScreen(it) }
        com.qingfeng.browser.core.Router.register("image_gallery") { com.qingfeng.browser.features.preview.ImageGalleryScreen(it) }
        com.qingfeng.browser.core.Router.register("resource_link") { com.qingfeng.browser.features.resources.ResourceLinkScreen(it) }
        com.qingfeng.browser.core.Router.register("page_resources") { com.qingfeng.browser.features.resources.PageResourcesScreen(it) }
        com.qingfeng.browser.core.Router.register("qr_scan") { com.qingfeng.browser.features.qr.QrScanScreen() }

        PageScripts.start.add { url -> UserScriptGm.injectionFor(url, "start") }
        PageScripts.end.add { url -> UserScriptGm.injectionFor(url, "end") }

        AppScope.launch {
            delay(1500)
            if (App.settings.value.mcpEnabled) McpServer.start(ctx)
            App.settings.collectLatest { s ->
                if (!s.mcpEnabled) McpServer.stop()
                else if (!McpServer.status.value.running && McpServer.status.value.message != com.qingfeng.browser.core.L("正在启动…")) McpServer.start(ctx)
            }
        }
    }

    /** 应用退出前调用：把未写入的拦截统计落盘 */
    fun flush() {
        AdBlocker.flush()
        if (Reader.state.value.tabId != null) ReaderService.finish(App.ctx)
    }
}
