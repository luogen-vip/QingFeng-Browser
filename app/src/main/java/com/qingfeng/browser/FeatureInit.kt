package com.qingfeng.browser

import android.content.Context
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.Strings

/** 各功能模块的初始化入口 */
object FeatureInit {
    fun run(ctx: Context) {
        SettingsModuleBridge.init(ctx)
    }
}

object SettingsModuleBridge {
    fun init(ctx: Context) {
        com.qingfeng.browser.features.settings.SettingsModule.init(ctx)
        com.qingfeng.browser.features.downloads.DownloadsModule.init(ctx)
        com.qingfeng.browser.features.bookmarks.BookmarksModule.init(ctx)
        com.qingfeng.browser.features.history.HistoryModule.init(ctx)
        com.qingfeng.browser.features.backup.BackupModule.init(ctx)
        com.qingfeng.browser.features.profile.ProfileModule.init(ctx)
        com.qingfeng.browser.features.about.AboutModule.init(ctx)
        com.qingfeng.browser.features.WebToolsModule.init(ctx)
        com.qingfeng.browser.features.packer.PackerModule.init(ctx)
        Strings.register(com.qingfeng.browser.i18n.qfSourceStrings)
        Strings.register(com.qingfeng.browser.core.RegionPresets.siteTitles)
        Strings.register(com.qingfeng.browser.i18n.enCore)
        Strings.register(com.qingfeng.browser.i18n.enBookmarks)
        Strings.register(com.qingfeng.browser.i18n.enWebTools)
        Strings.register(com.qingfeng.browser.i18n.enDownloads)
        Strings.register(com.qingfeng.browser.i18n.enSettings)
        Strings.register(com.qingfeng.browser.i18n.enPasswords)
        Strings.register(com.qingfeng.browser.i18n.enAbout)
        Strings.register(com.qingfeng.browser.i18n.enExtra)
        Strings.register(com.qingfeng.browser.i18n.enFestival)
        Strings.register(com.qingfeng.browser.i18n.enResources)
        Strings.register(com.qingfeng.browser.i18n.enQr)
        Strings.register(com.qingfeng.browser.i18n.enLanguagePack)
        Strings.init()
        Tabs.init(ctx)
    }
}
