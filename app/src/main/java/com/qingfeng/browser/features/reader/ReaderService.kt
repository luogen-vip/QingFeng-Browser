package com.qingfeng.browser.features.reader

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 朗读前台服务：朗读期间保持进程存活、显示带控制按钮的通知并把动作转发给 [Reader]。
 * 所有朗读状态都在 [Reader] 中，服务被系统回收后不会丢失状态。
 */
class ReaderService : Service() {
    companion object {
        const val NOTIFICATION_ID = 2001
        const val ACTION_START = "start"
        const val ACTION_PREV = "prev"
        const val ACTION_TOGGLE = "toggle"
        const val ACTION_NEXT = "next"
        const val ACTION_STOP = "stop"

        fun start(ctx: Context) {
            try {
                ContextCompat.startForegroundService(ctx, Intent(ctx, ReaderService::class.java).setAction(ACTION_START))
            } catch (_: Exception) {
            }
        }

        /** 语言切换后立即重建通知上的按钮文字。 */
        fun refreshNotification() {
            instance?.let { runCatching { it.updateNotification() } }
        }

        /** 朗读已结束：让正在运行的服务退出 */
        fun finish(ctx: Context) {
            instance?.halt()
        }

        private var instance: ReaderService? = null
    }

    private var observer: Job? = null
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        observer = AppScope.launch {
            Reader.state.collect { st ->
                if (st.tabId == null || st.error != null) {
                    halt()
                } else if (foreground) {
                    updateNotification()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 通过 startForegroundService 启动后必须在 5 秒内进入前台
        if (!foreground) {
            try {
                val n = buildNotification()
                if (Build.VERSION.SDK_INT >= 29) {
                    ServiceCompat.startForeground(this, NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                } else {
                    startForeground(NOTIFICATION_ID, n)
                }
                foreground = true
            } catch (_: Exception) {
            }
        }
        when (intent?.action) {
            ACTION_PREV -> Reader.prev()
            ACTION_NEXT -> Reader.next()
            ACTION_TOGGLE -> Reader.toggle()
            ACTION_STOP -> {
                Reader.stop()
                return START_NOT_STICKY
            }
        }
        if (Reader.state.value.tabId == null) halt() else updateNotification()
        return START_NOT_STICKY
    }

    private fun buildNotification(): android.app.Notification {
        val st = Reader.state.value
        val total = st.sentences.size
        val subtitle = if (total > 0) "${st.index + 1} / $total" else ""
        return Notifications.builder(this, Notifications.CH_MEDIA)
            .setContentTitle(st.title.ifBlank { L("屏幕朗读") })
            .setContentText(Reader.notificationText().ifBlank { L("正在准备朗读…") })
            .setSubText(subtitle)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifications.appIntent(this))
            .addAction(com.qingfeng.browser.R.drawable.ic_reader_prev, L("上一句"), Notifications.serviceIntent(this, ReaderService::class.java, ACTION_PREV, 1))
            .addAction(if (st.playing) com.qingfeng.browser.R.drawable.ic_reader_pause else com.qingfeng.browser.R.drawable.ic_reader_play, if (st.playing) L("暂停") else L("继续"), Notifications.serviceIntent(this, ReaderService::class.java, ACTION_TOGGLE, 2))
            .addAction(com.qingfeng.browser.R.drawable.ic_reader_next, L("下一句"), Notifications.serviceIntent(this, ReaderService::class.java, ACTION_NEXT, 3))
            .addAction(com.qingfeng.browser.R.drawable.ic_reader_stop, L("停止"), Notifications.serviceIntent(this, ReaderService::class.java, ACTION_STOP, 4))
            .build()
    }

    private fun updateNotification() {
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Exception) {
        }
    }

    /** 退出前台并结束服务 */
    fun halt() {
        observer?.cancel()
        observer = null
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
        observer?.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
