package com.qingfeng.browser.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notifications {
    const val CH_DOWNLOAD = "download"
    const val CH_WEB = "web"
    const val CH_MEDIA = "media"
    const val CH_UPDATE = "update"

    fun init(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        fun ch(id: String, name: String, imp: Int) {
            val existing = nm.getNotificationChannel(id)
            if (existing == null) {
                nm.createNotificationChannel(NotificationChannel(id, name, imp))
            } else if (existing.name != name) {
                // 切换语言后同步更新通知通道名称；已发出的旧通知内容不会被系统改写。
                existing.name = name
                nm.createNotificationChannel(existing)
            }
        }
        ch(CH_DOWNLOAD, L("下载"), NotificationManager.IMPORTANCE_LOW)
        ch(CH_WEB, L("网页通知"), NotificationManager.IMPORTANCE_HIGH)
        ch(CH_MEDIA, L("朗读与播放"), NotificationManager.IMPORTANCE_LOW)
        ch(CH_UPDATE, L("应用更新"), NotificationManager.IMPORTANCE_DEFAULT)
    }

    fun granted(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** 打开应用主界面并附带一个动作 URI */
    fun appIntent(ctx: Context, action: String? = null, extra: String? = null, requestCode: Int = 0): PendingIntent {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: Intent()
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (action != null) launch.action = action
        if (extra != null) launch.putExtra("data", extra)
        return PendingIntent.getActivity(
            ctx, requestCode, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or (PendingIntent.FLAG_IMMUTABLE),
        )
    }

    fun serviceIntent(ctx: Context, cls: Class<*>, action: String, requestCode: Int): PendingIntent {
        val i = Intent(ctx, cls).setAction(action)
        return PendingIntent.getService(ctx, requestCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun notify(ctx: Context, id: Int, notification: android.app.Notification) {
        if (!granted(ctx)) return
        try {
            NotificationManagerCompat.from(ctx).notify(id, notification)
        } catch (_: Exception) { }
    }

    fun cancel(ctx: Context, id: Int) {
        NotificationManagerCompat.from(ctx).cancel(id)
    }

    fun builder(ctx: Context, channel: String): NotificationCompat.Builder =
        // 状态栏小图标必须是单色透明 drawable，不能直接用桌面自适应图标，
        // 否则部分系统会拒绝 startForeground 并直接杀掉进程。
        NotificationCompat.Builder(ctx, channel).setSmallIcon(com.qingfeng.browser.R.drawable.ic_stat_qf)
            .setColor(0xFF2F6BFF.toInt())
            .setAutoCancel(true)
}
