package com.qingfeng.browser.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.geometry.Offset
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.BuiltinFonts
import com.qingfeng.browser.festival.FestivalState
import com.qingfeng.browser.festival.FestivalTheme

/**
 * 应用配色。轻质感路线：冷白/浅蓝灰底 + 纯白浮层 + 蓝紫主色，
 * 用更柔和的描边、渐变和层次代替旧版大面积纯色扁平块。
 */
@Immutable
data class C(
    val bg: Color,          // 页面背景（渐变起点）
    val bg2: Color,         // 页面背景（渐变终点）
    val bar: Color,         // 工具栏 / 标题栏
    val card: Color,        // 卡片
    val field: Color,       // 输入框底色
    val text: Color,
    val sub: Color,         // 次要文字
    val divider: Color,
    val stroke: Color,      // 细描边
    val primary: Color,
    val primaryAlt: Color,  // 主色渐变终点
    val onPrimary: Color,
    val danger: Color,
    val warn: Color,
    val success: Color,
    val icon: Color,        // 图标默认色
    val press: Color,       // 按压态
    val scrim: Color,       // 遮罩
    val onBadge: Color,
    val chip: Color,        // 标签/角标底色
) {
    val isDark: Boolean get() = text != light.text

    companion object {
        val light = C(
            bg = Color(0xFFF3F7FD),
            bg2 = Color(0xFFFFFFFF),
            bar = Color(0xFFFCFDFF),
            card = Color(0xFFFFFFFF),
            field = Color(0xFFF1F4FB),
            text = Color(0xFF111827),
            sub = Color(0xFF7B8598),
            divider = Color(0xFFE4E9F2),
            stroke = Color(0xFFDFE6F2),
            primary = Color(0xFF2C6BFF),
            primaryAlt = Color(0xFF5B9BFF),
            onPrimary = Color.White,
            danger = Color(0xFFE5484D),
            warn = Color(0xFFF0A11A),
            success = Color(0xFF16A34A),
            icon = Color(0xFF384152),
            press = Color(0x12000000),
            scrim = Color(0xA609111F),
            onBadge = Color.White,
            chip = Color(0xFFEAF0FB),
        )
        val dark = C(
            bg = Color(0xFF0C1017),
            bg2 = Color(0xFF141A24),
            bar = Color(0xFF151B25),
            card = Color(0xFF1A2130),
            field = Color(0xFF232B3A),
            text = Color(0xFFF2F5FA),
            sub = Color(0xFF93A0B4),
            divider = Color(0xFF293245),
            stroke = Color(0xFF2C3648),
            primary = Color(0xFF6E9DFF),
            primaryAlt = Color(0xFF8BB9FF),
            onPrimary = Color.White,
            danger = Color(0xFFFF6369),
            warn = Color(0xFFFBBF24),
            success = Color(0xFF34C38F),
            icon = Color(0xFFC7CFDB),
            press = Color(0x1FFFFFFF),
            scrim = Color(0xCC000000),
            onBadge = Color.White,
            chip = Color(0xFF222C3D),
        )
    }
}

val LocalC = compositionLocalOf { C.light }

object Theme {
    fun isDark(systemDark: Boolean): Boolean = when (App.settings.value.themeMode) {
        "light" -> false
        "dark" -> true
        else -> systemDark
    }
}

@Composable
@ReadOnlyComposable
fun colors(): C = LocalC.current

@Composable
fun QTheme(content: @Composable () -> Unit) {
    val mode = App.settings.collectAsState().value.themeMode
    val systemDark = isSystemInDarkTheme()
    val festival by FestivalState.active.collectAsState()
    val c = remember(mode, systemDark, festival?.festival?.visual) {
        val base = when (mode) {
            "light" -> C.light
            "dark" -> C.dark
            else -> if (systemDark) C.dark else C.light
        }
        FestivalTheme.apply(base, festival?.festival?.visual, base.isDark)
    }
    val uiFont = App.settings.collectAsState().value.uiFont
    val family = remember(uiFont) {
        if (uiFont.isBlank()) null
        else BuiltinFonts.family(uiFont)
            ?: java.io.File(uiFont).takeIf { it.exists() }?.let {
                androidx.compose.ui.text.font.FontFamily(
                    androidx.compose.ui.text.font.Font(file = it),
                )
            }
    }
    androidx.compose.runtime.SideEffect { FontHolder.family = family }
    CompositionLocalProvider(LocalC provides c, LocalQFont provides family) {
        androidx.compose.foundation.layout.Box(
            modifier = androidx.compose.ui.Modifier.fillMaxSize().background(
                if (festival != null) Brush.verticalGradient(listOf(c.bg, c.bg))
                else Brush.verticalGradient(listOf(c.bg, c.bg2)),
            ),
        ) {
            // 环境光层：让卡片像浮在页面上，而不是贴在纯色背景上。
            Canvas(androidx.compose.ui.Modifier.fillMaxSize()) {
                val a = if (c.isDark) 0.16f else 0.13f
                val r1 = size.width * 0.95f
                drawCircle(
                    Brush.radialGradient(
                        listOf(c.primary.copy(alpha = a), Color.Transparent),
                        center = Offset(size.width * 0.08f, size.height * 0.02f),
                        radius = r1,
                    ),
                    radius = r1,
                    center = Offset(size.width * 0.08f, size.height * 0.02f),
                )
                val r2 = size.width * 0.8f
                drawCircle(
                    Brush.radialGradient(
                        listOf(c.primaryAlt.copy(alpha = a * 0.7f), Color.Transparent),
                        center = Offset(size.width * 0.95f, size.height * 0.78f),
                        radius = r2,
                    ),
                    radius = r2,
                    center = Offset(size.width * 0.95f, size.height * 0.78f),
                )
            }
            content()
        }
    }
}

/** 当前界面字体。CompositionLocal 会让字体设置页自身也在选择后立即重组生效。 */
val LocalQFont = compositionLocalOf<androidx.compose.ui.text.font.FontFamily?> { null }

/** 兼容旧调用；基础文本控件已改用 LocalQFont */
object FontHolder {
    @Volatile
    var family: androidx.compose.ui.text.font.FontFamily? = null
}
