package com.qingfeng.browser.features.shortcuts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.PathParser
import com.qingfeng.browser.ui.Icons

/** 用应用内同一套 24×24 自绘图标生成桌面快捷方式图标，避免系统旧图标与 App 风格割裂。 */
internal object ShortcutIcons {
    fun bitmap(ctx: Context, iconName: String): Bitmap {
        val size = (108 * ctx.resources.displayMetrics.density).toInt().coerceIn(108, 288)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(47, 107, 255) }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.46f, bg)
        val d = Icons.paths[iconName] ?: Icons.paths["globe"] ?: return bmp
        val path: Path = try { PathParser.createPathFromPathData(d) } catch (_: Exception) { return bmp }
        val scale = size / 24f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 1.75f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.save()
        canvas.scale(scale, scale)
        canvas.drawPath(path, paint)
        canvas.restore()
        return bmp
    }
}
