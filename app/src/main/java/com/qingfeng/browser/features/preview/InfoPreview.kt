package com.qingfeng.browser.features.preview

import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import com.qingfeng.browser.ui.tap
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

private data class ApkPermission(val name: String, val label: String, val risky: Boolean)

/** 常见权限的中英可读名；英文界面绝不回退到系统中文本地化名称。 */
private fun readablePermission(ctx: android.content.Context, name: String): String {
    val zh = com.qingfeng.browser.core.Strings.lang.value == "zh"
    val known = mapOf(
        "android.permission.ACCESS_FINE_LOCATION" to ("精确位置" to "Precise location"),
        "android.permission.ACCESS_COARSE_LOCATION" to ("大致位置" to "Approximate location"),
        "android.permission.ACCESS_BACKGROUND_LOCATION" to ("后台位置" to "Background location"),
        "android.permission.CAMERA" to ("相机" to "Camera"),
        "android.permission.RECORD_AUDIO" to ("麦克风" to "Microphone"),
        "android.permission.MODIFY_AUDIO_SETTINGS" to ("调整音频设置" to "Modify audio settings"),
        "android.permission.POST_NOTIFICATIONS" to ("通知" to "Notifications"),
        "android.permission.READ_CONTACTS" to ("读取联系人" to "Read contacts"),
        "android.permission.WRITE_CONTACTS" to ("修改联系人" to "Modify contacts"),
        "android.permission.GET_ACCOUNTS" to ("读取账户" to "Read accounts"),
        "android.permission.READ_CALENDAR" to ("读取日历" to "Read calendar"),
        "android.permission.WRITE_CALENDAR" to ("修改日历" to "Modify calendar"),
        "android.permission.READ_SMS" to ("读取短信" to "Read SMS"),
        "android.permission.SEND_SMS" to ("发送短信" to "Send SMS"),
        "android.permission.RECEIVE_SMS" to ("接收短信" to "Receive SMS"),
        "android.permission.CALL_PHONE" to ("拨打电话" to "Make phone calls"),
        "android.permission.ANSWER_PHONE_CALLS" to ("接听电话" to "Answer phone calls"),
        "android.permission.READ_PHONE_STATE" to ("读取电话状态" to "Read phone state"),
        "android.permission.READ_PHONE_NUMBERS" to ("读取本机号码" to "Read phone numbers"),
        "android.permission.READ_EXTERNAL_STORAGE" to ("读取存储" to "Read storage"),
        "android.permission.WRITE_EXTERNAL_STORAGE" to ("写入存储" to "Write storage"),
        "android.permission.MANAGE_EXTERNAL_STORAGE" to ("管理所有文件" to "Manage all files"),
        "android.permission.REQUEST_INSTALL_PACKAGES" to ("安装应用" to "Install apps"),
        "android.permission.SYSTEM_ALERT_WINDOW" to ("悬浮窗" to "Display over other apps"),
        "android.permission.BODY_SENSORS" to ("身体传感器" to "Body sensors"),
        "android.permission.BLUETOOTH_CONNECT" to ("连接蓝牙设备" to "Connect to Bluetooth devices"),
        "android.permission.BLUETOOTH_SCAN" to ("扫描蓝牙设备" to "Scan for Bluetooth devices"),
        "android.permission.BLUETOOTH_ADVERTISE" to ("广播蓝牙" to "Advertise via Bluetooth"),
        "android.permission.NEARBY_WIFI_DEVICES" to ("附近 Wi-Fi 设备" to "Nearby Wi-Fi devices"),
        "android.permission.ACCESS_WIFI_STATE" to ("查看 Wi-Fi 状态" to "View Wi-Fi state"),
        "android.permission.CHANGE_WIFI_STATE" to ("更改 Wi-Fi 状态" to "Change Wi-Fi state"),
        "android.permission.CHANGE_NETWORK_STATE" to ("更改网络状态" to "Change network state"),
        "android.permission.READ_MEDIA_IMAGES" to ("读取图片" to "Read images"),
        "android.permission.READ_MEDIA_VIDEO" to ("读取视频" to "Read videos"),
        "android.permission.READ_MEDIA_AUDIO" to ("读取音频" to "Read audio"),
        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED" to ("读取所选图片和视频" to "Read selected images and videos"),
        "android.permission.FOREGROUND_SERVICE" to ("前台服务" to "Run foreground service"),
        "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" to ("前台媒体播放" to "Foreground media playback"),
        "android.permission.FOREGROUND_SERVICE_DATA_SYNC" to ("前台数据同步" to "Foreground data sync"),
        "android.permission.VIBRATE" to ("振动" to "Vibrate"),
        "android.permission.WAKE_LOCK" to ("保持唤醒" to "Keep awake"),
        "android.permission.INTERNET" to ("网络访问" to "Internet access"),
        "android.permission.ACCESS_NETWORK_STATE" to ("查看网络状态" to "View network state"),
        "android.permission.NFC" to ("近场通信" to "NFC"),
        "android.permission.QUERY_ALL_PACKAGES" to ("查看已安装应用" to "Query installed apps"),
        "android.permission.SCHEDULE_EXACT_ALARM" to ("设置精确闹钟" to "Schedule exact alarms"),
        "android.permission.USE_EXACT_ALARM" to ("使用精确闹钟" to "Use exact alarms"),
        "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" to ("忽略电池优化" to "Ignore battery optimizations"),
        "android.permission.PACKAGE_USAGE_STATS" to ("使用情况访问" to "Package usage stats"),
    )
    known[name]?.let { return if (zh) it.first else it.second }
    // 未收录的权限：中文界面尝试系统本地化名称，英文界面只显示权限名后缀，
    // 避免中文系统把英文界面又“翻译”回中文。
    if (zh) {
        try {
            val pi = ctx.packageManager.getPermissionInfo(name, 0)
            val label = pi.loadLabel(ctx.packageManager).toString().trim()
            if (label.isNotBlank() && label != name && !label.startsWith("android.permission.")) return label
        } catch (_: Exception) {
        }
    }
    return name.substringAfterLast('.')
}

private data class ApkInfo(
    val label: String,
    val version: String,
    val pkg: String,
    val perms: Int,
    val icon: android.graphics.Bitmap?,
    val permissionList: List<ApkPermission>,
)

/** APK 预览：应用图标、名称、版本、权限数量与安装按钮 */
@Composable
fun ApkPreview(path: String) {
    val ctx = LocalContext.current
    var info by remember(path) { mutableStateOf<ApkInfo?>(null) }
    var failed by remember { mutableStateOf(false) }
    var showPermissions by remember { mutableStateOf(false) }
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
                val permissionList = (pi.requestedPermissions ?: emptyArray()).map { name ->
                    val risky = try {
                        val flags = pm.getPermissionInfo(name, 0).protection
                        (flags and android.content.pm.PermissionInfo.PROTECTION_DANGEROUS) != 0
                    } catch (_: Exception) { false }
                    ApkPermission(name, readablePermission(ctx, name), risky)
                }.sortedByDescending { it.risky }
                ApkInfo(
                    try { ai.loadLabel(pm).toString() } catch (_: Exception) { File(path).name },
                    pi.versionName ?: "", pi.packageName, permissionList.size, icon, permissionList,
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
                InfoLine(
                    L("申请权限"), L("%d 项，点击查看详情").format(i.perms),
                    onClick = { showPermissions = true },
                )
            }
            Spacer(Modifier.height(28.dp))
            QButton(L("安装"), { Downloads.installApkPath(path) }, Modifier.fillMaxWidth(), style = BtnStyle.Primary, icon = "apk")
        } else if (failed) {
            Spacer(Modifier.height(28.dp))
            QButton(L("安装"), { Downloads.installApkPath(path) }, Modifier.fillMaxWidth(), style = BtnStyle.Primary, icon = "apk")
        }
    }

    if (showPermissions && info != null) {
        val data = info!!
        val risky = data.permissionList.count { it.risky }
        com.qingfeng.browser.ui.QDialog(
            onDismiss = { showPermissions = false },
            title = L("申请权限（%d 项）").format(data.perms),
            buttons = {
                QButton(L("关闭"), { showPermissions = false }, Modifier.fillMaxWidth(), style = BtnStyle.Outline)
            },
        ) {
            if (risky > 0) {
                QText(L("其中 %d 项为敏感权限，安装前请确认是否必要。").format(risky), color = colors().danger, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
            }
            if (data.permissionList.isEmpty()) {
                QText(L("此安装包没有声明额外权限。"), color = colors().sub, fontSize = 13.sp)
            } else {
                data.permissionList.forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            QText(p.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            if (p.label != p.name) {
                                QText(p.name, fontSize = 10.sp, color = colors().sub, maxLines = 1)
                            }
                        }
                        if (p.risky) {
                            QText(
                                L("敏感"), color = colors().danger, fontSize = 10.sp,
                                modifier = Modifier.padding(start = 8.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors().danger.copy(alpha = 0.10f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(k: String, v: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.tap { onClick() } else Modifier)
            .padding(vertical = 10.dp),
    ) {
        QText(k, color = colors().sub, fontSize = 14.sp, modifier = Modifier.width(88.dp))
        QText(v, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (onClick != null) QText("›", color = colors().sub, fontSize = 18.sp)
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
