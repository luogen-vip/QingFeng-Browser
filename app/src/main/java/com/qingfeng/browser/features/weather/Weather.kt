package com.qingfeng.browser.features.weather

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale

data class Daily(val code: Int, val high: Double, val low: Double, val date: String)

data class WeatherState(
    val loading: Boolean = false,
    val error: String? = null,
    val city: String = "",
    val currentTemp: Double? = null,
    val code: Int? = null,
    val high: Double? = null,
    val low: Double? = null,
    val humidity: Int? = null,
    val wind: Double? = null,
    val daily: List<Daily> = emptyList(),
    val updated: Long = 0,
    val usingLocation: Boolean = false,
    val hasPermission: Boolean = false,
)

/** 天气（Open-Meteo，无需密钥） */
object Weather {
    private const val REFRESH_INTERVAL = 30 * 60 * 1000L
    private val _state = MutableStateFlow(WeatherState())
    val state: StateFlow<WeatherState> = _state

    private fun L0(zh: String) = com.qingfeng.browser.core.L(zh)

    fun init(ctx: Context) {
        val sp = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE)
        val cached = sp.getString("cache", null)
        val tagNow = com.qingfeng.browser.core.DeviceRegion.weatherTag(com.qingfeng.browser.core.DeviceRegion.country())
        if (cached != null) {
            try {
                val o = JSONObject(cached)
                // 地名语言变化后旧缓存不再沿用，避免重启后仍显示上一种语言的地名。
                if (o.optString("tag").isNotBlank() && o.optString("tag") != tagNow) return
                _state.value = WeatherState(
                    city = o.optString("city"),
                    currentTemp = o.optDouble("temp", Double.NaN).takeIf { !it.isNaN() },
                    code = if (o.isNull("code")) null else o.optInt("code"),
                    high = o.optDouble("high", Double.NaN).takeIf { !it.isNaN() },
                    low = o.optDouble("low", Double.NaN).takeIf { !it.isNaN() },
                    humidity = if (o.isNull("humidity")) null else o.optInt("humidity"),
                    wind = o.optDouble("wind", Double.NaN).takeIf { !it.isNaN() },
                    daily = o.optJSONArray("daily")?.let { a ->
                        (0 until a.length()).map { i ->
                            val d = a.getJSONObject(i)
                            Daily(d.optInt("code"), d.optDouble("high"), d.optDouble("low"), d.optString("date"))
                        }
                    } ?: emptyList(),
                    updated = o.optLong("updated"),
                )
            } catch (_: Exception) {
            }
        }
    }

    fun hasPermission(ctx: Context = App.ctx): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** 距上次成功刷新不足 30 分钟时不重复请求 */
    fun refreshIfStale() {
        if (System.currentTimeMillis() - _state.value.updated < REFRESH_INTERVAL) return
        refresh()
    }

    fun refresh() {
        AppScope.launch {
            _state.value = _state.value.copy(loading = true, error = null, hasPermission = hasPermission())
            val s = App.settings.value
            var lat: Double? = null
            var lon: Double? = null
            var useLoc = false
            if (s.weatherUseLocation && hasPermission()) {
                val loc = locate()
                if (loc != null) {
                    lat = loc.latitude; lon = loc.longitude; useLoc = true
                }
            }
            if (lat == null) {
                // 定位不可用：回退到手动城市
                if (s.weatherLat != 0.0 || s.weatherLon != 0.0) {
                    lat = s.weatherLat; lon = s.weatherLon
                }
            }
            if (lat == null) {
                _state.value = _state.value.copy(loading = false, error = "nolocation")
                return@launch
            }
            val result = fetch(lat!!, lon!!, useLoc)
            result.fold(
                onSuccess = { st -> _state.value = st },
                onFailure = { e ->
                    _state.value = _state.value.copy(loading = false, error = e.message ?: "network")
                },
            )
        }
    }

    /** 用户选择城市 */
    fun setCity(name: String, lat: Double, lon: Double) {
        SettingsStore.update { it.copy(weatherCity = name, weatherLat = lat, weatherLon = lon, weatherUseLocation = false) }
        refresh()
    }

    /** 超过 30 分钟未刷新时后台刷新（不显示加载状态） */
    fun refreshQuietly() {
        if (System.currentTimeMillis() - _state.value.updated >= REFRESH_INTERVAL) refresh()
    }

    /** 优先用刚缓存的定位；没有缓存时请求一次当前定位，避免首次打开永远显示“无法定位”。 */
    private suspend fun locate(): Location? {
        val last = withContext(Dispatchers.IO) { lastLocation() }
        if (last != null && System.currentTimeMillis() - last.time < 10 * 60_000L) return last
        val lm = App.ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return last
        return suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            var finished = false
            lateinit var listener: LocationListener
            fun finish(loc: Location?) {
                if (finished) return
                finished = true
                try { lm.removeUpdates(listener) } catch (_: Exception) { }
                handler.removeCallbacksAndMessages(null)
                if (cont.isActive) cont.resume(loc ?: last)
            }
            listener = object : LocationListener {
                override fun onLocationChanged(location: Location) = finish(location)
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) { }
                override fun onProviderEnabled(provider: String) { }
                override fun onProviderDisabled(provider: String) { }
            }
            try {
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, listener, Looper.getMainLooper())
                }
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(LocationManager.GPS_PROVIDER, listener, Looper.getMainLooper())
                }
                handler.postDelayed({ finish(last) }, 5000)
            } catch (_: Exception) {
                finish(last)
            }
            cont.invokeOnCancellation { finish(last) }
        }
    }

    private fun lastLocation(): Location? {
        val lm = App.ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        var best: Location? = null
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            try {
                if (!lm.isProviderEnabled(p)) continue
                val l = lm.getLastKnownLocation(p) ?: continue
                if (best == null || l.time > best.time) best = l
            } catch (_: Exception) {
            }
        }
        return best
    }

    private suspend fun fetch(lat: Double, lon: Double, useLoc: Boolean): Result<WeatherState> = withContext(Dispatchers.IO) {
        try {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=6"
            val o = JSONObject(get(url) ?: return@withContext Result.failure(IllegalStateException("network")))
            val cur = o.optJSONObject("current") ?: return@withContext Result.failure(IllegalStateException("parse"))
            val d = o.optJSONObject("daily")
            val codes = d?.optJSONArray("weather_code")
            val maxs = d?.optJSONArray("temperature_2m_max")
            val mins = d?.optJSONArray("temperature_2m_min")
            val dates = d?.optJSONArray("time")
            val daily = ArrayList<Daily>()
            if (codes != null && maxs != null && mins != null && dates != null) {
                for (i in 0 until codes.length()) {
                    daily.add(Daily(codes.optInt(i, -1), maxs.optDouble(i, 0.0), mins.optDouble(i, 0.0), dates.optString(i)))
                }
            }
            var city = App.settings.value.weatherCity
            if (useLoc) {
                val name = reverseGeocode(lat, lon)
                if (name != null) city = name
            }
            if (city.isBlank()) city = String.format(Locale.US, "%.2f, %.2f", lat, lon)
            val st = WeatherState(
                loading = false, error = null, city = city,
                currentTemp = cur.optDouble("temperature_2m", Double.NaN).takeIf { !it.isNaN() },
                code = if (cur.isNull("weather_code")) null else cur.optInt("weather_code"),
                high = daily.firstOrNull()?.high, low = daily.firstOrNull()?.low,
                humidity = if (cur.isNull("relative_humidity_2m")) null else cur.optInt("relative_humidity_2m"),
                wind = cur.optDouble("wind_speed_10m", Double.NaN).takeIf { !it.isNaN() },
                daily = daily, updated = System.currentTimeMillis(),
                usingLocation = useLoc, hasPermission = hasPermission(),
            )
            saveCache(st)
            Result.success(st)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun saveCache(st: WeatherState) {
        try {
            val o = JSONObject()
            o.put("city", st.city).put("temp", st.currentTemp ?: JSONObject.NULL).put("code", st.code ?: JSONObject.NULL)
            o.put("high", st.high ?: JSONObject.NULL).put("low", st.low ?: JSONObject.NULL)
            o.put("humidity", st.humidity ?: JSONObject.NULL).put("wind", st.wind ?: JSONObject.NULL)
            o.put("updated", st.updated)
            o.put("tag", com.qingfeng.browser.core.DeviceRegion.weatherTag(com.qingfeng.browser.core.DeviceRegion.country()))
            val a = org.json.JSONArray()
            st.daily.forEach { d ->
                a.put(JSONObject().put("code", d.code).put("high", d.high).put("low", d.low).put("date", d.date))
            }
            o.put("daily", a)
            App.ctx.getSharedPreferences("weather", Context.MODE_PRIVATE).edit().putString("cache", o.toString()).apply()
        } catch (_: Exception) {
        }
    }

    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", Http.ua()).build()
        return try {
            Http.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) null else r.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    data class Place(val name: String, val admin: String, val country: String, val lat: Double, val lon: Double)

    suspend fun searchCity(q: String): List<Place> = withContext(Dispatchers.IO) {
        val query = q.trim()
        if (query.isEmpty()) return@withContext emptyList()
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=" + java.net.URLEncoder.encode(query, "UTF-8") +
            "&count=8&language=" + com.qingfeng.browser.core.DeviceRegion.weatherTag(com.qingfeng.browser.core.DeviceRegion.country()).substringBefore('-') + "&format=json"
        val o = try {
            JSONObject(get(url) ?: return@withContext emptyList())
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        val arr = o.optJSONArray("results") ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            Place(r.optString("name"), r.optString("admin1"), r.optString("country"), r.optDouble("latitude"), r.optDouble("longitude"))
        }
    }

    /** 反向地理编码：城市名，失败返回 null */
    private fun reverseGeocode(lat: Double, lon: Double): String? {
        // 中国固定简体中文；其他地区按所在国家语言取地名，避免海外仍显示拼音或中文。
        val preferred = com.qingfeng.browser.core.DeviceRegion.weatherTag(com.qingfeng.browser.core.DeviceRegion.country())
        val url = "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=$lat&longitude=$lon&localityLanguage=$preferred"
        return try {
            // 接口不可用（限流/无网络/返回空）时，直接用 Nominatim 的同语言结果兜底。
            val o = JSONObject(get(url) ?: return nominatim(lat, lon, preferred))
            val city = o.optString("city").ifBlank { o.optString("locality") }
            val sub = o.optString("principalSubdivision")
            val country = o.optString("countryCode")
            com.qingfeng.browser.core.DeviceRegion.cacheFromLocation(App.ctx, country)
            val cn = country.equals("CN", true)
            val chinese = (city + sub).any { it.code in 0x4E00..0x9FFF }
            if (cn && !chinese) {
                // 少数网络/系统语言环境下接口仍返回拼音，改用 Nominatim 的中文结果。
                nominatim(lat, lon, "zh-CN")?.let { return it }
            }
            when {
                cn && city.isNotBlank() && sub.isNotBlank() -> {
                    val a = sub.removeSuffix("省").removeSuffix("市").removeSuffix("自治区")
                    val b = city.removeSuffix("市").removeSuffix("地区")
                    if (b.startsWith(a)) b else a + b
                }
                city.isNotBlank() && sub.isNotBlank() && !city.startsWith(sub) -> "$city, $sub"
                city.isNotBlank() -> city
                sub.isNotBlank() -> sub
                else -> o.optString("locality").ifBlank { null }
            }
        } catch (_: Exception) {
            nominatim(lat, lon, preferred)
        }
    }

    private fun nominatim(lat: Double, lon: Double, tag: String): String? {
        return try {
            val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=$lat&lon=$lon&accept-language=$tag"
            val o = JSONObject(get(url) ?: return null)
            val a = o.optJSONObject("address") ?: return null
        val city = listOf("city", "town", "county", "village", "municipality")
            .map { a.optString(it) }.firstOrNull { it.isNotBlank() } ?: ""
        val state = a.optString("state")
        val text = when {
            !tag.startsWith("zh") && city.isNotBlank() && state.isNotBlank() -> "$city, $state"
            state.isNotBlank() && city.isNotBlank() && !city.startsWith(state.removeSuffix("省").removeSuffix("市")) ->
                state.removeSuffix("省").removeSuffix("市") + city.removeSuffix("市")
            city.isNotBlank() -> city.removeSuffix("市")
            else -> a.optString("display_name")
        }
            text.takeIf { it.isNotBlank() && (!tag.startsWith("zh") || it.any { ch -> ch.code in 0x4E00..0x9FFF }) }
        } catch (_: Exception) {
            null
        }
    }

    fun wmoName(code: Int): String = when (code) {
        0 -> L0("晴")
        1 -> L0("大致晴朗")
        2 -> L0("多云")
        3 -> L0("阴")
        45, 48 -> L0("雾")
        51, 53, 55 -> L0("毛毛雨")
        56, 57 -> L0("冻毛毛雨")
        61 -> L0("小雨")
        63 -> L0("中雨")
        65 -> L0("大雨")
        66, 67 -> L0("冻雨")
        71, 73, 75, 77 -> L0("雪")
        80, 81, 82 -> L0("阵雨")
        85, 86 -> L0("阵雪")
        95 -> L0("雷暴")
        96, 99 -> L0("雷暴伴冰雹")
        else -> L0("未知")
    }

    fun wmoIcon(code: Int): String = when (code) {
        0 -> "sun"
        1, 2 -> "cloud"
        3 -> "cloud"
        45, 48 -> "fog"
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> "rain"
        71, 73, 75, 77, 85, 86 -> "snow"
        95, 96, 99 -> "thunder"
        else -> "cloud"
    }

    /** 语言切换后地名缓存失效，立即按新语言重新取一次。 */
    fun onLanguageChanged() {
        try {
            App.ctx.getSharedPreferences("weather", Context.MODE_PRIVATE).edit().remove("cache").apply()
        } catch (_: Exception) { }
        _state.value = _state.value.copy(city = "")
        refresh()
    }

    /** 是否使用定位 */
    fun setUseLocation(on: Boolean) {
        SettingsStore.update { it.copy(weatherUseLocation = on) }
        refresh()
    }

    fun errorMessage(code: String): String = when (code) {
        "nolocation" -> L0("尚未获取位置：请允许定位权限，或在下方选择城市")
        "parse" -> L0("天气数据格式异常")
        else -> L0("网络不可用，请稍后重试")
    }
}
