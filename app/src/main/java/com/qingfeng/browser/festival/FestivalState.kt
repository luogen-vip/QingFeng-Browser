package com.qingfeng.browser.festival

import android.content.pm.ApplicationInfo
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.SettingsStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** 当前节日状态：主题、背景、图标与祝福弹窗都从这里读取。 */
object FestivalState {
    val active = MutableStateFlow<FestivalOccurrence?>(null)
    val greeting = MutableStateFlow<FestivalOccurrence?>(null)
    private var started = false
    private var lastDayKey = ""

    fun start() {
        refresh(true)
        if (started) return
        started = true
        // 精确等到下一个本地 00:00 再切换，跨年/节日第一秒即生效，不靠轮询延迟。
        AppScope.launch {
            while (true) {
                val cal = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 200)
                }
                val wait = (cal.timeInMillis - System.currentTimeMillis()).coerceIn(1_000L, 93_600_000L)
                delay(wait)
                if (dayKey() != lastDayKey) refresh(true)
            }
        }
    }

    fun refresh(showGreeting: Boolean = true) {
        val s = SettingsStore.settings.value
        if (!s.festivalEnabled) {
            active.value = null
            greeting.value = null
            return
        }
        lastDayKey = dayKey()
        val override = s.festivalTestId
        val debuggable = (App.ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val occ = if (debuggable && override.isNotBlank()) {
            Festivals.occurrenceFor(override)
        } else {
            Festivals.current(country())
        }
        active.value = occ
        if (showGreeting && occ != null) {
            val key = occ.festival.id + "@" + occ.startKey
            // 测试版强制预览时每次都要弹祝福，便于逐项检查。
            if (debuggable && override.isNotBlank()) {
                greeting.value = occ
            } else if (s.lastFestivalGreeted != key) {
                // 弹窗一出现就持久化“已祝福”，不再等用户点按钮。
                // 否则用户预览后直接切到别的 App/杀进程，回来会重复弹一次。
                SettingsStore.update { it.copy(lastFestivalGreeted = key) }
                greeting.value = occ
            }
        }
    }

    fun dismissGreeting() {
        greeting.value?.let { occ ->
            val key = occ.festival.id + "@" + occ.startKey
            SettingsStore.update { it.copy(lastFestivalGreeted = key) }
        }
        greeting.value = null
    }

    fun country(): String {
        val s = SettingsStore.settings.value
        if (s.festivalCountry != "auto" && s.festivalCountry.isNotBlank()) return s.festivalCountry.uppercase(Locale.US)
        val tz = TimeZone.getDefault().id
        return when {
            tz.startsWith("Asia/Shanghai") || tz.startsWith("Asia/Chongqing") || tz.startsWith("Asia/Urumqi") || tz.startsWith("Asia/Harbin") -> "CN"
            tz.startsWith("Asia/Kolkata") || tz.startsWith("Asia/Calcutta") -> "IN"
            tz.startsWith("Asia/Tokyo") -> "JP"
            tz.startsWith("Asia/Seoul") -> "KR"
            tz.startsWith("Europe/London") -> "GB"
            tz.startsWith("Europe/Berlin") -> "DE"
            tz.startsWith("Europe/Paris") -> "FR"
            tz.startsWith("Europe/Moscow") -> "RU"
            tz.startsWith("America/Toronto") || tz.startsWith("America/Vancouver") -> "CA"
            tz.startsWith("America/Sao_Paulo") -> "BR"
            tz.startsWith("America/") -> "US"
            tz.startsWith("Australia/") -> "AU"
            else -> Locale.getDefault().country.uppercase(Locale.US).ifBlank { "US" }
        }
    }

    fun countryName(code: String): String = when (code) {
        "CN" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "中国" else "China"
        "US" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "美国" else "United States"
        "GB" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "英国" else "United Kingdom"
        "IN" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "印度" else "India"
        "JP" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "日本" else "Japan"
        "KR" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "韩国" else "South Korea"
        "DE" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "德国" else "Germany"
        "FR" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "法国" else "France"
        "CA" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "加拿大" else "Canada"
        "AU" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "澳大利亚" else "Australia"
        "BR" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "巴西" else "Brazil"
        "RU" -> if (com.qingfeng.browser.core.Strings.lang.value == "zh") "俄罗斯" else "Russia"
        else -> code
    }

    private fun dayKey(): String {
        val c = Calendar.getInstance()
        return "${c.get(Calendar.YEAR)}-${c.get(Calendar.MONTH) + 1}-${c.get(Calendar.DAY_OF_MONTH)}"
    }
}
