package com.qingfeng.browser.core

import android.app.Application
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 应用全局入口。持有的对象在 [init] 中按顺序初始化。
 */
object App {
    lateinit var ctx: Context
        private set
    val settings get() = SettingsStore.settings
    val db by lazy { Db(ctx) }

    /** 当前 Activity 是否在前台 */
    val foreground = MutableStateFlow(false)

    fun init(application: Application) {
        ctx = application.applicationContext
        SettingsStore.init(ctx)
        DeviceRegion.init(ctx)
    }
}
