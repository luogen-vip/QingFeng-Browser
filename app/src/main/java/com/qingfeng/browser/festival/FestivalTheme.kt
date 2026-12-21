package com.qingfeng.browser.festival

import androidx.compose.ui.graphics.Color
import com.qingfeng.browser.ui.theme.C

/**
 * 节日配色。只改主色、页面底色、栏底色与标签底色，文字/卡片/分隔线仍沿用基础主题，
 * 既能让用户明显看到节日皮肤，又不会出现深色模式文字看不清的问题。
 */
object FestivalTheme {
    private data class P(
        val lightPrimary: Long, val lightBg: Long, val lightBar: Long, val lightChip: Long,
        val darkPrimary: Long, val darkBg: Long, val darkBar: Long, val darkChip: Long,
    )

    private val p = mapOf(
        FestivalVisual.SPRING to P(0xFFD9363E, 0xFFFFF3F1, 0xFFFFFAF8, 0xFFFBE3DF, 0xFFFF7A75, 0xFF1C1113, 0xFF271619, 0xFF3A2024),
        FestivalVisual.DRAGON to P(0xFF0E8A86, 0xFFF0FBFA, 0xFFF8FFFE, 0xFFDDF4F1, 0xFF52D6CF, 0xFF071A1A, 0xFF0D2424, 0xFF143434),
        FestivalVisual.MOON to P(0xFFB98224, 0xFFFFF8EC, 0xFFFFFCF5, 0xFFF5E8CC, 0xFFE7B85B, 0xFF1B150B, 0xFF241D10, 0xFF352A17),
        FestivalVisual.NATIONAL to P(0xFFC8332F, 0xFFFFF3F0, 0xFFFFFAF7, 0xFFF8DFD9, 0xFFFF7A6E, 0xFF1B0F0F, 0xFF251515, 0xFF3A1E1D),
        FestivalVisual.NEWYEAR to P(0xFFB8860B, 0xFFFFFAEA, 0xFFFFFDF4, 0xFFF7ECCB, 0xFFE6B84A, 0xFF191506, 0xFF211B0A, 0xFF31280F),
        FestivalVisual.CHRISTMAS to P(0xFF187A4E, 0xFFF1FBF6, 0xFFF9FFFC, 0xFFDDF3E7, 0xFF4FD69B, 0xFF071A12, 0xFF0C2419, 0xFF123325),
        FestivalVisual.AUTUMN to P(0xFFB85A12, 0xFFFFF6EC, 0xFFFFFBF5, 0xFFF7E5D2, 0xFFF09A4A, 0xFF1C1208, 0xFF26190C, 0xFF382512),
        FestivalVisual.DIWALI to P(0xFFB33A78, 0xFFFFF4FA, 0xFFFFFBFD, 0xFFF8E1ED, 0xFFF07AB8, 0xFF1D0C16, 0xFF27121E, 0xFF3A1A2B),
        FestivalVisual.SAKURA to P(0xFFC04C73, 0xFFFFF5F8, 0xFFFFFBFD, 0xFFF9E1E9, 0xFFF28BB0, 0xFF1D1015, 0xFF26151B, 0xFF3A2028),
        FestivalVisual.GENERIC to P(0xFF2F6BFF, 0xFFF4F6F8, 0xFFFFFFFF, 0xFFEDF1F7, 0xFF5B8CFF, 0xFF111317, 0xFF1A1D22, 0xFF2A3039),
    )

    fun apply(base: C, visual: FestivalVisual?, dark: Boolean): C {
        val v = visual ?: return base
        val x = p[v] ?: return base
        return if (dark) base.copy(
            primary = Color(x.darkPrimary), bg = Color(x.darkBg), bar = Color(x.darkBar), chip = Color(x.darkChip),
        ) else base.copy(
            primary = Color(x.lightPrimary), bg = Color(x.lightBg), bar = Color(x.lightBar), chip = Color(x.lightChip),
        )
    }
}
