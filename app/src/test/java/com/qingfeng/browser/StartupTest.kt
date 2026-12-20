package com.qingfeng.browser

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StartupTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeScreenStartsAndStaysAlive() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(3000)
        Thread.sleep(2500)
        rule.waitForIdle()
        println("STILL_ALIVE")
        println("mobileDialog=" + MainActivity.mobileDialog.value + " updatePrompt=" + (com.qingfeng.browser.features.update.UpdateChecker.pendingPrompt.value != null))
        for (t in listOf("正在使用移动数据", "知道了", "发现新版本", "下载更新", "稍后再说", "青枫浏览器", "搜索或输入网址", "快捷网站", "百度", "GitHub", "天猫", "添加")) {
            val n = rule.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().size
            println("TEXT[$t]=$n")
        }
    }
}
