package com.qingfeng.browser

import android.app.Application
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Notifications

class QfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        App.init(this)
        Notifications.init(this)
        FeatureInit.run(this)
    }
}
