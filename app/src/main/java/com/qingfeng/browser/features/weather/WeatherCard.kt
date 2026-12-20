package com.qingfeng.browser.features.weather

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.Divider
import com.qingfeng.browser.ui.EmptyView
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.QTextField
import com.qingfeng.browser.ui.SettingGroup
import com.qingfeng.browser.ui.SettingRow
import com.qingfeng.browser.ui.Sheet
import com.qingfeng.browser.ui.SheetHeader
import com.qingfeng.browser.ui.SwitchRow
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.launch

private fun temp(v: Double?): String = if (v == null) "--" else String.format(java.util.Locale.US, "%.0f°", v)

private fun windText(v: Double?): String = if (v == null) "--" else String.format(java.util.Locale.US, "%.0f km/h", v)

/** 首页天气卡片 */
@Composable
fun WeatherCard(onRefresh: () -> Unit) {
    val c = colors()
    val st by Weather.state.collectAsState()
    val settings by App.settings.collectAsState()
    LaunchedEffect(settings.weatherUseLocation) { Weather.refreshQuietly() }

    Card(Modifier.fillMaxWidth(), onClick = { Router.push("weather") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon("location", tint = c.primary, size = 18.dp)
            Spacer(Modifier.width(4.dp))
            QText(st.city.ifBlank { L("未设置城市") }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            if (st.loading) Loading(size = 18.dp)
            else QIconButton("refresh", onRefresh, size = 32.dp, iconSize = 18.dp)
        }
        Spacer(Modifier.height(8.dp))
        if (st.currentTemp == null) {
            if (st.loading) {
                Row(verticalAlignment = Alignment.CenterVertically) { Loading(); Spacer(Modifier.width(10.dp)); QText(L("正在获取天气…"), color = c.sub, fontSize = 13.sp) }
            } else if (st.error == "nolocation" && settings.weatherUseLocation && !Weather.hasPermission()) {
                val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    if (it) Weather.refresh()
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QText(L("允许定位以显示当地天气"), color = c.sub, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    QButton(L("去授权"), { launcher.launch(Manifest.permission.ACCESS_FINE_LOCATION) }, height = 34.dp, fontSize = 13.sp, style = BtnStyle.Primary)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QText(Weather.errorMessage(st.error ?: "nolocation"), color = c.sub, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    QButton(L("重试"), onRefresh, height = 34.dp, fontSize = 13.sp)
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Weather.wmoIcon(st.code ?: 0), tint = c.warn, size = 40.dp, strokeWidth = 1.5.dp)
                Spacer(Modifier.width(10.dp))
                QText(temp(st.currentTemp), fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(12.dp))
                Column {
                    QText(Weather.wmoName(st.code ?: 0), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    QText(
                        L("最高 %s  最低 %s · 湿度 %d%% · %s").format(temp(st.high), temp(st.low), st.humidity ?: 0, windText(st.wind)),
                        color = c.sub, fontSize = 12.sp, maxLines = 2,
                    )
                }
            }
        }
    }
}

/** 城市搜索弹层 */
@Composable
fun CitySearchSheet(onDismiss: () -> Unit) {
    val c = colors()
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Weather.Place>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }

    fun search() {
        if (q.isBlank()) return
        searching = true
        AppScope.launch {
            results = Weather.searchCity(q)
            searching = false
            searched = true
        }
    }

    Sheet(onDismiss = onDismiss) {
        SheetHeader(L("选择城市"), onDismiss)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                QTextField(
                    q, { q = it }, Modifier.weight(1f), placeholder = L("输入城市名，如 广州"),
                    leadingIcon = "search", imeAction = androidx.compose.ui.text.input.ImeAction.Search, onDone = { search() },
                )
                Spacer(Modifier.width(8.dp))
                QButton(L("搜索"), { search() }, height = 44.dp, style = BtnStyle.Primary)
            }
            Spacer(Modifier.height(8.dp))
            if (searching) {
                Row(Modifier.padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) { Loading(); Spacer(Modifier.width(10.dp)); QText(L("搜索中…"), color = c.sub, fontSize = 13.sp) }
            } else if (searched && results.isEmpty()) {
                QText(L("没有找到匹配的城市"), color = c.sub, fontSize = 13.sp, modifier = Modifier.padding(vertical = 16.dp))
            }
            results.forEach { p ->
                val label = listOf(p.name, p.admin, p.country).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                Row(Modifier.fillMaxWidth().tap { Weather.setCity(label, p.lat, p.lon); onDismiss() }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon("location", tint = c.sub, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    QText(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
                }
                Divider()
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** 天气详情页 */
@Composable
fun WeatherScreen(args: Map<String, String>) {
    val c = colors()
    val st by Weather.state.collectAsState()
    val settings by App.settings.collectAsState()
    var showSearch by remember { mutableStateOf(false) }
    BackHandler { Router.pop() }
    LaunchedEffect(Unit) { Weather.refreshIfStale() }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) Weather.refresh() }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            ActionBar(L("天气"), onBack = { Router.pop() }) {
                QIconButton("refresh", { Weather.refresh() })
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    QText(st.city.ifBlank { L("未设置城市") }, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    if (st.updated > 0) QText(L("更新于 %s").format(fmtTime(st.updated)), color = c.sub, fontSize = 12.sp)
                }
                QButton(L("切换城市"), { showSearch = true }, icon = "location", height = 36.dp, fontSize = 13.sp)
            }
        }
        item {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
                when {
                    st.loading && st.currentTemp == null -> Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) { Loading() }
                    st.currentTemp == null -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        QText(Weather.errorMessage(st.error ?: "nolocation"), color = c.sub, fontSize = 14.sp)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            QButton(L("重试"), { Weather.refresh() }, style = BtnStyle.Primary)
                            if (settings.weatherUseLocation && !Weather.hasPermission()) {
                                QButton(L("授权定位"), { permLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION) })
                            }
                        }
                    }
                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Weather.wmoIcon(st.code ?: 0), tint = c.warn, size = 56.dp, strokeWidth = 1.4.dp)
                            Spacer(Modifier.width(14.dp))
                            Column {
                                QText(temp(st.currentTemp), fontSize = 40.sp, fontWeight = FontWeight.SemiBold)
                                QText(Weather.wmoName(st.code ?: 0), fontSize = 15.sp)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Divider()
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth()) {
                            InfoCell(L("最高"), temp(st.high), Modifier.weight(1f))
                            InfoCell(L("最低"), temp(st.low), Modifier.weight(1f))
                            InfoCell(L("湿度"), if (st.humidity == null) "--" else "${st.humidity}%", Modifier.weight(1f))
                            InfoCell(L("风速"), windText(st.wind), Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            SettingGroup(title = L("未来 6 天")) {
                if (st.daily.isEmpty()) QText(L("暂无预报数据"), color = c.sub, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
                st.daily.forEachIndexed { i, d ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        QText(if (i == 0) L("今天") else d.date.substring(5), fontSize = 14.sp, modifier = Modifier.width(56.dp))
                        Icon(Weather.wmoIcon(d.code), tint = c.warn, size = 22.dp, strokeWidth = 1.6.dp)
                        Spacer(Modifier.width(10.dp))
                        QText(Weather.wmoName(d.code), fontSize = 14.sp, modifier = Modifier.weight(1f))
                        QText("${temp(d.low)} / ${temp(d.high)}", color = c.sub, fontSize = 14.sp)
                    }
                }
            }
        }
        item {
            SettingGroup(title = L("设置")) {
                SwitchRow(L("使用定位"), settings.weatherUseLocation, {
                    if (it && !Weather.hasPermission()) permLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    Weather.setUseLocation(it)
                }, summary = L("开启后按当前位置显示天气；未授权或无定位结果时使用手动选择的城市"))
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                QText(L("数据来源：Open-Meteo（开放接口，每 30 分钟最多刷新一次）"), color = c.sub, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                QText("https://open-meteo.com", color = c.primary, fontSize = 12.sp, modifier = Modifier.tap { Tabs.openUrl("https://open-meteo.com", newTab = true); Router.clear() })
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showSearch) CitySearchSheet { showSearch = false }
}

@Composable
private fun InfoCell(label: String, value: String, modifier: Modifier = Modifier) {
    val c = colors()
    Column(modifier) {
        QText(label, color = c.sub, fontSize = 12.sp)
        Spacer(Modifier.height(2.dp))
        QText(value, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
