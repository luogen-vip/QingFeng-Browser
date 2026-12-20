package com.qingfeng.browser.core

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 多语言。界面文字一律写成 L("中文")，英文等译文在 [Strings.parts] 中登记，
 * 缺少译文时回退到中文原文。
 */
object Strings {
    val lang = MutableStateFlow(readLang())
    private val dict = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun init() {
        lang.value = readLang()
    }

    private fun readLang(): String {
        val s = try { SettingsStore.settings.value.language } catch (_: Exception) { "zh" }
        if (s == "system") {
            val l = java.util.Locale.getDefault().language
            return if (l == "en") "en" else "zh"
        }
        return s
    }

    fun register(part: Map<String, String>) {
        dict.putAll(part)
    }

    fun t(zh: String): String {
        if (lang.value == "zh") return zh
        return dict[zh] ?: zh
    }
}

/** 取界面文字 */
fun L(zh: String): String = Strings.t(zh)
