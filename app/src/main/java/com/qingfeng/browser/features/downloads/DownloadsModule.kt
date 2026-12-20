package com.qingfeng.browser.features.downloads

import android.content.Context
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Strings
import com.qingfeng.browser.features.preview.FilePreviewScreen
import com.qingfeng.browser.i18n.enDownloads

/** 下载与预览模块入口 */
object DownloadsModule {
    fun init(ctx: Context) {
        Strings.register(enDownloads)
        Downloads.init(ctx)
        Router.register("downloads") { DownloadsScreen() }
        Router.register("preview") { args -> FilePreviewScreen(args["path"] ?: return@register) }
    }
}
