package com.qingfeng.browser

import com.qingfeng.browser.core.DeviceRegion
import com.qingfeng.browser.core.RegionPresets
import org.junit.Assert.assertEquals
import org.junit.Test

/** 地区识别与默认搜索引擎的纯逻辑测试。 */
class RegionPresetsTest {
    @Test fun timeZoneMapsToExpectedCountry() {
        assertEquals("CN", DeviceRegion.timeZoneCountry("Asia/Shanghai"))
        assertEquals("US", DeviceRegion.timeZoneCountry("America/New_York"))
        assertEquals("JP", DeviceRegion.timeZoneCountry("Asia/Tokyo"))
        assertEquals("GB", DeviceRegion.timeZoneCountry("Europe/London"))
        assertEquals("IN", DeviceRegion.timeZoneCountry("Asia/Kolkata"))
    }

    @Test fun regionHasLocalSitesAndEngine() {
        assertEquals(8, RegionPresets.quickSites("US").size)
        assertEquals(8, RegionPresets.quickSites("JP").size)
        assertEquals("baidu", RegionPresets.defaultEngineKey("CN"))
        assertEquals("yandex", RegionPresets.defaultEngineKey("RU"))
        assertEquals("naver", RegionPresets.defaultEngineKey("KR"))
        assertEquals("google", RegionPresets.defaultEngineKey("US"))
    }
}
