package com.qingfeng.browser.browser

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
    /** 失败缓存带时间戳，网络恢复或用户改回可用地址后仍能重试，不会永久停在默认图标。 */
    private val failed = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val FAIL_TTL = 10 * 60 * 1000L

    private fun isFailed(key: String): Boolean {
        val at = failed[key] ?: return false
        if (System.currentTimeMillis() - at > FAIL_TTL) { failed.remove(key); return false }
        return true
    }

    fun cacheFile(key: String): File = File(Files.icons(App_ctx()), sha1(key) + ".png")

    /** 自定义图标地址的缓存键，和站点域名区分开 */
    fun customKey(url: String): String = "custom_${url.trim()}"

    private fun App_ctx() = com.qingfeng.browser.core.App.ctx

    /** direct=true 时把 url 当作图标图片地址直接下载，而不是抓站点 HTML 找 favicon。 */
    fun load(url: String, direct: Boolean = false, onDone: () -> Unit = {}) {
        val key = if (direct) customKey(url) else hostOf(url)
        if (key.isBlank() || isFailed(key)) return
        val f = cacheFile(key)
        if (f.exists() && f.length() > 0) return
        AppScope.launch(Dispatchers.IO) {
            try {
                if (direct) {
                    val bytes = fetch(url)
                    val bmp = if (bytes == null) null else com.qingfeng.browser.core.ImageDecode.decode(bytes)
                    if (bmp == null) { failed[key] = System.currentTimeMillis(); return@launch }
                    f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    withContext(Dispatchers.Main) { onDone() }
                    return@launch
                }
                val origin = com.qingfeng.browser.core.originOf(url) ?: return@launch
                val candidates = ArrayList<String>()
                // 1) 页面中声明的图标（优先大尺寸的 apple-touch-icon）
                val html = fetch("$origin/")?.toString(Charsets.UTF_8)?.take(120000)
                if (html != null) {
                    val links = Regex("<link[^>]+>", RegexOption.IGNORE_CASE).findAll(html).toList()
                    val apple = ArrayList<String>()
                    val icons = ArrayList<String>()
                    for (m in links) {
                        val tag = m.value
                        if (!Regex("rel=[\"'][^\"']*(icon|apple-touch-icon)", RegexOption.IGNORE_CASE).containsMatchIn(tag)) continue
                        val h = Regex("href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(tag)?.groupValues?.get(1) ?: continue
                        val abs = try { java.net.URI("$origin/").resolve(h).toString() } catch (_: Exception) { null } ?: continue
                        if (abs.endsWith(".svg", true) || abs.endsWith(".ico", true)) icons.add(abs) else apple.add(abs)
                    }
                    candidates.addAll(apple)
                    candidates.addAll(icons)
                }
                // 2) 常见的默认位置
                for (path in listOf("/favicon.ico", "/favicon.png", "/apple-touch-icon.png", "/apple-touch-icon-precomposed.png")) {
                    candidates.add(if (path.startsWith("http")) path else origin + path)
                }
                var best: android.graphics.Bitmap? = null
                var tries = 0
                for (c in candidates) {
                    if (tries >= 6) break
                    tries++
                    val bytes = fetch(c) ?: continue
                    if (bytes.size < 100) continue
                    val bmp = com.qingfeng.browser.core.ImageDecode.decode(bytes) ?: continue
                    if (bmp.width < 8) continue
                    if (best == null || bmp.width * bmp.height > best.width * best.height) best = bmp
                    if (best.width >= 96) break
                }
                if (best != null) {
                    // 限制尺寸，避免占用内存
                    val out = if (best.width > 256 || best.height > 256) {
                        val k = 256f / maxOf(best.width, best.height)
                        android.graphics.Bitmap.createScaledBitmap(best, (best.width * k).toInt().coerceAtLeast(1), (best.height * k).toInt().coerceAtLeast(1), true)
                    } else best
                    f.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                    withContext(Dispatchers.Main) { onDone() }
                } else failed[key] = System.currentTimeMillis()
            } catch (_: Exception) { failed[key] = System.currentTimeMillis() }
        }
    }

    private fun fetch(url: String): ByteArray? = try {
        Http.client.newCall(okhttp3.Request.Builder().url(url).header("User-Agent", Http.mobileUa()).build())
            .execute().use { r -> if (r.isSuccessful) com.qingfeng.browser.core.Http.readLimited(r.body, 2 * 1024 * 1024) else null }
    } catch (_: Exception) { null }
}

/** 站点图标，缓存文件变化时自动刷新 */
@Composable
fun SiteIcon(
    url: String,
    size: Dp,
    modifier: Modifier = Modifier,
    radius: Dp = size / 4,
    placeholder: String = "globe",
    direct: Boolean = false,
    showLetter: Boolean = true,
    crop: Boolean = false,
) {
    val host = hostOf(url)
    val key = remember(url, direct) { if (direct) SiteIcon.customKey(url) else host }
    val file = remember(key) { SiteIcon.cacheFile(key) }
    val stamp = produceState(initialValue = file.lastModified(), key) {
        value = file.lastModified()
        if (value == 0L && key.isNotBlank()) {
            SiteIcon.load(url, direct) { value = System.currentTimeMillis() }
        }
    }
    val c = colors()
    Box(
        modifier.size(size).clip(RoundedCornerShape(radius)).background(c.field),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = remember(stamp.value) {
            if (file.exists()) com.qingfeng.browser.core.ImageDecode.decode(file) else null
        }
        if (bmp != null) {
            Image(
                bmp.asImageBitmap(), null,
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.size(size),
            )
        } else {
            val letter = siteName(url).take(1).uppercase()
            if (showLetter && letter.isNotEmpty() && letter[0].isLetter()) {
                QText(letter, fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold, color = c.primary)
            } else {
                com.qingfeng.browser.ui.Icon(placeholder, tint = c.sub, size = size * 0.55f)
            }
        }
    }
}
