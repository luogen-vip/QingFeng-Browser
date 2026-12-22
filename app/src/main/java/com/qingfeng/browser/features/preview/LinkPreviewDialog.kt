package com.qingfeng.browser.features.preview

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.ImageDecode
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QDialog
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** 长按链接后的小预览：标题、摘要、站点和分享图，不执行网页脚本。 */
@Composable
fun LinkPreviewDialog(url: String, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    val c = colors()
    var card by remember(url) { mutableStateOf<LinkPreview.Card?>(null) }
    LaunchedEffect(url) { card = LinkPreview.load(url) }
    QDialog(
        onDismiss = onDismiss,
        title = L("链接预览"),
        buttons = {
            QButton(L("关闭"), onDismiss, Modifier.weight(1f), style = BtnStyle.Outline)
            QButton(L("打开"), { onOpen(card?.url ?: url) }, Modifier.weight(1f), style = BtnStyle.Primary)
        },
    ) {
        val d = card
        if (d == null) {
            QText(L("正在加载网页摘要…"), color = c.sub, fontSize = 13.sp)
        } else {
            if (d.image.isNotBlank()) {
                PreviewImage(d.image)
                Spacer(Modifier.height(10.dp))
            }
            QText(d.site.ifBlank { d.title }, color = c.primary, fontSize = 12.sp, maxLines = 1)
            Spacer(Modifier.height(5.dp))
            QText(d.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 3)
            if (d.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                QText(d.description, color = c.sub, fontSize = 13.sp, maxLines = 5)
            }
            Spacer(Modifier.height(10.dp))
            Divider()
            Spacer(Modifier.height(8.dp))
            QText(d.url, color = c.sub, fontSize = 11.sp, maxLines = 3)
        }
    }
}

@Composable
private fun PreviewImage(src: String) {
    val bmp by produceState<Bitmap?>(null, src) {
        value = withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(src).header("User-Agent", Http.ua()).build()
                Http.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@withContext null
                    val raw = r.body?.bytes() ?: return@withContext null
                    val bytes = if (raw.size > 3_000_000) raw.copyOf(3_000_000) else raw
                    ImageDecode.decode(bytes)
                }
            } catch (_: Exception) { null }
        }
    }
    if (bmp != null) {
        Image(
            bmp!!.asImageBitmap(), null,
            Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(14.dp)).background(colors().field),
            contentScale = ContentScale.Crop,
        )
    }
}
