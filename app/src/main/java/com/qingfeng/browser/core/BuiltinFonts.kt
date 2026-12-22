package com.qingfeng.browser.core

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.qingfeng.browser.R

/**
 * 随安装包内置的字体预设。
 *
 * 设置里保存的是稳定标识（qfbuiltin:<id>），不是文件路径：
 * 用户不能通过“删除字体”误删内置字体，也不需要把字体复制到 files/fonts。
 * 手动导入字体仍然走 Files.fonts + 路径，完全不受这里影响。
 */
object BuiltinFonts {
    data class BuiltinFont(
        val id: String,
        val zhName: String,
        val enName: String,
        val resId: Int,
        /** 用于 WebView 的 @font-face 资源地址，避免把 28MB 字体再复制一份。 */
        val webPath: String,
    )

    private const val PREFIX = "qfbuiltin:"

    val ruanTang = BuiltinFont(
        id = "ruantang",
        zhName = "软糖体",
        enName = "RuanTang",
        resId = R.font.ruantang_regular,
        webPath = "https://appassets.androidplatform.net/qf/builtin/ruantang",
    )

    val all: List<BuiltinFont> = listOf(ruanTang)

    fun selection(font: BuiltinFont): String = PREFIX + font.id

    fun find(selection: String): BuiltinFont? =
        if (!selection.startsWith(PREFIX)) null
        else all.firstOrNull { it.id == selection.removePrefix(PREFIX) }

    fun displayName(font: BuiltinFont, language: String): String =
        if (language.startsWith("zh")) font.zhName else font.enName

    /** 把内置字体标识变成 Compose 可用的字体族；普通导入字体仍由调用方按文件路径处理。 */
    fun family(selection: String): FontFamily? =
        find(selection)?.let { FontFamily(Font(it.resId)) }
}
