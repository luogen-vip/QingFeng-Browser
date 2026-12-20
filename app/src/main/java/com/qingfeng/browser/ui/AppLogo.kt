package com.qingfeng.browser.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 与手机桌面完全一致的应用图标（直接读取系统为包名返回的 launcher icon）。 */
@Composable
fun AppIcon(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, ctx.packageName) {
        value = withContext(Dispatchers.IO) {
            try {
                ctx.packageManager.getApplicationIcon(ctx.packageName)
                    .toBitmap(192, 192).asImageBitmap()
            } catch (_: Exception) { null }
        }
    }
    val img = bmp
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
