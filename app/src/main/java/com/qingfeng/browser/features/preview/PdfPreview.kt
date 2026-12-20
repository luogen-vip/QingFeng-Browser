package com.qingfeng.browser.features.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** PDF 预览：PdfRenderer 逐页渲染，上一页 / 下一页，双指缩放 */
@Composable
fun PdfPreview(path: String) {
    val renderer = remember(path) {
        try {
            PdfRenderer(ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY))
        } catch (_: Exception) {
            null
        }
    }
    DisposableEffect(renderer) { onDispose { try { renderer?.close() } catch (_: Exception) { } } }
    val count = renderer?.pageCount ?: 0
    var page by remember { mutableIntStateOf(0) }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(renderer, page) {
        val r = renderer ?: return@LaunchedEffect
        bmp = withContext(Dispatchers.IO) {
            try {
                val p = r.openPage(page)
                try {
                    val b = Bitmap.createBitmap(p.width * 2, p.height * 2, Bitmap.Config.ARGB_8888)
                    Canvas(b).drawColor(android.graphics.Color.WHITE)
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    b
                } finally {
                    p.close()
                }
            } catch (_: Exception) {
                failed = true
                null
            }
        }
    }
    var zoom by remember { mutableFloatStateOf(1f) }
    Box(Modifier.fillMaxSize().background(Color(0xFF3A3D42))) {
        val b = bmp
        if (b != null) {
            Image(
                b.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom }
                    .pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> zoom = (zoom * z).coerceIn(1f, 5f) } },
                contentScale = ContentScale.Fit,
            )
        } else if (renderer == null || failed) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                QText(L("无法打开此 PDF"), color = Color.White)
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QIconButton("chevron_left", { if (page > 0) { page--; zoom = 1f } }, tint = Color.White, enabled = page > 0)
            QText(L("第 %d / %d 页").format(page + 1, count), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.Center)
            QIconButton("chevron_right", { if (page < count - 1) { page++; zoom = 1f } }, tint = Color.White, enabled = page < count - 1)
        }
    }

}
