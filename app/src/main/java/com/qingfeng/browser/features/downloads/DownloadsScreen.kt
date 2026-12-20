package com.qingfeng.browser.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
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
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.theme.colors

/** 下载管理页（路由 downloads） */
@Composable
fun DownloadsScreen() {
    BackHandler { Router.pop() }
    val tasks by Downloads.tasks.collectAsState()
    val speeds by Downloads.speeds.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var clearAsk by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<DownloadTask?>(null) }
    var renameFor by remember { mutableStateOf<DownloadTask?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val visible = tasks.filterNot { Downloads.isConfirming(it.id) }
    val active = visible.filter { it.status != DownloadTask.STATUS_DONE && it.status != DownloadTask.STATUS_FAILED }
        .sortedWith(compareBy<DownloadTask> { it.status != DownloadTask.STATUS_RUNNING }.thenBy { it.createTime })
    val done = visible.filter { it.status == DownloadTask.STATUS_DONE }
    val failed = visible.filter { it.status == DownloadTask.STATUS_FAILED }
    val waitingCount = active.count { it.status == DownloadTask.STATUS_WAITING }
    val list = when (tab) { 1 -> done; 2 -> failed; else -> active }
    val c = colors()

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        ActionBar(L("下载管理"), { Router.pop() }) {
            QIconButton("trash", { clearAsk = true }, tint = c.icon)
        }
        Segmented(
            listOf(L("正在下载"), L("已完成"), L("已失败")), tab, { tab = it },
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
        if (list.isEmpty() && !(tab == 0 && waitingCount > 0)) {
            EmptyView(
                when (tab) { 1 -> L("还没有下载完成的文件"); 2 -> L("没有下载失败的任务"); else -> L("暂无下载任务") },
                icon = if (tab == 1) "download_done" else "download",
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list, key = { it.id }) { t ->
                DownloadRow(t, speeds[t.id] ?: 0L,
                    onClick = { if (t.done) Downloads.openDownloadedFile(ctx, t.id) else if (t.status == DownloadTask.STATUS_PAUSED || t.status == DownloadTask.STATUS_FAILED) Downloads.resume(t.id) },
                    onLongPress = { menuFor = t },
                    onPause = { Downloads.pause(t.id) },
                    onResume = { Downloads.resume(t.id) },
                    onCancel = { Downloads.cancel(t.id, false) },
                    install = { Downloads.installApkFile(ctx, t.id) },
                )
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
    val m = menuFor
    if (m != null) {
        ListMenu(
            listOf(
                MenuEntry("open_in_new", L("打开"), { Downloads.openDownloadedFile(ctx, m.id) }, show = m.done),
                MenuEntry("apk", L("安装"), { Downloads.installApkFile(ctx, m.id) }, show = m.done && m.apk),
                MenuEntry("share", L("分享"), { Downloads.shareTask(ctx, m.id) }, show = m.done),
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
    val pct = if (t.totalBytes > 0) (t.receivedBytes * 100f / t.totalBytes) else 0f
    val line2: String
    var lineColor = c.sub
    when (t.status) {
        DownloadTask.STATUS_RUNNING -> {
            val sizePart = if (t.totalBytes > 0) "${fmtSize(t.receivedBytes)} / ${fmtSize(t.totalBytes)}" else fmtSize(t.receivedBytes)
            val sp = if (speed > 0) "${fmtSize(speed)}/s" else L("连接中")
            val eta = if (speed > 0 && t.totalBytes > 0) "  ·  " + L("剩余 %s").format(fmtEta((t.totalBytes - t.receivedBytes) / speed)) else ""
            line2 = "$sizePart  ·  $sp$eta"
        }
        DownloadTask.STATUS_WAITING -> line2 = L("等待中")
        DownloadTask.STATUS_PAUSED -> line2 = t.error.ifEmpty { L("已暂停") }
        DownloadTask.STATUS_DONE -> line2 = fmtSize(t.totalBytes) + "  ·  " + fmtTime(t.finishTime)
        else -> { line2 = t.error.ifEmpty { L("下载失败") }; lineColor = c.danger }
    }
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxWidth()
            .background(c.card, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .pointerInput(t.id) { detectTapGestures(onTap = { onClick() }, onLongPress = { onLongPress() }) }
            .padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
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
