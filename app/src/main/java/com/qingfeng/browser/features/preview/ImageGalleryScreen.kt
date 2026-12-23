package com.qingfeng.browser.features.preview

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import kotlinx.coroutines.launch

/**
 * 页面资源图片画廊：左右滑切换上一张/下一张，同时保留系统返回。
 * 每张图进入时才下载，避免一次把几百张图全拉下来。
 */
@Composable
fun ImageGalleryScreen(args: Map<String, String>) {
    val urls = remember(args["urls"]) {
        args["urls"].orEmpty().split("\n").map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }
    val referer = args["referer"].orEmpty()
    if (urls.isEmpty()) {
        QText(L("没有可查看的图片"), modifier = Modifier.padding(20.dp))
        return
    }
    val start = args["index"]?.toIntOrNull()?.coerceIn(0, urls.size - 1) ?: 0
    val pager = rememberPagerState(initialPage = start, pageCount = { urls.size })
    val scope = rememberCoroutineScope()
    BackHandler { Router.pop() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), pageSpacing = 8.dp) { i ->
            GalleryPage(
                url = urls[i],
                referer = referer,
                onSwipeLeft = {
                    if (i + 1 < urls.size) scope.launch { pager.animateScrollToPage(i + 1) }
                },
                onSwipeRight = {
                    if (i - 1 >= 0) scope.launch { pager.animateScrollToPage(i - 1) }
                },
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QIconButton("close", { Router.pop() }, tint = Color.White)
            QText(
                L("%d / %d").format(pager.currentPage + 1, urls.size),
                color = Color.White,
                fontSize = 13.sp,
            )
            Box(Modifier.padding(end = 4.dp)) {
                QText(L("左右滑切换"), color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun GalleryPage(
    url: String,
    referer: String,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
) {
    var path by remember(url) { mutableStateOf<String?>(null) }
    var failed by remember(url) { mutableStateOf(false) }
    LaunchedEffect(url) {
        failed = false
        path = ImageViewer.cache(url, referer)?.first
        if (path == null) failed = true
    }
    when {
        path != null -> ImagePreview(
            path = path!!,
            onSwipeLeft = onSwipeLeft,
            onSwipeRight = onSwipeRight,
        )
        failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            QText(L("图片加载失败，可能已失效或需要登录"), color = Color.White)
        }
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            QText(L("正在加载图片…"), color = Color.White)
        }
    }
}
