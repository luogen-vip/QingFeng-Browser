package com.qingfeng.browser.features.preview

import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.fmtSize
import com.qingfeng.browser.core.mimeOf
import com.qingfeng.browser.core.openFileWith
import com.qingfeng.browser.features.downloads.Downloads
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun iconBitmap(d: Drawable): android.graphics.Bitmap {
    val w = if (d.intrinsicWidth > 0) d.intrinsicWidth else 96
    val h = if (d.intrinsicHeight > 0) d.intrinsicHeight else 96
    val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b)
    d.setBounds(0, 0, w, h)
    d.draw(c)
    return b
}

private data class ApkInfo(val label: String, val version: String, val pkg: String, val perms: Int, val icon: android.graphics.Bitmap?)

/** APK 预览：应用图标、名称、版本、权限数量与安装按钮 */
@Composable
fun ApkPreview(path: String) {
    val ctx = LocalContext.current
    var info by remember(path) { mutableStateOf<ApkInfo?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(path) {
        val r = withContext(Dispatchers.IO) {
            try {
                val pm = ctx.packageManager
                val pi = pm.getPackageArchiveInfo(path, PackageManager.GET_ACTIVITIES or PackageManager.GET_PERMISSIONS)
                    ?: return@withContext null
                val ai = pi.applicationInfo ?: return@withContext null
                ai.sourceDir = path
                ai.publicSourceDir = path
                val icon = try { ai.loadIcon(pm)?.let { iconBitmap(it) } } catch (_: Exception) { null }
                ApkInfo(
                    try { ai.loadLabel(pm).toString() } catch (_: Exception) { File(path).name },
                    pi.versionName ?: "", pi.packageName, pi.requestedPermissions?.size ?: 0, icon,
                )
            } catch (_: Exception) {
                null
            }
        }
        if (r == null) failed = true else info = r
    }
    val c = colors()
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(48.dp))
        val i = info
        if (i?.icon != null) {
            Image(i.icon.asImageBitmap(), null, Modifier.size(88.dp).clip(RoundedCornerShape(20.dp)))
        } else {
            FileThumb(path, File(path).name, 88.dp)
        }
        Spacer(Modifier.height(16.dp))
        QText(i?.label ?: File(path).name, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        if (i != null) {
            QText(L("版本 %s").format(i.version), color = c.sub, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            QText(L("大小 %s").format(fmtSize(File(path).length())), color = c.sub, fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
            Card(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                InfoLine(L("包名"), i.pkg)
                Divider()
                InfoLine(L("申请权限"), L("%d 项").format(i.perms))
            }
            Spacer(Modifier.height(28.dp))
            QButton(L("安装"), { Downloads.installApkPath(path) }, Modifier.fillMaxWidth(), style = BtnStyle.Primary, icon = "apk")
        } else if (failed) {
            Spacer(Modifier.height(28.dp))
            QButton(L("安装"), { Downloads.installApkPath(path) }, Modifier.fillMaxWidth(), style = BtnStyle.Primary, icon = "apk")
        }
    }
}

@Composable
private fun InfoLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        QText(k, color = colors().sub, fontSize = 14.sp, modifier = Modifier.width(88.dp))
        QText(v, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

/** 无法在应用内渲染的文件：显示基本信息，可用其他应用打开或分享 */
@Composable
fun OtherPreview(path: String, onShare: () -> Unit) {
    val ctx = LocalContext.current
    val c = colors()
    val file = File(path)
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        FileThumb(path, file.name, 84.dp)
        Spacer(Modifier.height(16.dp))
        QText(file.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 3)
        Spacer(Modifier.height(6.dp))
        QText("${fmtSize(file.length())}  ·  ${mimeOf(file.name)}", color = c.sub, fontSize = 13.sp)
        Spacer(Modifier.height(32.dp))
        QButton(L("用其他应用打开"), { openFileWith(ctx, file, mimeOf(file.name)) }, Modifier.fillMaxWidth(), style = BtnStyle.Primary, icon = "open_in_new")
        Spacer(Modifier.height(10.dp))
        QButton(L("分享"), onShare, Modifier.fillMaxWidth())
    }
}
