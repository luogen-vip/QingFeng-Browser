package com.qingfeng.browser.features.resources

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.QIconButton

/** 页面资源里的链接：在覆盖页里真正打开网页，返回时回到页面资源，而不是直接掉回浏览器首页。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ResourceLinkScreen(args: Map<String, String>) {
    val url = args["url"].orEmpty()
    val initial = args["title"].orEmpty().ifBlank { url }
    var title by remember { mutableStateOf(initial) }
    BackHandler { Router.pop() }
    if (url.isBlank()) {
        ActionBar(L("网页链接"), { Router.pop() })
        return
    }
    var web by remember { mutableStateOf<WebView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            try { web?.destroy() } catch (_: Exception) { }
            web = null
        }
    }
    LaunchedEffect(Unit) {
        web?.let {
            it.settings.javaScriptEnabled = true
            it.settings.domStorageEnabled = true
            it.settings.loadsImagesAutomatically = true
            it.settings.userAgentString = Http.ua()
            CookieManager.getInstance().setAcceptCookie(true)
            it.loadUrl(url)
        }
    }
    Column(Modifier.fillMaxSize()) {
        ActionBar(title, { Router.pop() }) {
            QIconButton("copy", { copyToClipboard(App.ctx, url); com.qingfeng.browser.core.Toasts.show(L("已复制链接")) })
            QIconButton("share", { shareText(App.ctx, url) })
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    web = this
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            view?.title?.takeIf { it.isNotBlank() }?.let { title = it }
                        }
                    }
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.userAgentString = Http.ua()
                    CookieManager.getInstance().setAcceptCookie(true)
                    loadUrl(url)
                }
            },
        )
    }
}
