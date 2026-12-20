package com.qingfeng.browser.features.bookmarks

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 书签 HTML 文件的导入 / 导出入口（文件选择器由系统提供） */
class BookmarkTransfer internal constructor(
    val importFromFile: () -> Unit,
    val exportToFile: () -> Unit,
)

@Composable
fun rememberBookmarkTransfer(): BookmarkTransfer {
    val scope = rememberCoroutineScope()

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val r = withContext(Dispatchers.IO) {
                    try {
                        val text = BookmarkFiles.read(uri)
                        if (!text.contains("<DL", ignoreCase = true) && !text.contains("<A ", ignoreCase = true)) null
                        else BookmarkHtml.import(text)
                    } catch (_: Exception) {
                        null
                    }
                }
                if (r == null) Toasts.show(L("无法读取这个文件，请选择书签 HTML 文件"))
                else Toasts.show(
                    String.format(L("导入完成：新增 %d 个文件夹、%d 条书签，跳过 %d 条重复项"), r.folders, r.links, r.skipped),
                )
            }
        }
    }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        BookmarkFiles.write(uri, BookmarkHtml.export())
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                Toasts.show(if (ok) L("书签已导出") else L("导出失败，请换个位置重试"))
            }
        }
    }

    return remember {
        BookmarkTransfer(
            importFromFile = { importer.launch(arrayOf("*/*")) },
            exportToFile = { exporter.launch("bookmarks_${BookmarkFiles.dateStamp()}.html") },
        )
    }
}
