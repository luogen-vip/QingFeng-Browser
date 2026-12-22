package com.qingfeng.browser.core

/**
 * 首页快捷网站的统一读写入口。
 * 未自定义时读取当前地区推荐；一旦添加、编辑、排序或删除，就把当前地区列表
 * 实体化到设置里，后续操作都基于用户自己的列表。
 */
object QuickSites {
    fun base(s: Settings = SettingsStore.settings.value): List<QuickSite> {
        val country = if (s.regionCode == "auto" || s.regionCode.isBlank()) DeviceRegion.country() else s.regionCode.uppercase()
        return if (s.quickSitesCustomized) s.quickSites else RegionPresets.quickSites(country)
    }

    fun indexOf(s: Settings, site: QuickSite): Int =
        base(s).indexOfFirst { it.url == site.url && it.title == site.title }

    /** 添加当前网页/手动网址；地址已存在时返回 false。 */
    fun add(title: String, url: String): Boolean {
        val u = url.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        val s = SettingsStore.settings.value
        val list = base(s)
        if (list.any { it.url.trimEnd('/') == u.trimEnd('/') }) return false
        val host = hostOf(u).removePrefix("www.")
        val name = title.trim().ifBlank { host }
        val rk = RegionPresets.regionalKeyFor(u)
        SiteIconBridge.load(u)
        SettingsStore.update {
            it.copy(quickSites = list + QuickSite(name, u, regionalKey = rk), quickSitesCustomized = true)
        }
        return true
    }

    fun update(site: QuickSite, title: String, url: String): Boolean {
        val u = url.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return false
        val s = SettingsStore.settings.value
        val list = base(s)
        val i = list.indexOfFirst { it.url == site.url && it.title == site.title }
        if (i < 0) return false
        val name = title.trim().ifBlank { hostOf(u).removePrefix("www.") }
        val replaced = list.toMutableList()
        replaced[i] = QuickSite(name, u, regionalKey = RegionPresets.regionalKeyFor(u))
        SiteIconBridge.load(u)
        SettingsStore.update { it.copy(quickSites = replaced, quickSitesCustomized = true) }
        return true
    }

    fun remove(site: QuickSite) {
        val s = SettingsStore.settings.value
        val list = base(s)
        SettingsStore.update {
            it.copy(quickSites = list.filterNot { x -> x.url == site.url && x.title == site.title }, quickSitesCustomized = true)
        }
    }

    /** delta=-1 上移，+1 下移 */
    fun move(site: QuickSite, delta: Int) {
        val s = SettingsStore.settings.value
        val list = base(s).toMutableList()
        val i = list.indexOfFirst { it.url == site.url && it.title == site.title }
        val j = i + delta
        if (i < 0 || j !in list.indices) return
        val tmp = list[i]
        list[i] = list[j]
        list[j] = tmp
        SettingsStore.update { it.copy(quickSites = list, quickSitesCustomized = true) }
    }

    fun restoreRegional() {
        SettingsStore.update { it.copy(quickSites = emptyList(), quickSitesCustomized = false) }
    }
}

/** 避免 core 直接依赖 browser 包，同时保留图标预抓取。 */
private object SiteIconBridge {
    fun load(url: String) {
        runCatching { com.qingfeng.browser.browser.SiteIcon.load(url) }
    }
}
