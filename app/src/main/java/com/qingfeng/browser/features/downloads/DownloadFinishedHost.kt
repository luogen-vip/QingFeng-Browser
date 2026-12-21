package com.qingfeng.browser.features.downloads

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.fmtSize
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import com.qingfeng.browser.ui.tap

/**
 * 下载完成后的应用内提示。即使关闭了系统通知权限，用户也能立即安装 APK 或打开其他文件。
 */
@Composable
fun DownloadFinishedHost() {
    val id by Downloads.finished.collectAsState()
    val tasks by Downloads.tasks.collectAsState()
    val task = id?.let { tid -> tasks.firstOrNull { it.id == tid } } ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    QDialog(
        onDismiss = { Downloads.clearFinishedEvent() },
        title = L("下载完成"),
        buttons = {
            QButton(L("关闭"), { Downloads.clearFinishedEvent() }, Modifier.weight(1f), style = BtnStyle.Outline, fontSize = 14.sp)
            if (task.apk) {
                QButton(L("立即安装"), {
                    Downloads.clearFinishedEvent()
                    Downloads.installApkFile(ctx, task.id)
                }, Modifier.weight(1f), style = BtnStyle.Primary, fontSize = 14.sp)
            } else {
                QButton(L("打开"), {
                    Downloads.clearFinishedEvent()
                    Downloads.openDownloadedFile(ctx, task.id)
                }, Modifier.weight(1f), style = BtnStyle.Primary, fontSize = 14.sp)
            }
        },
    ) {
        QText(task.fileName, fontSize = 14.sp, color = colors().text)
        Spacer(Modifier.height(6.dp))
        QText(fmtSize(task.totalBytes), fontSize = 12.sp, color = colors().sub)
        Spacer(Modifier.height(8.dp))
        QText(L("文件已保存到下载目录，可以立即打开或稍后在下载管理中查看。"), fontSize = 12.sp, color = colors().sub)
        if (!task.apk) {
            Spacer(Modifier.height(10.dp))
            QText(
                L("分享"), fontSize = 13.sp, color = colors().primary,
                modifier = Modifier.fillMaxWidth().tap { Downloads.clearFinishedEvent(); Downloads.shareTask(ctx, task.id) },
            )
        }
    }
}
