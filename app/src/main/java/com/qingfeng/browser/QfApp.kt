package com.qingfeng.browser

import android.app.Application
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Notifications

class QfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        App.init(this)
        // 先注册所有译文并读取当前语言，再创建通知通道，避免英文界面出现中文通道名。
        FeatureInit.run(this)
        Notifications.init(this)
    }
}
