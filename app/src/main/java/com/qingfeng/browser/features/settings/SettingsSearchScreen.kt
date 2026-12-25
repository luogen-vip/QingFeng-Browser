package com.qingfeng.browser.features.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.browser.Engine
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.theme.colors

private data class SearchEntry(
    val title: String,
    val group: String,
    val keywords: String = "",
    val state: String = "",
    val run: () -> Unit,
)

/**
 * 设置搜索：把所有现有设置整理成可搜索条目。
 * 新增设置时在 entries() 中补一条即可；搜索按标题、分组、关键词、当前状态匹配。
 */
@Composable
fun SettingsSearchScreen() {
    BackHandler { Router.pop() }
    val s by SettingsStore.settings.collectAsState()
    var q by remember { mutableStateOf("") }
    val c = colors()
    fun upd(block: (com.qingfeng.browser.core.Settings) -> com.qingfeng.browser.core.Settings) {
        SettingsStore.update(block)
        Engine.applyRuntimeSettings()
    }
    val entries = buildList {
        fun open(title: String, group: String, route: String, kw: String = "", state: String = "") =
            add(SearchEntry(title, group, kw, state) { Router.push(route) })
        // 设置本身已经在返回栈里，直接 pop 回去，避免在搜索页上面再叠一层“设置”。
        fun backToSettings(title: String, group: String, kw: String = "") =
            add(SearchEntry(title, group, kw, "") { Router.pop() })
        fun toggle(
            title: String, group: String, on: Boolean, kw: String = "",
            run: () -> Unit,
        ) = add(SearchEntry(title, group, kw, if (on) L("已开启") else L("已关闭")) { run(); Toasts.show(L("已保存")) })

        // 搜索与浏览
        open(L("搜索引擎"), L("搜索与浏览"), "search_engines", "百度 必应 Google 搜索")
        toggle(L("搜索建议"), L("搜索与浏览"), s.searchSuggest, "联想 补全") { upd { it.copy(searchSuggest = !s.searchSuggest) } }
        toggle(L("允许网页缩放"), L("搜索与浏览"), s.forceZoom, "双指 缩放") { upd { it.copy(forceZoom = !s.forceZoom) } }
        toggle(L("启用 JavaScript"), L("搜索与浏览"), s.javaScript, "脚本 js") { upd { it.copy(javaScript = !s.javaScript) } }
        toggle(L("加载图片"), L("搜索与浏览"), s.loadImages, "省流量 图片") { upd { it.copy(loadImages = !s.loadImages) } }
        toggle(L("下拉刷新"), L("搜索与浏览"), s.pullToRefresh, "刷新") { upd { it.copy(pullToRefresh = !s.pullToRefresh) } }
        open(L("高级 UA 预设"), L("搜索与浏览"), "ua_presets", "浏览器标识 User-Agent 电脑 手机")
        toggle(L("网页深色模式"), L("搜索与浏览"), s.webDarkMode, "夜间 深色") { upd { it.copy(webDarkMode = !s.webDarkMode) } }
        open(L("网页字体"), L("外观"), "fonts", "字体 字号")
        backToSettings(L("弹窗样式"), L("外观"), "弹窗 直角 圆角 原生 玻璃")
        open(L("工具栏自定义"), L("外观"), "toolbar_edit", "工具栏 按钮 图标")

        // 隐私与安全
        toggle(L("广告拦截"), L("隐私与安全"), s.blockAds, "去广告 拦截") { upd { it.copy(blockAds = !s.blockAds) } }
        toggle(L("恶意网站拦截"), L("隐私与安全"), s.blockMalware, "安全 风险 钓鱼") { upd { it.copy(blockMalware = !s.blockMalware) } }
        toggle(L("允许第三方 Cookie"), L("隐私与安全"), s.thirdPartyCookies, "Cookie 跟踪") { upd { it.copy(thirdPartyCookies = !s.thirdPartyCookies) } }
        toggle(L("打开外部应用前询问"), L("隐私与安全"), s.openExternalConfirm, "外部 App 确认") { upd { it.copy(openExternalConfirm = !s.openExternalConfirm) } }
        toggle(L("自动填充密码"), L("隐私与安全"), s.autoFillPasswords, "密码 填充") { upd { it.copy(autoFillPasswords = !s.autoFillPasswords) } }
        open(L("网站权限"), L("隐私与安全"), "site_permissions", "摄像头 麦克风 定位 通知 权限")
        open(L("密码管理"), L("隐私与安全"), "passwords", "密码 自动填充")
        open(L("清除浏览数据"), L("隐私与安全"), "clear_data", "缓存 Cookie 历史 清理")

        // 下载
        open(L("下载管理"), L("下载"), "downloads", "下载 文件")
        backToSettings(L("下载设置"), L("下载"), "下载 路径 外部下载器")
        toggle(L("下载前询问保存位置"), L("下载"), s.askDownloadLocation, "保存 路径") { upd { it.copy(askDownloadLocation = !s.askDownloadLocation) } }
        backToSettings(L("下载目录"), L("下载"), "下载 保存 位置")

        // 标签与数据
        backToSettings(L("启动时打开"), L("标签页"), "启动 恢复 首页")
        backToSettings(L("退出时保留标签"), L("标签页"), "退出 标签")
        open(L("书签"), L("数据"), "bookmarks", "收藏")
        open(L("历史记录"), L("数据"), "history", "历史")
        open(L("备份与恢复"), L("数据"), "backup", "备份 恢复 导入 导出")

        // 内容与订阅
        open(L("RSS 订阅"), L("内容"), "rss", "RSS 订阅 阅读")
        open(L("用户脚本"), L("内容"), "userscripts", "脚本 油猴 Tampermonkey")

        // 关于与更新
        open(L("检查更新"), L("关于"), "update", "更新 版本 升级")
        open(L("关于青枫浏览器"), L("关于"), "about", "关于 版本 协议 开源")
        open(L("隐私政策"), L("关于"), "privacy", "隐私 协议")
        open(L("用户协议"), L("关于"), "terms", "协议 条款")
        open(L("开源许可"), L("关于"), "licenses", "开源 许可 版权")
        open(L("意见反馈"), L("关于"), "feedback", "反馈 问题 建议")
    }
    val key = q.trim().lowercase()
    val result = if (key.isEmpty()) entries else entries.filter {
        it.title.lowercase().contains(key) || it.group.lowercase().contains(key) ||
            it.keywords.lowercase().contains(key) || it.state.lowercase().contains(key)
    }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L("搜索设置"), { Router.pop() })
        QTextField(
            q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = L("搜索设置项，如：广告、下载、UA"), leadingIcon = "search", singleLine = true,
        )
        if (result.isEmpty()) {
            QText(L("没有找到相关设置"), color = c.sub, fontSize = 14.sp,
                modifier = Modifier.padding(24.dp))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(result) { e ->
                    SettingRow(
                        title = e.title,
                        summary = e.group + if (e.state.isNotEmpty()) " · " + e.state else "",
                        onClick = e.run,
                        trailing = {
                            QText(if (e.state.isNotEmpty()) e.state else "", color = c.sub, fontSize = 12.sp)
                        },
                    )
                    Divider()
                }
            }
        }
    }
}
