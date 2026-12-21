package com.qingfeng.browser.features.shortcuts

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import com.qingfeng.browser.MainActivity
import com.qingfeng.browser.R
import com.qingfeng.browser.browser.SiteIcon
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts

/** 为当前网站创建桌面快捷方式，优先使用站点 favicon。 */
object SiteShortcut {
    fun pin(ctx: Context, title: String, url: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toasts.show(L("当前系统不支持固定快捷方式，请升级到 Android 8.0 以上"))
            return
        }
        val sm = ctx.getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) {
            Toasts.show(L("当前桌面不支持添加快捷方式"))
            return
        }
        val label = title.ifBlank { Uri.parse(url).host ?: L("网页") }.take(24)
        val intent = Intent(ctx, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(url)
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val icon = favicon(ctx, url)?.let { Icon.createWithBitmap(it) }
            ?: Icon.createWithResource(ctx, R.mipmap.ic_launcher)
        val info = ShortcutInfo.Builder(ctx, "qf_site_" + url.hashCode().toUInt().toString(16))
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(icon)
            .setIntent(intent)
            .build()
        try {
            sm.requestPinShortcut(info, null)
            Toasts.show(L("已请求添加到桌面，请在桌面确认"))
        } catch (_: Exception) {
            Toasts.show(L("添加桌面快捷方式失败"))
        }
    }

    private fun favicon(ctx: Context, url: String): Bitmap? {
        val host = try { Uri.parse(url).host ?: return null } catch (_: Exception) { return null }
        val file = SiteIcon.cacheFile(host)
        if (!file.exists()) return null
        val raw = try { BitmapFactory.decodeFile(file.path) } catch (_: Exception) { null } ?: return null
        // 快捷方式图标需要接近方形且足够大，避免启动器显示模糊。
        val size = 192
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val scale = minOf(size.toFloat() / raw.width, size.toFloat() / raw.height)
        val w = (raw.width * scale).toInt()
        val h = (raw.height * scale).toInt()
        canvas.drawBitmap(raw, null, Rect((size - w) / 2, (size - h) / 2, (size + w) / 2, (size + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
