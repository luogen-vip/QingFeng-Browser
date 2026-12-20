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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.fileUri
import com.qingfeng.browser.core.mimeOf
import com.qingfeng.browser.core.shareFile
import com.qingfeng.browser.ui.ActionBar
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
    val share = { shareFile(ctx, file, mimeOf(file.name)) }
    val openWith = {
        try {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(fileUri(ctx, file), mimeOf(file.name))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, L("打开方式")))
        } catch (_: Exception) {
            Toasts.show(L("没有可打开此文件的应用"))
        }
    }
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        ActionBar(file.name, { Router.pop() }) {
            QIconButton("share", share)
            QIconButton("open_in_new", openWith)
        }
        Box(Modifier.fillMaxSize()) {
            when (iconFor(file.name)) {
                "image" -> if (extOf2(file.name) == "svg") OtherPreview(path, share) else ImagePreview(path)
                "video" -> MediaPreview(path, true)
                "music" -> MediaPreview(path, false)
                "file_text", "html" -> TextPreview(path)
                "pdf" -> PdfPreview(path)
                "apk" -> ApkPreview(path)
                else -> OtherPreview(path, share)
            }
        }
    }
}

private fun extOf2(name: String): String = name.substringAfterLast('.', "").lowercase()
