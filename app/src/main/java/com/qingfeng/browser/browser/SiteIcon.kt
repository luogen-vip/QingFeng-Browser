package com.qingfeng.browser.browser

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.hostOf
import com.qingfeng.browser.core.sha1
import com.qingfeng.browser.core.siteName
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 站点图标：优先读取本地缓存（网页加载时内核会保存，或由 [load] 抓取），
 * 没有则联网抓取并缓存。
 */
object SiteIcon {
    private val failed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun cacheFile(host: String): File = File(Files.icons(App_ctx()), sha1(host) + ".png")

    private fun App_ctx() = com.qingfeng.browser.core.App.ctx

    fun load(url: String, onDone: () -> Unit = {}) {
        val host = hostOf(url)
        if (host.isBlank() || failed.contains(host)) return
        val f = cacheFile(host)
        if (f.exists() && f.length() > 0) return
        AppScope.launch(Dispatchers.IO) {
            try {
                val origin = com.qingfeng.browser.core.originOf(url) ?: return@launch
                var bytes: ByteArray? = null
                // 1) 页面中声明的图标
                val html = fetch("$origin/")?.toString(Charsets.UTF_8)?.take(60000)
                if (html != null) {
                    val m = Regex("<link[^>]+rel=[\"'][^\"']*(?:icon|apple-touch-icon)[^\"']*[\"'][^>]*>", RegexOption.IGNORE_CASE).findAll(html).firstOrNull()
                    if (m != null) {
                        val h = Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(m.value)?.groupValues?.get(1)
                        if (!h.isNullOrBlank()) {
                            val abs = when {
                                h.startsWith("http") -> h
                                h.startsWith("//") -> "https:$h"
                                else -> origin + (if (h.startsWith("/")) "" else "/") + h
                            }
                            bytes = fetch(abs)
                        }
                    }
                }
                if (bytes == null) bytes = fetch("$origin/favicon.ico")
                if (bytes != null && bytes.size > 100) {
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@launch
                    f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    withContext(Dispatchers.Main) { onDone() }
                } else failed.add(host)
            } catch (_: Exception) { failed.add(host) }
        }
    }

    private fun fetch(url: String): ByteArray? = try {
        Http.client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", Http.mobileUa()).build())
            .execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
    } catch (_: Exception) { null }
}

/** 站点图标，缓存文件变化时自动刷新 */
@Composable
fun SiteIcon(url: String, size: Dp, modifier: Modifier = Modifier, radius: Dp = size / 4, placeholder: String = "globe") {
    val host = hostOf(url)
    val file = remember(host) { SiteIcon.cacheFile(host) }
    val stamp = produceState(initialValue = file.lastModified(), host) {
        value = file.lastModified()
        if (value == 0L && host.isNotBlank()) {
            SiteIcon.load(url) { value = System.currentTimeMillis() }
        }
    }
    val c = colors()
    Box(
        modifier.size(size).clip(RoundedCornerShape(radius)).background(c.field),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = remember(stamp.value) {
            if (file.exists()) try { BitmapFactory.decodeFile(file.path) } catch (_: Exception) { null } else null
        }
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
        } else {
            val letter = siteName(url).take(1).uppercase()
            if (letter.isNotEmpty() && letter[0].isLetter()) {
                QText(letter, fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold, color = c.primary)
            } else {
                com.qingfeng.browser.ui.Icon(placeholder, tint = c.sub, size = size * 0.55f)
            }
        }
    }
}
