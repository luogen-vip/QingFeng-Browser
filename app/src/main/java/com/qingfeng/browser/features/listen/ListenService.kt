package com.qingfeng.browser.features.listen

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.qingfeng.browser.browser.Listen
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications

/**
 * 收听模式的前台服务与通知栏控制。
 * 网页媒体本身仍由 WebView 播放；这个服务只负责常驻通知、封面和上/下一曲按钮，
 * 避免切到别的 App 后系统回收浏览器导致“播放状态还在但没有声音/按钮没反应”。
 */
class ListenService : Service() {
    companion object {
        const val NOTIFICATION_ID = 2002
        const val ACTION_START = "listen_start"
        const val ACTION_PREV = "listen_prev"
        const val ACTION_TOGGLE = "listen_toggle"
        const val ACTION_NEXT = "listen_next"
        const val ACTION_STOP = "listen_stop"

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, ListenService::class.java).setAction(ACTION_START))
            } catch (_: Exception) {
            }
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, ListenService::class.java))
            } catch (_: Exception) {
            }
        }

        fun refresh() {
            instance?.let { runCatching { it.updateNotification() } }
        }

        private var instance: ListenService? = null
    }

    private var foreground = false
    private var lastSignature = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foreground) {
            try {
                val n = buildNotification()
                if (Build.VERSION.SDK_INT >= 29) {
                    ServiceCompat.startForeground(
                        this, NOTIFICATION_ID, n,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, n)
                }
                foreground = true
            } catch (_: Exception) {
            }
        }
        when (intent?.action) {
            ACTION_PREV -> Listen.command("prev")
            ACTION_TOGGLE -> Listen.command("toggle")
            ACTION_NEXT -> Listen.command("next")
            ACTION_STOP -> {
                Listen.stop()
                halt()
                return START_NOT_STICKY
            }
        }
        if (!Listen.active.value) halt() else updateNotification()
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val title = Listen.title.value.ifBlank { Listen.host.value }.ifBlank { L("收听模式") }
        val text = if (Listen.paused.value) L("已暂停") else L("正在收听网页音频")
        val b = Notifications.builder(this, Notifications.CH_MEDIA)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(Listen.host.value)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(Notifications.appIntent(this, "com.qingfeng.browser.LISTEN_OPEN", null, 100))
            .addAction(com.qingfeng.browser.R.drawable.ic_stat_qf, L("上一首"), Notifications.serviceIntent(this, ListenService::class.java, ACTION_PREV, 11))
            .addAction(com.qingfeng.browser.R.drawable.ic_stat_qf, if (Listen.paused.value) L("继续") else L("暂停"), Notifications.serviceIntent(this, ListenService::class.java, ACTION_TOGGLE, 12))
            .addAction(com.qingfeng.browser.R.drawable.ic_stat_qf, L("下一首"), Notifications.serviceIntent(this, ListenService::class.java, ACTION_NEXT, 13))
            .addAction(com.qingfeng.browser.R.drawable.ic_stat_qf, L("关闭"), Notifications.serviceIntent(this, ListenService::class.java, ACTION_STOP, 14))
        coverBitmap()?.let { b.setLargeIcon(it) }
        // MediaStyle 让上一首/播放暂停/下一首直接出现在收起状态的通知栏里，
        // 普通通知只有下拉展开后才能看到按钮。
        b.setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        b.setStyle(
            androidx.media.app.NotificationCompat.MediaStyle()
                .setShowActionsInCompactView(0, 1, 2),
        )
        return b.build()
    }

    /** 封面压缩到 256px，避免大图 bitmap 通过通知 Binder 时触发 TransactionTooLarge。 */
    private fun coverBitmap(): Bitmap? {
        val raw = Listen.cover.value ?: return null
        return try {
            val bytes = if (raw.startsWith("data:image")) {
                Base64.decode(raw.substringAfter("base64,", ""), Base64.DEFAULT)
            } else return null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            if (bmp.width <= 256 && bmp.height <= 256) bmp
            else {
                val k = 256f / maxOf(bmp.width, bmp.height)
                Bitmap.createScaledBitmap(
                    bmp, (bmp.width * k).toInt().coerceAtLeast(1),
                    (bmp.height * k).toInt().coerceAtLeast(1), true,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun updateNotification() {
        try {
            if (!foreground) return
            val sig = Listen.title.value + "|" + Listen.host.value + "|" + Listen.paused.value +
                "|" + Listen.index.value + "|" + (Listen.cover.value?.hashCode() ?: 0)
            if (sig == lastSignature) return
            lastSignature = sig
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Exception) {
        }
    }

    private fun halt() {
        try {
            if (foreground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            else Notifications.cancel(this, NOTIFICATION_ID)
        } catch (_: Exception) {
        }
        foreground = false
        if (instance === this) instance = null
        stopSelf()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}
