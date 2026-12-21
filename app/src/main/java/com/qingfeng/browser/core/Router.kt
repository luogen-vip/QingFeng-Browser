package com.qingfeng.browser.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

object Toasts {
    data class Item(val id: Long, val text: String)
    val current = MutableStateFlow<Item?>(null)
    private var seq = 0L

    fun show(text: String) {
        if (Looper.myLooper() == Looper.getMainLooper()) current.value = Item(++seq, text)
        else Handler(Looper.getMainLooper()).post { current.value = Item(++seq, text) }
    }

    /** 兼容：在非 Compose 环境直接使用系统 Toast */
    fun system(ctx: Context, text: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show() }
    }
}

/** 应用内提示的宿主，放在根布局最上层。 */
@Composable
fun ToastHost() {
    val item by Toasts.current.collectAsState()
    val c = colors()
    LaunchedEffect(item?.id) {
        if (item != null) {
            delay(2200)
            if (Toasts.current.value?.id == item?.id) Toasts.current.value = null
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (item != null) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 120.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xE6222A35))
                    .padding(horizontal = 18.dp, vertical = 11.dp),
            ) {
                QText(item!!.text, color = Color.White, fontSize = 14.sp, maxLines = 3)
            }
        }
        Column {}
    }
}

object Router {
    data class Page(val name: String, val args: Map<String, String> = emptyMap())

    val stack = MutableStateFlow<List<Page>>(emptyList())

    /** 二级页面注册表：name -> 页面内容 */
    val registry = LinkedHashMap<String, @androidx.compose.runtime.Composable (Map<String, String>) -> Unit>()

    fun register(name: String, page: @androidx.compose.runtime.Composable (Map<String, String>) -> Unit) {
        registry[name] = page
    }

    private var lastPushAt = 0L

    fun push(name: String, args: Map<String, String> = emptyMap()) {
        // 只拦截“同一页面、同一参数”的重复入栈，不能用一个全局时间窗拦住所有跳转。
        // 否则用户刚进关于页就点隐私政策时，第一次点击会被 100~260ms 的防抖吞掉，
        // 表现为“协议点不动，连点几次才打开”。
        val now = android.os.SystemClock.uptimeMillis()
        val s = stack.value
        val top = s.lastOrNull()
        if (top != null && top.name == name && top.args == args && now - lastPushAt < 300) return
        lastPushAt = now
        stack.value = s + Page(name, args)
    }

    /** 从设置页进入二级页：把旧栈清掉，只保留 [settings, 目标页]，返回一定回到设置。 */
    fun pushUnderSettings(name: String, args: Map<String, String> = emptyMap()) {
        lastPushAt = android.os.SystemClock.uptimeMillis()
        stack.value = listOf(Page("settings"), Page(name, args))
    }

    private var lastPopAt = 0L

    /** 返回 true 表示已消费返回事件。100ms 防抖，避免页面与宿主同时响应一次返回键导致连退两层。 */
    fun pop(): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (lastPopAt != 0L && now - lastPopAt < 100) return false
        val s = stack.value
        if (s.isEmpty()) return false
        lastPopAt = now
        stack.value = s.dropLast(1)
        return true
    }

    fun clear() { stack.value = emptyList(); lastPushAt = 0L; lastPopAt = 0L }
    val top: Page? get() = stack.value.lastOrNull()
    fun isRoot() = stack.value.isEmpty()
}
