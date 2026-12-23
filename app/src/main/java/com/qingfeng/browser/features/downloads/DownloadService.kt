package com.qingfeng.browser.features.downloads

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** 一个进行中的下载：可被外部中断的 OkHttp Call */
internal class ActiveDownload {
    /** 多线程下载会同时有多个连接；只保存最后一个会导致暂停时还有分段在跑。 */
    private val calls = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap<okhttp3.Call, Boolean>()
    )

    fun attach(call: okhttp3.Call) {
        calls.add(call)
    }

    fun detach(call: okhttp3.Call?) {
        if (call != null) calls.remove(call)
    }

    fun cancel() {
        calls.forEach { c ->
            try { c.cancel() } catch (_: Exception) { }
        }
        calls.clear()
    }
}

/**
 * 前台下载服务：最多同时运行 [Downloads.MAX_CONCURRENT] 个任务，其余排队；
 * 没有运行中或等待中的任务时自行停止。
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = HashMap<Long, Pair<ActiveDownload, Job>>()
    private val progress = ConcurrentHashMap<Long, Long>()
    private var last = HashMap<Long, Long>()
    @Volatile
    private var destroyed = false
    @Volatile
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Downloads.canceller = cancellerRef
        startForegroundSafely()
        scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        pump()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        scope.cancel()
        val running = synchronized(jobs) {
            val ids = jobs.keys.toList()
            jobs.values.forEach { it.first.cancel() }
            jobs.clear()
            ids
        }
        running.forEach { id ->
            Downloads.edit(id) { it.copy(status = DownloadTask.STATUS_PAUSED, error = L("下载已中断，点击继续")) }
        }
        if (Downloads.canceller != null && Downloads.canceller === cancellerRef) Downloads.canceller = null
        Downloads.clearSpeeds()
        Notifications.cancel(this, Downloads.NOTIF_PROGRESS)
        super.onDestroy()
    }

    private val cancellerRef: (Long) -> Unit = { id -> synchronized(jobs) { jobs[id]?.first?.cancel() } }

    private fun startForegroundSafely() {
        try {
            val n = Downloads.progressNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                ServiceCompat.startForeground(this, Downloads.NOTIF_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(Downloads.NOTIF_PROGRESS, n)
            }
            foreground = true
        } catch (e: Exception) {
            Log.w("DownloadService", "startForeground failed", e)
            // 某些系统会拒绝自定义小图标或前台服务类型。再退一步使用系统图标；
            // 如果仍然失败就主动停止，避免 startForegroundService 超时把整个进程杀掉。
            try {
                val fallback = androidx.core.app.NotificationCompat.Builder(this, com.qingfeng.browser.core.Notifications.CH_DOWNLOAD)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(com.qingfeng.browser.core.L("青枫浏览器"))
                    .setContentText(com.qingfeng.browser.core.L("正在下载"))
                    .setOngoing(true)
                    .build()
                startForeground(Downloads.NOTIF_PROGRESS, fallback)
                foreground = true
            } catch (e2: Exception) {
                Log.w("DownloadService", "fallback startForeground failed", e2)
                stopSelf()
            }
        }
    }

    /** 刷新前台通知上的进度 */
    private fun refreshNotification() {
        if (foreground) startForegroundSafely()
    }

    /** 从等待队列里取任务启动；队列空了就停止服务 */
    private fun pump() {
        if (destroyed) return
        var waiting: List<DownloadTask>
        synchronized(jobs) {
            waiting = Downloads.tasks.value
                .filter { it.status == DownloadTask.STATUS_WAITING && it.id !in jobs && !Downloads.isConfirming(it.id) }
                .sortedBy { it.createTime }
            for (t in waiting) {
                if (jobs.size >= Downloads.MAX_CONCURRENT) break
                val active = ActiveDownload()
                Downloads.edit(t.id) { it.copy(status = DownloadTask.STATUS_RUNNING, error = "") }
                progress[t.id] = t.receivedBytes
                val job = scope.launch(Dispatchers.IO) {
                    try {
                        runDownload(t.id, active) { progress[t.id] = it }
                    } finally {
                        withContext(NonCancellable + Dispatchers.Main) { finished(t.id) }
                    }
                }
                jobs[t.id] = active to job
            }
        }
        if (synchronized(jobs) { jobs.isEmpty() }) {
            stopForegroundSafely()
            stopSelf()
        } else {
            refreshNotification()
        }
    }


    private fun finished(id: Long) {
        if (destroyed) return
        synchronized(jobs) { jobs.remove(id) }
        progress.remove(id)
        last.remove(id)
        pump()
    }

    private fun stopForegroundSafely() {
        foreground = false
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
    }

    /** 每秒：计算速度，把进度写入任务表 */
    private fun tick() {
        if (destroyed) return
        val snap = HashMap(progress)
        val speeds = HashMap<Long, Long>()
        for ((id, v) in snap) speeds[id] = (v - (last[id] ?: v)).coerceAtLeast(0L)
        last = snap
        val running = Downloads.tasks.value.filter { it.running }.map { it.id }.toSet()
        if (speeds.keys != running) {
            speeds.keys.retainAll(running)
            running.forEach { if (!speeds.containsKey(it)) speeds[it] = 0L }
        }
        Downloads.publishProgress(snap.filterKeys { it in running }, speeds)
        refreshNotification()
    }
}
