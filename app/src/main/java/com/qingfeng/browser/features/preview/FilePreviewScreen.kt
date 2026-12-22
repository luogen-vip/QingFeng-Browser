package com.qingfeng.browser.features.preview

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.fileUri
import com.qingfeng.browser.core.mimeOf
import com.qingfeng.browser.core.shareFile
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.theme.colors
import java.io.File

/** 文件预览页（路由 preview，参数 path） */
@Composable
fun FilePreviewScreen(path: String) {
    BackHandler { Router.pop() }
    val ctx = LocalContext.current
    val c = colors()
    val file = remember(path) { File(path) }
    LaunchedEffect(path) {
        if (!file.isFile) {
            Toasts.show(L("文件不存在或已被移除"))
            Router.pop()
        }
    }
    var imageMenu by remember { mutableStateOf(false) }
    // 有些图片 URL 的扩展名不可靠（下载后是 .img/.bin），按文件头再识别一次，确保仍进入图片预览。
    val sniffMime = remember(path) {
        try {
            file.inputStream().use { input ->
                val buf = ByteArray(512)
                val n = input.read(buf).coerceAtLeast(0)
                com.qingfeng.browser.core.ImageDecode.mimeOf(if (n == 512) buf else buf.copyOf(n))
            }
        } catch (_: Exception) { "" }
    }
    val kind = remember(path, sniffMime) {
        if (sniffMime.startsWith("image/")) "image" else iconFor(file.name)
    }
    val shareMime = sniffMime.ifBlank { mimeOf(file.name) }
    val share = { shareFile(ctx, file, shareMime) }
    val openWith = {
        try {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(fileUri(ctx, file), shareMime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, L("打开方式")))
        } catch (_: Exception) {
            Toasts.show(L("没有可打开此文件的应用"))
        }
    }
    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.bg.copy(alpha = 0.90f), c.bg2.copy(alpha = 0.80f))))) {
        ActionBar(file.name, { Router.pop() }) {
            QIconButton("share", share)
            QIconButton("open_in_new", openWith)
        }
        Box(Modifier.fillMaxSize()) {
            when (kind) {
                "image" -> ImagePreview(path) { imageMenu = true }
                "video" -> MediaPreview(path, true)
                "music" -> MediaPreview(path, false)
                "html" -> HtmlPreview(path)
                "file_text" -> TextPreview(path)
                "pdf" -> PdfPreview(path)
                "apk" -> ApkPreview(path)
                else -> OtherPreview(path, share)
            }
        }
        if (imageMenu && kind == "image") {
            QDialog(onDismiss = { imageMenu = false }, title = L("图片操作")) {
                Column(Modifier.fillMaxWidth()) {
                    QButton(L("保存到下载目录"), {
                        imageMenu = false
                        val ext = file.extension.ifBlank { "jpg" }
                        val out = File(Files.root(ctx), "图片_${System.currentTimeMillis()}.$ext")
                        try {
                            file.copyTo(out, overwrite = true)
                            Toasts.show(L("已保存到下载目录") + "：" + out.name)
                        } catch (_: Exception) {
                            Toasts.show(L("保存失败"))
                        }
                    }, Modifier.fillMaxWidth(), style = BtnStyle.Primary)
                    Spacer(Modifier.height(10.dp))
                    QButton(L("分享"), { imageMenu = false; share() }, Modifier.fillMaxWidth(), style = BtnStyle.Outline)
                    Spacer(Modifier.height(10.dp))
                    QButton(L("打开方式"), { imageMenu = false; openWith() }, Modifier.fillMaxWidth(), style = BtnStyle.Outline)
                    Spacer(Modifier.height(10.dp))
                    QButton(L("取消"), { imageMenu = false }, Modifier.fillMaxWidth(), style = BtnStyle.Text)
                }
            }
        }
    }
}

private fun extOf2(name: String): String = name.substringAfterLast('.', "").lowercase()

/** 本地 HTML / MHTML 预览：用 WebView 直接渲染，生成后可立即查看。 */
@Composable
private fun HtmlPreview(path: String) {
    val ctx = LocalContext.current
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { webView?.destroy(); webView = null }
    }
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = {
            android.webkit.WebView(it).apply {
                webView = this
                settings.javaScriptEnabled = false
                settings.allowFileAccess = true
                settings.allowContentAccess = true
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                try { loadUrl(File(path).toURI().toString()) } catch (_: Exception) { }
            }
        },
    )
}
