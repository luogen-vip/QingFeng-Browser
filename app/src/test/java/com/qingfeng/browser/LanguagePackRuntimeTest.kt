package com.qingfeng.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.LanguagePackStore
import com.qingfeng.browser.core.Strings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 语言包启用后立即替换界面文字，未覆盖项回退英文，停用后恢复内置语言。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LanguagePackRuntimeTest {
    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        App.init(ctx as android.app.Application)
        Strings.register(mapOf("设置" to "Settings", "下载" to "Download"))
    }

    @After fun tearDown() {
        Strings.activatePack(null)
    }

    @Test fun chineseTargetPackStillOverridesChineseSource() {
        val preview = LanguagePackStore.parse(
            """{"name":"繁體","language":"zh-Hant","entries":{"设置":"設定"}}""",
            "繁體",
        )
        val pack = LanguagePackStore.create(preview)
        Strings.activatePack(pack.id)
        assertEquals("設定", L("设置"))
    }

    @Test fun activatingPackReplacesTextImmediately() {
        val preview = LanguagePackStore.parse(
            """{"name":"Français","language":"fr","entries":{"设置":"Réglages"}}""",
            "Français",
        )
        val pack = LanguagePackStore.create(preview)
        Strings.activatePack(pack.id)
        assertEquals("Réglages", L("设置"))
        // 未覆盖的条目回退到英文
        assertEquals("Download", L("下载"))
        Strings.activatePack(null)
        assertEquals("设置", L("设置"))
    }
}
