package com.qingfeng.browser.browser

/** 网页显示滤镜：护眼灰阶 / 反色。只改根元素 filter，不重写站点自身样式。 */
object PageFilter {
    fun js(mode: String): String {
        val value = when (mode) {
            "grayscale" -> "grayscale(1)"
            "invert" -> "invert(1) hue-rotate(180deg)"
            else -> ""
        }
        return "(function(){try{document.documentElement.style.filter=${quote(value)};}catch(e){}})()"
    }

    private fun quote(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
