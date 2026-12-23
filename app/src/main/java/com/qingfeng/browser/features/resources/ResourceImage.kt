package com.qingfeng.browser.features.resources

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.CookieManager
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** 页面资源缩略图：按页面 Referer/Cookie 拉取原图，采样解码，失败时只显示图标，不伪造封面。 */
@Composable
fun ResourceThumb(url: String, referer: String = "", size: Dp = 52.dp, fallbackIcon: String = "image") {
    val c = colors()
    val bitmap by produceState<Bitmap?>(null, url, referer) {
        value = withContext(Dispatchers.IO) { loadThumb(url, referer) }
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(c.field),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(fallbackIcon, tint = c.primary, size = size * 0.45f)
        }
    }
}

private fun loadThumb(url: String, referer: String): Bitmap? {
    if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
    return try {
        val builder = Request.Builder().url(url)
            .header("User-Agent", Http.ua())
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        if (referer.isNotBlank()) builder.header("Referer", referer)
        try {
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let {
                builder.header("Cookie", it)
            }
        } catch (_: Exception) { }
        Http.client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            if (bytes.isEmpty() || bytes.size > 24 * 1024 * 1024) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 320 && bounds.outHeight / (sample * 2) >= 320) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        }
    } catch (_: Exception) { null }
}
