package com.qingfeng.browser.browser

import android.os.Handler
import android.os.Looper
import android.util.SparseArray
import android.util.SparseIntArray
import com.qingfeng.browser.core.L

/** 当前标签的定时刷新。只作用于网页标签，不写入设置，关闭标签即停止。 */
object AutoRefresh {
    private val handler = Handler(Looper.getMainLooper())
    private val tasks = SparseArray<Runnable>()
    private val intervals = SparseIntArray()

    fun interval(tabId: Int): Int = intervals.get(tabId, 0)

    fun set(tabId: Int, seconds: Int) {
        stop(tabId)
        if (seconds <= 0) return
        val runnable = object : Runnable {
            override fun run() {
                val tab = Tabs.byId(tabId)
                val wv = tab?.page?.webView
                if (tab == null || wv == null) {
                    stop(tabId)
                    return
                }
                try { wv.reload() } catch (_: Exception) { }
                handler.postDelayed(this, seconds * 1000L)
            }
        }
        tasks.put(tabId, runnable)
        intervals.put(tabId, seconds)
        handler.postDelayed(runnable, seconds * 1000L)
    }

    fun stop(tabId: Int) {
        tasks.get(tabId)?.let { handler.removeCallbacks(it) }
        tasks.remove(tabId)
        intervals.delete(tabId)
    }

    fun stopAll() {
        for (i in 0 until tasks.size()) handler.removeCallbacks(tasks.valueAt(i))
        tasks.clear()
        intervals.clear()
    }

    fun label(seconds: Int): String = when (seconds) {
        0 -> L("关")
        30 -> L("30 秒")
        60 -> L("1 分钟")
        300 -> L("5 分钟")
        600 -> L("10 分钟")
        else -> L("%d 秒").format(seconds)
    }
}
