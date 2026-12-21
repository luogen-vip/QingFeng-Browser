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
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import com.qingfeng.browser.core.App
import com.qingfeng.browser.festival.FestivalState
import com.qingfeng.browser.festival.FestivalTheme

/**
 * 应用配色。国产浏览器风格：浅色为白底 + 浅灰背景 + 蓝色主色，深色为深灰背景。
 */
@Immutable
data class C(
    val bg: Color,          // 页面背景
    val bar: Color,         // 工具栏 / 标题栏
    val card: Color,        // 卡片
    val field: Color,       // 输入框底色
    val text: Color,
    val sub: Color,         // 次要文字
    val divider: Color,
    val primary: Color,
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
            bg = Color(0xFFF4F6F8),
            bar = Color(0xFFFFFFFF),
            card = Color(0xFFFFFFFF),
            field = Color(0xFFF2F3F5),
            text = Color(0xFF1C1F23),
            sub = Color(0xFF858B96),
            divider = Color(0xFFECEEF1),
            primary = Color(0xFF2F6BFF),
            onPrimary = Color.White,
            danger = Color(0xFFE5484D),
            warn = Color(0xFFF59E0B),
            success = Color(0xFF22A06B),
            icon = Color(0xFF3C424D),
            press = Color(0x14000000),
            scrim = Color(0x66000000),
            onBadge = Color.White,
            chip = Color(0xFFEDF1F7),
        )
        val dark = C(
            bg = Color(0xFF111317),
            bar = Color(0xFF1A1D22),
            card = Color(0xFF20242B),
            field = Color(0xFF262B33),
            text = Color(0xFFE9EBEE),
            sub = Color(0xFF8E959F),
            divider = Color(0xFF2A2F37),
            primary = Color(0xFF5B8CFF),
            onPrimary = Color.White,
            danger = Color(0xFFFF6369),
            warn = Color(0xFFFBBF24),
            success = Color(0xFF34C38F),
            icon = Color(0xFFC2C7CF),
            press = Color(0x1FFFFFFF),
            scrim = Color(0x99000000),
            onBadge = Color.White,
            chip = Color(0xFF2A3039),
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
        if (uiFont.isNotBlank() && java.io.File(uiFont).exists()) androidx.compose.ui.text.font.FontFamily(
            androidx.compose.ui.text.font.Font(java.io.File(uiFont)),
        ) else null
    }
    androidx.compose.runtime.SideEffect { FontHolder.family = family }
    CompositionLocalProvider(LocalC provides c, LocalQFont provides family) {
        androidx.compose.foundation.layout.Box(
            modifier = androidx.compose.ui.Modifier.background(c.bg),
        ) { content() }
    }
}

/** 当前界面字体。CompositionLocal 会让字体设置页自身也在选择后立即重组生效。 */
val LocalQFont = compositionLocalOf<androidx.compose.ui.text.font.FontFamily?> { null }

/** 兼容旧调用；基础文本控件已改用 LocalQFont */
object FontHolder {
    @Volatile
    var family: androidx.compose.ui.text.font.FontFamily? = null
}
