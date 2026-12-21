package com.qingfeng.browser.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.qingfeng.browser.festival.iconRes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

/** 应用图标缓存：同步读取一次，避免首页/标签页先闪一下旧的手绘 Logo。 */
object AppIconCache {
    @Volatile private var bitmap: ImageBitmap? = null
    @Volatile private var loaded = false

    fun get(ctx: android.content.Context): ImageBitmap? {
        if (loaded) return bitmap
        synchronized(this) {
            if (!loaded) {
                bitmap = try {
                    ctx.packageManager.getApplicationIcon(ctx.packageName)
                        .toBitmap(192, 192).asImageBitmap()
                } catch (_: Exception) { null }
                loaded = true
            }
            return bitmap
        }
    }
}

/** 与手机桌面完全一致的应用图标（直接读取系统为包名返回的 launcher icon）。 */
@Composable
fun AppIcon(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val ctx = LocalContext.current
    val active by com.qingfeng.browser.festival.FestivalState.active.collectAsState()
    val festivalIcon = active?.festival?.visual?.let { it.iconRes() }
    if (festivalIcon != null) {
        Image(painterResource(festivalIcon), null, modifier.size(size), contentScale = ContentScale.Fit)
        return
    }
    // 图标很小，直接同步取缓存即可；不再先渲染旧 AppLogo 再异步替换，避免返回首页时闪图。
    val img = remember(ctx.packageName) { AppIconCache.get(ctx) }
    if (img != null) {
        Image(img, null, modifier.size(size), contentScale = ContentScale.Fit)
    } else {
        AppLogo(modifier, size)
    }
}

/**
 * 应用图标（与桌面图标一致的图形：蓝色圆底、白色圆环、绿色叶片）。
 */
@Composable
fun AppLogo(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        scale(s / 100f, s / 100f, Offset.Zero) {
            drawCircle(Color(0xFF2F6BFF), radius = 50f)
            drawCircle(Color.White, radius = 15f, center = Offset(50f, 50f))
            drawCircle(Color.White, radius = 29f, center = Offset(50f, 50f), style = Stroke(width = 5f))
            val leaf = Path().apply {
                moveTo(68f, 62f)
                cubicTo(86f, 60f, 94f, 70f, 92f, 82f)
                cubicTo(84f, 94f, 70f, 92f, 64f, 82f)
                close()
            }
            drawPath(leaf, Color(0xFF9BE48B))
        }
    }
}
