package com.qingfeng.browser.features.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.theme.colors

/**
 * 二级页面通用骨架：顶部标题栏 + 可滚动列表。
 * 系统返回键与标题栏返回按钮走同一个 [onBack]，默认 Router.pop()。
 */
@Composable
fun ModulePage(
    title: String,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = { Router.pop() },
    underBar: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = { },
    bottomBar: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    BackHandler(enabled = true) { onBack() }
    Column(modifier.fillMaxSize().background(colors().bg.copy(alpha = 0.86f))) {
        ActionBar(title, onBack = onBack, actions = actions)
        if (underBar != null) underBar()
        LazyColumn(Modifier.weight(1f).fillMaxSize(), content = content)
        if (bottomBar != null) {
            androidx.compose.foundation.layout.Box(Modifier.background(colors().bar)) { bottomBar() }
        }
    }
}

/** 列表项之间的小间距 */
@Composable
fun PageGap(h: Int = 8) {
    Spacer(Modifier.height(h.dp))
}
