package com.qingfeng.browser.features.settings

import android.content.Context
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Strings
import com.qingfeng.browser.features.passwords.PasswordAutofill
import com.qingfeng.browser.features.passwords.PasswordStore
import com.qingfeng.browser.features.passwords.PasswordsScreen
import com.qingfeng.browser.features.permissions.ClearDataScreen
import com.qingfeng.browser.features.permissions.ClearDetailScreen
import com.qingfeng.browser.features.permissions.SitePermDetailScreen
import com.qingfeng.browser.features.permissions.SitePermissionsScreen
import com.qingfeng.browser.i18n.enPasswords
import com.qingfeng.browser.i18n.enSettings
import com.qingfeng.browser.ui.Icons

/** 设置 / 密码 / 网站权限模块：注册二级页面并初始化自动填充 */
object SettingsModule {
    fun init(ctx: Context) {
        Icons.extra["idcard"] = "M3 5h18v14H3z M7 9h4v4H7z M13 9h4 M13 12h4 M7 15.5h10"
        Icons.extra["layers"] = "M12 3 L21 7.5 L12 12 L3 7.5 Z M3 12 L12 16.5 L21 12 M3 16.5 L12 21 L21 16.5"
        Strings.register(enSettings)
        Strings.register(enPasswords)

        Router.register("settings") { SettingsScreen() }
        Router.register("language_packs") { LanguagePacksScreen() }
        Router.register("language_pack_detail") { LanguagePackDetailScreen(it) }
        Router.register("search_engines") { SearchEnginesScreen() }
        Router.register("search_engine_edit") { SearchEngineEditScreen(it) }
        Router.register("toolbar_edit") { ToolbarEditScreen() }
        Router.register("ua_presets") { UaPresetsScreen() }
        Router.register("settings_search") { SettingsSearchScreen() }
        Router.register("web_notifications") { com.qingfeng.browser.features.notifications.WebNotificationsScreen() }
        Router.register("fonts") { FontsScreen() }
        Router.register("clear_data") { ClearDataScreen() }
        Router.register("clear_detail") { ClearDetailScreen(it) }
        Router.register("site_permissions") { SitePermissionsScreen() }
        Router.register("site_perm_detail") { SitePermDetailScreen(it) }
        Router.register("passwords") { PasswordsScreen() }
        Router.register("proxy_settings") { ProxyScreen() }

        PasswordStore.warmUp()
        PasswordAutofill.init()
    }
}
