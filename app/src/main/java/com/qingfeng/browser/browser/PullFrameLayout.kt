package com.qingfeng.browser.browser

import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout

/**
 * 包裹网页的容器，自行实现下拉刷新（不依赖系统控件）。
 * 仅当网页滚动到顶部且用户继续下拉时接管触摸事件。
 */
class PullFrameLayout(ctx: Context) : FrameLayout(ctx) {
    var onPull: ((Float) -> Unit)? = null
    var onRefresh: (() -> Unit)? = null
    var pullEnabled: Boolean = true
    private var refreshing = false
    private var dragging = false
    private var lastY = 0f
    private var lastX = 0f
    private var startY = 0f
    private var offset = 0f
    private val threshold = ViewConfiguration.get(context).scaledTouchSlop * 4f
    /** 只有从页面顶部区域开始下拉才判定为刷新；视频页面中部上下滑不会被拦截。 */
    private val startZone = 96f * resources.displayMetrics.density

    private fun webView(): WebView? {
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (v is WebView) return v
            if (v is ViewGroup) for (j in 0 until v.childCount) if (v.getChildAt(j) is WebView) return v.getChildAt(j) as WebView
        }
        return null
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!pullEnabled) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastY = ev.y; lastX = ev.x; startY = ev.y; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                val wv = webView() ?: return false
                val atTop = wv.scrollY == 0 && !wv.canScrollVertically(-1)
                val dy = ev.y - lastY
                val dx = ev.x - lastX
                lastX = ev.x
                val vertical = kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.2f
                if (!refreshing && atTop && startY <= startZone && vertical && dy > 0 &&
                    (dragging || dy > ViewConfiguration.get(context).scaledTouchSlop * 1.5f)) {
                    dragging = true
                    lastY = ev.y
                    return true
                }
                if (dragging) return true
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastY = event.y; lastX = event.x; return true }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - lastY
                lastY = event.y
                offset = (offset + dy * 0.5f).coerceIn(0f, threshold * 1.5f)
                onPull?.invoke(offset)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (offset >= threshold) {
                    refreshing = true
                    offset = threshold
                    onPull?.invoke(offset)
                    onRefresh?.invoke()
                } else {
                    offset = 0f
                    onPull?.invoke(0f)
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    /** 刷新结束时收回首部的加载指示 */
    fun finishRefresh() {
        refreshing = false
        offset = 0f
        onPull?.invoke(0f)
    }

    fun isRefreshing() = refreshing
}
