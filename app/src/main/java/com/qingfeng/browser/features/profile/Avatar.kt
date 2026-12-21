package com.qingfeng.browser.features.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.QText
import java.io.File

private val AVATAR_COLORS = listOf(
    Color(0xFF2F6BFF), Color(0xFF22A06B), Color(0xFFF59E0B), Color(0xFFE5484D),
    Color(0xFF7C5CFF), Color(0xFF0EA5C6), Color(0xFFE0679A), Color(0xFF5B8DEF),
)

/** 按目标尺寸缩小解码，避免大图占用过多内存。 */
fun decodeScaled(bytes: ByteArray, targetPx: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Exception) { null }
}

private fun loadAvatar(path: String, targetPx: Int): ImageBitmap? {
    if (path.isBlank()) return null
    return try {
        decodeScaled(File(path).readBytes(), targetPx)?.asImageBitmap()
    } catch (_: Exception) { null }
}

/**
 * 用户头像：有图片文件时显示圆形裁剪后的图片；没有姓名时显示 App 图标；
 * 有姓名时显示姓名首字。没有图片或图片损坏时自动退回。
 */
@Composable
fun Avatar(name: String, path: String, size: Dp, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val px = with(density) { size.toPx() }.toInt().coerceAtLeast(64)
    // 头像文件很小，同步解码一次；避免从网页返回首页时先闪一下姓名首字。
    val bmp = remember(path, px) { loadAvatar(path, px) }
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: L("青")
    val appIcon = remember {
        try {
            com.qingfeng.browser.core.App.ctx.packageManager
                .getApplicationIcon(com.qingfeng.browser.core.App.ctx.packageName)
                .toBitmap(128, 128).asImageBitmap()
        } catch (_: Exception) { null }
    }
    val idx = (name.trim().hashCode().let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) }) % AVATAR_COLORS.size
    val base = modifier.size(size).clip(CircleShape)
    val img = bmp
    if (img != null) {
        Image(img, null, base, contentScale = ContentScale.Crop)
    } else if (name.isBlank() && appIcon != null) {
        Image(appIcon, null, base, contentScale = ContentScale.Crop)
    } else {
        Box(base.background(Brush.linearGradient(listOf(AVATAR_COLORS[idx], AVATAR_COLORS[(idx + 2) % AVATAR_COLORS.size]))), contentAlignment = Alignment.Center) {
            QText(initial, color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 头像文件操作 */
object AvatarStore {
    fun exists(ctx: Context): Boolean {
        val p = com.qingfeng.browser.core.SettingsStore.settings.value.profileAvatar
        return p.isNotBlank() && File(p).let { it.isFile && it.length() > 0 }
    }

    fun avatarPath(ctx: Context): String = com.qingfeng.browser.core.Files.avatar(ctx).absolutePath

    /** 把选中的图片缩小后保存为头像，成功返回新文件路径。 */
    fun saveFromUri(ctx: Context, uri: Uri): String? {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                if (out.size() > 40L * 1024 * 1024) throw IllegalStateException("too large")
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return null
        val bmp = decodeScaled(bytes, 512) ?: return null
        val base = File(avatarPath(ctx))
        base.parentFile?.mkdirs()
        // 每次换头像使用新文件名：路径变化才会触发首页/个人页立即重新加载，
        // 否则文件被覆盖但 Compose 的 produceState 认为 key 没变，看起来像“必须重启才生效”。
        val target = File(base.parentFile, "avatar_${System.currentTimeMillis()}.png")
        val tmp = File(target.absolutePath + ".tmp")
        val ok = tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!ok || !tmp.renameTo(target)) { tmp.delete(); return null }
        base.parentFile?.listFiles()?.forEach { f ->
            if (f != target && f.name.startsWith("avatar") && (f.name.endsWith(".png") || f.name.endsWith(".tmp"))) f.delete()
        }
        return target.absolutePath
    }

    fun remove(ctx: Context): Boolean {
        val dir = File(avatarPath(ctx)).parentFile
        var ok = false
        dir?.listFiles()?.forEach { f ->
            if (f.name.startsWith("avatar") && (f.name.endsWith(".png") || f.name.endsWith(".tmp"))) ok = f.delete() || ok
        }
        return ok
    }

    /** 保存头像并更新设置；失败时给出提示。 */
    fun apply(ctx: Context, uri: Uri) {
        val path = try { saveFromUri(ctx, uri) } catch (_: Exception) { null }
        if (path != null) {
            com.qingfeng.browser.core.SettingsStore.update { it.copy(profileAvatar = path) }
            Toasts.show(L("头像已更新"))
        } else {
            Toasts.show(L("无法读取这张图片，请换一张"))
        }
    }
}
