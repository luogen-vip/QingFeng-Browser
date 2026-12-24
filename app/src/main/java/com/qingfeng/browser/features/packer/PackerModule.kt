package com.qingfeng.browser.features.packer

import android.content.Context
import com.qingfeng.browser.core.Router

object PackerModule {
    fun init(ctx: Context) {
        PackStore.init(ctx)
        Router.register("app_packer") { args -> PackerWorkbenchScreen(args) }
        Router.register("app_packer_config") { args -> PackerConfigScreen(args) }
        Router.register("app_packer_advanced") { args -> PackerAdvancedScreen(args) }
    }
}
