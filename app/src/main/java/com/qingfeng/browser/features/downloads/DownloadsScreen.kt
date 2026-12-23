package com.qingfeng.browser.features.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.fmtSize
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.features.preview.FileThumb
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.InputDialog
import com.qingfeng.browser.ui.ListMenu
import com.qingfeng.browser.ui.MenuEntry
import com.qingfeng.browser.ui.ProgressLine
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.glassSurface
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CATEGORIES = listOf(
    "all" to "全部文件",
    "apk" to "安装包",
    "image" to "图片",
    "video" to "视频",
    "audio" to "音频",
    "doc" to "文档",
    "archive" to "压缩包",
    "other" to "其他",
)

private val IMAGE_EXT = setOf("jpg", "jpeg", "jpe", "jfif", "png", "apng", "gif", "webp", "heic", "heif", "bmp", "avif", "svg", "svgz", "ico", "cur", "tif", "tiff")
private val VIDEO_EXT = setOf("mp4", "mkv", "m4v", "avi", "mov", "wmv", "flv", "webm", "3gp", "3g2", "ts", "m2ts", "mts", "mpg", "mpeg", "ogv", "rmvb", "rm", "vob", "asf", "f4v")
private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "m4b", "aac", "ogg", "oga", "wav", "wma", "amr", "aiff", "aif", "opus", "ape", "wv", "mid", "midi", "caf", "mka")
private val DOC_EXT = setOf("pdf", "doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "txt", "md", "html", "htm", "mhtml", "mht", "csv", "json", "xml", "epub")
private val ARCHIVE_EXT = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "zst", "tgz", "cab", "lz", "lzma", "apks", "xapk", "apkm")

private fun fileCategory(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        ext in setOf("apk", "xapk", "apks", "apkm") -> "apk"
        ext in IMAGE_EXT -> "image"
        ext in VIDEO_EXT -> "video"
        ext in AUDIO_EXT -> "audio"
        ext in DOC_EXT -> "doc"
        ext in ARCHIVE_EXT -> "archive"
        else -> "other"
    }
}

private fun dateKey(time: Long): String =
    if (time <= 0) L("更早") else SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(time))

/** 下载管理页（路由 downloads） */
@Composable
fun DownloadsScreen() {
    BackHandler { Router.pop() }
    val tasks by Downloads.tasks.collectAsState()
    val speeds by Downloads.speeds.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("all") }
    var clearAsk by remember { mutableStateOf(false) }
    var newAsk by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<DownloadTask?>(null) }
    var renameFor by remember { mutableStateOf<DownloadTask?>(null) }
    val ctx = LocalContext.current
    val visible = tasks.filterNot { Downloads.isConfirming(it.id) }
    val active = visible.filter { it.status != DownloadTask.STATUS_DONE && it.status != DownloadTask.STATUS_FAILED }
        .sortedWith(compareBy<DownloadTask> { it.status != DownloadTask.STATUS_RUNNING }.thenBy { it.createTime })
    val done = visible.filter { it.status == DownloadTask.STATUS_DONE }
    val failed = visible.filter { it.status == DownloadTask.STATUS_FAILED }
    val waitingCount = active.count { it.status == DownloadTask.STATUS_WAITING }
    val base = when (tab) { 1 -> done; 2 -> failed; else -> active }
    val filtered = base.filter { t ->
        (category == "all" || fileCategory(t.fileName) == category) &&
            (query.isBlank() || t.fileName.contains(query, true) || t.url.contains(query, true))
    }
    val groups = filtered.groupBy { dateKey(if (it.finishTime > 0) it.finishTime else it.createTime) }
        .toSortedMap(compareByDescending { it })
    val c = colors()

    Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(c.bg, c.bg2)))) {
        ActionBar(L("下载管理"), { Router.pop() }) {
            QIconButton("plus", { newAsk = true }, tint = c.icon)
            QIconButton("trash", { clearAsk = true }, tint = c.icon)
        }
        QTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            placeholder = L("搜索文件名或链接"), leadingIcon = "search", singleLine = true,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CATEGORIES.forEach { (key, label) ->
                com.qingfeng.browser.ui.QChip(L(label), category == key, { category = key })
            }
        }
        Segmented(
            listOf(
                L("正在下载 %d").format(active.size),
                L("已完成 %d").format(done.size),
                L("已失败 %d").format(failed.size),
            ),
            tab, { tab = it },
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
        if (filtered.isEmpty() && !(tab == 0 && waitingCount > 0)) {
            EmptyView(
                when {
                    query.isNotBlank() -> L("没有找到匹配的下载")
                    category != "all" -> L("这个分类下还没有文件")
                    tab == 1 -> L("还没有下载完成的文件")
                    tab == 2 -> L("没有下载失败的任务")
                    else -> L("暂无下载任务")
                },
                icon = if (tab == 1) "download_done" else "download",
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            groups.forEach { (day, list) ->
                item(key = "header-$day") {
                    QText(
                        if (day == dateKey(System.currentTimeMillis())) L("今天") else day,
                        color = c.sub, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
                    )
                }
                items(list, key = { it.id }) { t ->
                    DownloadRow(
                        t, speeds[t.id] ?: 0L,
                        onClick = {
                            if (t.done) Downloads.openDownloadedFile(ctx, t.id)
                            else if (t.status == DownloadTask.STATUS_PAUSED || t.status == DownloadTask.STATUS_FAILED) Downloads.resume(t.id)
                        },
                        onLongPress = { menuFor = t },
                        onPause = { Downloads.pause(t.id) },
                        onResume = { Downloads.resume(t.id) },
                        onCancel = { Downloads.cancel(t.id, false) },
                        install = { Downloads.installApkFile(ctx, t.id) },
                    )
                }
            }
            if (tab == 0 && waitingCount > 0) {
                item(key = "waiting") {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QText(L("等待中 %d").format(waitingCount), color = c.sub, fontSize = 13.sp)
                    }
                }
            }
        }
    }

    if (clearAsk) {
        ConfirmDialog(
            title = L("删除全部记录"), message = L("将清空全部已结束的下载记录，已下载的文件不会被删除。"),
            onConfirm = { clearAsk = false; Downloads.clearFinishedRecords() }, onDismiss = { clearAsk = false },
            confirmText = L("删除"), danger = true,
        )
    }
    if (newAsk) {
        NewDownloadDialog(onDismiss = { newAsk = false })
    }
    val m = menuFor
    if (m != null) {
        ListMenu(
            listOf(
                MenuEntry("open_in_new", L("打开"), { Downloads.openDownloadedFile(ctx, m.id) }, show = m.done),
                MenuEntry("apk", L("安装"), { Downloads.installApkFile(ctx, m.id) }, show = m.done && m.apk),
                MenuEntry("open_in_new", L("用其他应用打开"), { Downloads.openWithTask(ctx, m.id) }, show = m.done),
                MenuEntry("share", L("分享"), { Downloads.shareTask(ctx, m.id) }, show = m.done),
                MenuEntry("copy", L("复制链接"), { copyToClipboard(ctx, m.url) }),
                MenuEntry("resume", L("重新下载"), { Downloads.restart(m.id) }, show = m.done || m.status == DownloadTask.STATUS_FAILED || m.status == DownloadTask.STATUS_PAUSED),
                MenuEntry("resume", L("继续"), { Downloads.resume(m.id) }, show = m.status == DownloadTask.STATUS_PAUSED || m.status == DownloadTask.STATUS_FAILED),
                MenuEntry("rename", L("重命名"), { renameFor = m }),
                MenuEntry("trash", L("删除记录"), { Downloads.deleteRecord(m.id, false) }),
                MenuEntry("trash", L("删除记录和文件"), { Downloads.deleteRecord(m.id, true) }, danger = true),
            ),
            onDismiss = { menuFor = null }, title = m.fileName,
        )
    }
    val r = renameFor
    if (r != null) {
        InputDialog(
            title = L("重命名"), initial = r.fileName, placeholder = L("文件名"),
            onConfirm = { renameFor = null; Downloads.rename(r.id, it) }, onDismiss = { renameFor = null },
        )
    }
}

@Composable
private fun NewDownloadDialog(onDismiss: () -> Unit) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    QDialog(
        onDismiss = onDismiss,
        title = L("新建下载"),
        buttons = {
            QButton(L("取消"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline, fontSize = 14.sp)
            QButton(L("下载"), {
                val clean = url.trim()
                if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
                    com.qingfeng.browser.core.Toasts.show(L("请输入有效的 http/https 下载链接"))
                } else {
                    Downloads.submit(clean, null, null, null, null, suggestedName = name.trim().ifBlank { null }, skipConfirm = true)
                    onDismiss()
                }
            }, Modifier.weight(1f), style = BtnStyle.Primary, fontSize = 14.sp)
        },
    ) {
        QTextField(url, { url = it }, Modifier.fillMaxWidth(), placeholder = L("文件下载链接"), singleLine = true)
        Spacer(Modifier.height(8.dp))
        QTextField(name, { name = it }, Modifier.fillMaxWidth(), placeholder = L("文件名（可留空自动识别）"), singleLine = true)
        Spacer(Modifier.height(8.dp))
        QText(L("支持 http/https 直链；链接无效或服务器拒绝时会显示失败原因。"), fontSize = 12.sp, color = colors().sub)
    }
}

private fun isPackageFile(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("apk", "xapk", "apks", "apkm")

/** 读取 APK/XAPK/APKS/APKM 的版本号；识别不了就返回 null，不显示假信息。 */
private fun packageVersion(path: String, fileName: String): String? {
    val ctx = com.qingfeng.browser.core.App.ctx
    val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
    try {
        if (ext == "apk") {
            val info = ctx.packageManager.getPackageArchiveInfo(path, 0) ?: return null
            val name = info.versionName ?: return null
            return "v$name"
        }
        java.util.zip.ZipFile(path).use { zip ->
            for (entryName in listOf("manifest.json", "info.json", "meta.json")) {
                val e = zip.getEntry(entryName) ?: continue
                val text = zip.getInputStream(e).bufferedReader().use { it.readText().take(200_000) }
                val json = try { org.json.JSONObject(text) } catch (_: Exception) { continue }
                val v = json.optString("versionName").ifBlank { json.optString("version_name") }
                    .ifBlank { json.optString("version") }
                if (v.isNotBlank()) return if (v.startsWith("v")) v else "v$v"
            }
            val base = zip.getEntry("base.apk") ?: zip.entries().asSequence().firstOrNull { it.name.endsWith(".apk") } ?: return null
            val tmp = java.io.File(ctx.cacheDir, "ver_${java.util.UUID.randomUUID()}.apk")
            try {
                zip.getInputStream(base).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                val info = ctx.packageManager.getPackageArchiveInfo(tmp.path, 0) ?: return null
                val name = info.versionName ?: return null
                return "v$name"
            } finally { tmp.delete() }
        }
    } catch (_: Exception) { }
    return null
}

@Composable
private fun DownloadRow(
    t: DownloadTask,
    speed: Long,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    install: () -> Unit,
) {
    val c = colors()
    val pct = if (t.totalBytes > 0) (t.receivedBytes.toFloat() / t.totalBytes).coerceIn(0f, if (t.status == DownloadTask.STATUS_DONE) 1f else 0.999f) else 0f
    val version by produceState<String?>(initialValue = null, t.filePath, t.fileName, t.status) {
        value = if (t.status == DownloadTask.STATUS_DONE && isPackageFile(t.fileName)) withContext(Dispatchers.IO) {
            packageVersion(t.filePath, t.fileName)
        } else null
    }
    val line2: String
    var lineColor = c.sub
    when (t.status) {
        DownloadTask.STATUS_RUNNING -> {
            val sizePart = if (t.totalBytes > 0) "${fmtSize(t.receivedBytes)} / ${fmtSize(t.totalBytes)}" else fmtSize(t.receivedBytes)
            val sp = when {
                speed > 0 -> "${fmtSize(speed)}/s"
                // 已经有数据时不显示“连接中”，那会让正常的服务端限速看起来像反复重连。
                t.receivedBytes > 0 -> L("等待数据")
                else -> L("连接中")
            }
            val eta = if (speed > 0 && t.totalBytes > 0) "  ·  " + L("剩余 %s").format(fmtEta((t.totalBytes - t.receivedBytes) / speed)) else ""
            line2 = "$sizePart  ·  $sp$eta"
        }
        DownloadTask.STATUS_WAITING -> line2 = L("等待中")
        DownloadTask.STATUS_PAUSED -> line2 = t.error.ifEmpty { L("已暂停") }
        DownloadTask.STATUS_DONE -> line2 = fmtSize(t.totalBytes) + "  ·  " + fmtTime(t.finishTime) + (version?.let { "  ·  $it" } ?: "")
        else -> { line2 = t.error.ifEmpty { L("下载失败") }; lineColor = c.danger }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .glassSurface(c, 18.dp, if (c.isDark) 9.dp else 12.dp)
            .pointerInput(t.id) { detectTapGestures(onTap = { onClick() }, onLongPress = { onLongPress() }) }
            .padding(start = 14.dp, end = 4.dp, top = 13.dp, bottom = 13.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FileThumb(t.filePath, t.fileName, 56.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                QText(t.fileName, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                QText(line2, color = lineColor, fontSize = 12.sp, maxLines = 2)
                if (t.status == DownloadTask.STATUS_RUNNING || (t.status == DownloadTask.STATUS_PAUSED && t.totalBytes > 0 && t.receivedBytes > 0)) {
                    Spacer(Modifier.height(6.dp))
                    ProgressLine(pct)
                }
            }
            when (t.status) {
                DownloadTask.STATUS_RUNNING -> {
                    QIconButton("pause", onPause, size = 38.dp, iconSize = 20.dp)
                    QIconButton("close", onCancel, size = 38.dp, iconSize = 18.dp)
                }
                DownloadTask.STATUS_WAITING -> QIconButton("close", onCancel, size = 38.dp, iconSize = 18.dp)
                DownloadTask.STATUS_PAUSED, DownloadTask.STATUS_FAILED -> {
                    QIconButton("resume", onResume, size = 38.dp, iconSize = 20.dp, tint = c.primary)
                    QIconButton("close", onCancel, size = 38.dp, iconSize = 18.dp)
                }
                else -> if (t.apk) QIconButton("apk", { install() }, size = 38.dp, iconSize = 22.dp, tint = c.primary)
            }
        }
    }
}
