package com.qingfeng.browser.core

import com.qingfeng.browser.features.shortcuts.AppShortcuts
import com.qingfeng.browser.festival.HolidayIconSync

/** 统一的语言切换入口：设置、界面文字、通知通道、桌面快捷方式与图标一次性刷新。 */
object LanguageSwitch {
    /** 启用/停用某套语言包，并同步通知通道、快捷方式与桌面图标名称。 */
    fun activatePack(id: String?) {
        Strings.activatePack(id)
        DeviceRegion.reset()
        runCatching { Notifications.init(App.ctx) }
        runCatching { AppShortcuts.refresh(App.ctx) }
        runCatching { HolidayIconSync.apply(App.ctx) }
        runCatching { com.qingfeng.browser.features.reader.ReaderService.refreshNotification() }
        runCatching { com.qingfeng.browser.features.weather.Weather.onLanguageChanged() }
    }

    fun apply(setting: String) {
        SettingsStore.update { it.copy(language = setting) }
        Strings.init()
        DeviceRegion.reset()
        runCatching { Notifications.init(App.ctx) }
        runCatching { AppShortcuts.refresh(App.ctx) }
        runCatching { HolidayIconSync.apply(App.ctx) }
        runCatching { com.qingfeng.browser.features.reader.ReaderService.refreshNotification() }
        runCatching { com.qingfeng.browser.features.weather.Weather.onLanguageChanged() }
    }
}
