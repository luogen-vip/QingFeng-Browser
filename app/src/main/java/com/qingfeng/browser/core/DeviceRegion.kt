package com.qingfeng.browser.core

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale
import java.util.TimeZone

/**
 * 设备所在国家/地区。
 *
 * 同步解析，App 启动时只算一次，首页不会先显示一套默认站点再换成另一套。
 * 优先级：用户手动地区 > 最近一次定位（同一时区）> 时区 > SIM 卡 > 系统语言地区 > US。
 */
object DeviceRegion {
    private const val PREFS = "device_region"
    private const val KEY_COUNTRY = "country"
    private const val KEY_TZ = "tz"
    private const val KEY_TIME = "time"

    @Volatile private var cached: String? = null

    fun init(ctx: Context) {
        cached = resolve(ctx, SettingsStore.settings.value.regionCode)
    }

    fun country(ctx: Context = App.ctx): String {
        cached?.let { return it }
        val c = resolve(ctx, SettingsStore.settings.value.regionCode)
        cached = c
        return c
    }

    fun reset(ctx: Context = App.ctx) {
        cached = resolve(ctx, SettingsStore.settings.value.regionCode)
    }

    fun resolve(ctx: Context, override: String): String {
        val manual = override.trim().uppercase(Locale.US)
        if (manual.length == 2 && manual != "ZZ") return manual
        val tz = TimeZone.getDefault().id
        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val cc = sp.getString(KEY_COUNTRY, "").orEmpty().uppercase(Locale.US)
            val savedTz = sp.getString(KEY_TZ, "").orEmpty()
            val age = System.currentTimeMillis() - sp.getLong(KEY_TIME, 0L)
            if (cc.length == 2 && savedTz == tz && age in 0..30L * 24 * 3600 * 1000) return cc
        } catch (_: Exception) { }
        timeZoneCountry(tz)?.let { return it }
        try {
            val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            val sim = (tm?.networkCountryIso ?: tm?.simCountryIso).orEmpty().uppercase(Locale.US)
            if (sim.length == 2 && sim != "ZZ") return sim
        } catch (_: Exception) { }
        val loc = Locale.getDefault().country.uppercase(Locale.US)
        return if (loc.length == 2 && loc != "ZZ") loc else "US"
    }

    /** 天气反向地理编码拿到国家后写入本地，下次启动优先使用同一时区内的真实定位结果。 */
    fun cacheFromLocation(ctx: Context, country: String) {
        val cc = country.trim().uppercase(Locale.US)
        if (cc.length != 2 || cc == "ZZ") return
        try {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_COUNTRY, cc)
                .putString(KEY_TZ, TimeZone.getDefault().id)
                .putLong(KEY_TIME, System.currentTimeMillis())
                .apply()
        } catch (_: Exception) { }
    }

    fun timeZoneCountry(id: String): String? {
        // 先处理整段 ID，避免 Europe/Paris 与 Europe/ 前缀混淆。
        val exact = mapOf(
            "Asia/Shanghai" to "CN", "Asia/Chongqing" to "CN", "Asia/Harbin" to "CN", "Asia/Urumqi" to "CN",
            "Asia/Hong_Kong" to "HK", "Asia/Macau" to "MO", "Asia/Taipei" to "TW",
            "Asia/Tokyo" to "JP", "Asia/Seoul" to "KR", "Asia/Pyongyang" to "KP",
            "Asia/Kolkata" to "IN", "Asia/Calcutta" to "IN", "Asia/Karachi" to "PK",
            "Asia/Dhaka" to "BD", "Asia/Kathmandu" to "NP", "Asia/Colombo" to "LK",
            "Asia/Dubai" to "AE", "Asia/Riyadh" to "SA", "Asia/Jerusalem" to "IL", "Asia/Tel_Aviv" to "IL",
            "Asia/Istanbul" to "TR", "Asia/Bangkok" to "TH", "Asia/Ho_Chi_Minh" to "VN",
            "Asia/Jakarta" to "ID", "Asia/Kuala_Lumpur" to "MY", "Asia/Manila" to "PH", "Asia/Singapore" to "SG",
            "Europe/London" to "GB", "Europe/Paris" to "FR", "Europe/Berlin" to "DE", "Europe/Madrid" to "ES",
            "Europe/Rome" to "IT", "Europe/Amsterdam" to "NL", "Europe/Brussels" to "BE", "Europe/Vienna" to "AT",
            "Europe/Zurich" to "CH", "Europe/Stockholm" to "SE", "Europe/Oslo" to "NO", "Europe/Copenhagen" to "DK",
            "Europe/Helsinki" to "FI", "Europe/Warsaw" to "PL", "Europe/Moscow" to "RU", "Europe/Kiev" to "UA",
            "Europe/Kyiv" to "UA", "Europe/Lisbon" to "PT", "Europe/Athens" to "GR", "Europe/Dublin" to "IE",
            "Europe/Prague" to "CZ", "Europe/Budapest" to "HU", "Europe/Bucharest" to "RO",
            "America/New_York" to "US", "America/Chicago" to "US", "America/Denver" to "US",
            "America/Los_Angeles" to "US", "America/Phoenix" to "US", "America/Anchorage" to "US",
            "Pacific/Honolulu" to "US", "America/Toronto" to "CA", "America/Vancouver" to "CA",
            "America/Edmonton" to "CA", "America/Winnipeg" to "CA", "America/Halifax" to "CA",
            "America/Mexico_City" to "MX", "America/Sao_Paulo" to "BR",
            "America/Argentina/Buenos_Aires" to "AR", "America/Santiago" to "CL",
            "America/Bogota" to "CO", "America/Lima" to "PE", "America/Caracas" to "VE",
            "Australia/Sydney" to "AU", "Australia/Melbourne" to "AU", "Australia/Brisbane" to "AU",
            "Australia/Perth" to "AU", "Australia/Adelaide" to "AU", "Australia/Darwin" to "AU",
            "Australia/Hobart" to "AU", "Pacific/Auckland" to "NZ",
            "Africa/Cairo" to "EG", "Africa/Johannesburg" to "ZA", "Africa/Lagos" to "NG",
            "Africa/Nairobi" to "KE", "Africa/Casablanca" to "MA",
        )
        exact[id]?.let { return it }
        return when {
            id.startsWith("Australia/") -> "AU"
            id.startsWith("America/Argentina/") -> "AR"
            id.startsWith("America/") -> "US"
            id.startsWith("Europe/") -> "DE"
            id.startsWith("Africa/") -> "ZA"
            else -> null
        }
    }

    /** 天气地名优先跟随所在地语言；中国固定简体中文。 */
    fun weatherTag(country: String): String = when (country.uppercase(Locale.US)) {
        "CN" -> "zh-CN"
        "HK" -> "zh-HK"
        "MO" -> "zh-MO"
        "TW" -> "zh-TW"
        "JP" -> "ja"
        "KR" -> "ko"
        "FR" -> "fr"
        "DE", "AT" -> "de"
        "ES", "MX", "AR", "CL", "CO", "PE" -> "es"
        "IT" -> "it"
        "PT", "BR" -> "pt"
        "RU" -> "ru"
        "NL" -> "nl"
        "SE" -> "sv"
        "NO" -> "nb"
        "DK" -> "da"
        "FI" -> "fi"
        "PL" -> "pl"
        "TR" -> "tr"
        "SA", "AE", "EG" -> "ar"
        "IL" -> "he"
        "TH" -> "th"
        "VN" -> "vi"
        "ID" -> "id"
        "MY" -> "ms"
        "PH" -> "fil"
        else -> if (Strings.lang.value == "zh") "zh-CN" else "en"
    }
}
