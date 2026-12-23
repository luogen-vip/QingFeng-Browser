package com.qingfeng.browser

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.features.about.AboutModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiSmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun aboutProtocolOpensAndReturns() {
        rule.runOnUiThread { Router.clear(); Router.push("about") }
        rule.waitForIdle()
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("隐私政策"))
        rule.onNodeWithText("隐私政策").performClick()
        rule.waitForIdle()
        println("STACK=" + Router.stack.value.map { it.name })
        assertEquals("privacy", Router.stack.value.lastOrNull()?.name)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals("about", Router.stack.value.lastOrNull()?.name)
    }

    @Test fun feedbackOpensGithubTabAndClosesSubPages() {
        rule.runOnUiThread {
            Router.clear()
            Router.push("feedback")
            AboutModule.openInTab("https://github.com/luogen-vip/QingFeng-Browser/issues/new", newTab = true)
        }
        rule.waitForIdle()
        assertTrue(Router.stack.value.isEmpty())
        val tab = Tabs.current
        assertTrue(tab != null && !tab.showHome && tab.main.url.contains("github.com"))
    }

    @Test fun pageResourcesRouteOpens() {
        // 前面的测试可能留下了正在加载的 GitHub 标签；先关闭普通标签，保证这里是空态。
        rule.runOnUiThread { Tabs.closeAllNormal(); Router.clear(); Router.push("page_resources") }
        rule.waitForIdle()
        rule.onNodeWithText("页面资源").assertExists()
        rule.onNodeWithText("没有读取到页面资源，页面可能还未加载完成").assertExists()
    }

    @Test fun settingsSearchOpens() {
        rule.runOnUiThread { Router.clear(); Router.push("settings_search") }
        rule.waitForIdle()
        rule.onNodeWithText("搜索设置").assertExists()
        rule.onNodeWithText("搜索设置项，如：广告、下载、UA").assertExists()
    }
}
