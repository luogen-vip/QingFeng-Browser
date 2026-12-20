package com.qingfeng.browser.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
