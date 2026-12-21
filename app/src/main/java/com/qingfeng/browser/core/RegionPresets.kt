package com.qingfeng.browser.core

import java.util.Locale

/** 某个国家的常用站点。标题随界面语言变化，品牌名不强行翻译。 */
data class RegionalSite(
    val key: String,
    val zh: String,
    val en: String,
    val url: String,
) {
    fun title(): String = Strings.t(zh).ifBlank { if (Strings.lang.value == "zh") zh else en }
    fun toQuickSite(country: String): QuickSite = QuickSite(title(), url, regionalKey = "$country|$key")
}

/**
 * 按国家/地区预置首页快捷网站和默认搜索引擎。
 * 数据只影响“未自定义”的默认值；用户一旦手动增删或改默认引擎，不再覆盖。
 */
object RegionPresets {
    // 复用的常用站点
    private val google = RegionalSite("google", "谷歌", "Google", "https://www.google.com")
    private val youtube = RegionalSite("youtube", "YouTube", "YouTube", "https://www.youtube.com")
    private val facebook = RegionalSite("facebook", "Facebook", "Facebook", "https://www.facebook.com")
    private val instagram = RegionalSite("instagram", "Instagram", "Instagram", "https://www.instagram.com")
    private val x = RegionalSite("x", "X", "X", "https://x.com")
    private val github = RegionalSite("github", "GitHub", "GitHub", "https://github.com")
    private val wikipedia = RegionalSite("wikipedia", "维基百科", "Wikipedia", "https://www.wikipedia.org")
    private val reddit = RegionalSite("reddit", "Reddit", "Reddit", "https://www.reddit.com")
    private val amazon = RegionalSite("amazon", "亚马逊", "Amazon", "https://www.amazon.com")
    private val bbc = RegionalSite("bbc", "BBC", "BBC", "https://www.bbc.com")
    private val bing = RegionalSite("bing", "必应", "Bing", "https://www.bing.com")

    private val cn = listOf(
        RegionalSite("baidu", "百度", "Baidu", "https://www.baidu.com"),
        RegionalSite("bilibili", "哔哩哔哩", "Bilibili", "https://www.bilibili.com"),
        RegionalSite("taobao", "淘宝", "Taobao", "https://www.taobao.com"),
        RegionalSite("jd", "京东", "JD.com", "https://www.jd.com"),
        RegionalSite("zhihu", "知乎", "Zhihu", "https://www.zhihu.com"),
        RegionalSite("weibo", "微博", "Weibo", "https://weibo.com"),
        RegionalSite("tmall", "天猫", "Tmall", "https://www.tmall.com"),
        github,
    )
    private val us = listOf(google, youtube, amazon, reddit, x, github, wikipedia, facebook)
    private val gb = listOf(google, bbc, youtube, RegionalSite("amazon_uk", "亚马逊英国", "Amazon UK", "https://www.amazon.co.uk"), reddit, x, github, wikipedia)
    private val jp = listOf(google, youtube, RegionalSite("yahoo_jp", "雅虎日本", "Yahoo! Japan", "https://search.yahoo.co.jp"), RegionalSite("amazon_jp", "亚马逊日本", "Amazon Japan", "https://www.amazon.co.jp"), RegionalSite("rakuten", "乐天", "Rakuten", "https://www.rakuten.co.jp"), x, github, wikipedia)
    private val kr = listOf(RegionalSite("naver", "Naver", "Naver", "https://www.naver.com"), RegionalSite("daum", "Daum", "Daum", "https://www.daum.net"), youtube, google, RegionalSite("coupang", "Coupang", "Coupang", "https://www.coupang.com"), RegionalSite("kakao", "Kakao", "Kakao", "https://www.kakao.com"), github, wikipedia)
    private val india = listOf(google, youtube, RegionalSite("amazon_in", "亚马逊印度", "Amazon India", "https://www.amazon.in"), RegionalSite("flipkart", "Flipkart", "Flipkart", "https://www.flipkart.com"), reddit, x, github, wikipedia)
    private val de = listOf(google, youtube, RegionalSite("amazon_de", "亚马逊德国", "Amazon Germany", "https://www.amazon.de"), RegionalSite("spiegel", "明镜在线", "SPIEGEL", "https://www.spiegel.de"), reddit, x, github, wikipedia)
    private val fr = listOf(google, youtube, RegionalSite("amazon_fr", "亚马逊法国", "Amazon France", "https://www.amazon.fr"), RegionalSite("lemonde", "世界报", "Le Monde", "https://www.lemonde.fr"), reddit, x, github, wikipedia)
    private val ru = listOf(RegionalSite("yandex", "Yandex", "Yandex", "https://yandex.com"), RegionalSite("vk", "VK", "VK", "https://vk.com"), youtube, RegionalSite("ozon", "Ozon", "Ozon", "https://www.ozon.ru"), RegionalSite("wildberries", "Wildberries", "Wildberries", "https://www.wildberries.ru"), github, wikipedia, RegionalSite("rutube", "Rutube", "Rutube", "https://rutube.ru"))
    private val au = listOf(google, youtube, RegionalSite("abc", "ABC 新闻", "ABC News", "https://www.abc.net.au"), RegionalSite("amazon_au", "亚马逊澳洲", "Amazon Australia", "https://www.amazon.com.au"), reddit, x, github, wikipedia)
    private val ca = listOf(google, youtube, RegionalSite("cbc", "CBC", "CBC", "https://www.cbc.ca"), RegionalSite("amazon_ca", "亚马逊加拿大", "Amazon Canada", "https://www.amazon.ca"), reddit, x, github, wikipedia)
    private val br = listOf(google, youtube, RegionalSite("amazon_br", "亚马逊巴西", "Amazon Brazil", "https://www.amazon.com.br"), RegionalSite("globo", "Globo", "Globo", "https://www.globo.com"), reddit, x, github, wikipedia)
    private val mx = listOf(google, youtube, RegionalSite("amazon_mx", "亚马逊墨西哥", "Amazon Mexico", "https://www.amazon.com.mx"), RegionalSite("mercadolibre", "Mercado Libre", "Mercado Libre", "https://www.mercadolibre.com"), reddit, x, github, wikipedia)
    private val ae = listOf(google, youtube, RegionalSite("amazon_ae", "亚马逊阿联酋", "Amazon UAE", "https://www.amazon.ae"), RegionalSite("noon", "Noon", "Noon", "https://www.noon.com"), reddit, x, github, wikipedia)
    private val sa = listOf(google, youtube, RegionalSite("amazon_sa", "亚马逊沙特", "Amazon Saudi", "https://www.amazon.sa"), RegionalSite("noon", "Noon", "Noon", "https://www.noon.com"), reddit, x, github, wikipedia)
    private val tr = listOf(google, youtube, RegionalSite("trendyol", "Trendyol", "Trendyol", "https://www.trendyol.com"), RegionalSite("hepsiburada", "Hepsiburada", "Hepsiburada", "https://www.hepsiburada.com"), reddit, x, github, wikipedia)
    private val it = listOf(google, youtube, RegionalSite("amazon_it", "亚马逊意大利", "Amazon Italy", "https://www.amazon.it"), RegionalSite("repubblica", "共和报", "la Repubblica", "https://www.repubblica.it"), reddit, x, github, wikipedia)
    private val es = listOf(google, youtube, RegionalSite("amazon_es", "亚马逊西班牙", "Amazon Spain", "https://www.amazon.es"), RegionalSite("elpais", "国家报", "El País", "https://elpais.com"), reddit, x, github, wikipedia)
    private val nl = listOf(google, youtube, RegionalSite("bol", "Bol.com", "Bol.com", "https://www.bol.com"), RegionalSite("nos", "NOS", "NOS", "https://www.nos.nl"), reddit, x, github, wikipedia)
    private val se = listOf(google, youtube, RegionalSite("blocket", "Blocket", "Blocket", "https://www.blocket.se"), RegionalSite("svt", "SVT", "SVT", "https://www.svt.se"), reddit, x, github, wikipedia)
    private val no = listOf(google, youtube, RegionalSite("finn", "Finn", "Finn", "https://www.finn.no"), RegionalSite("nrk", "NRK", "NRK", "https://www.nrk.no"), reddit, x, github, wikipedia)
    private val dk = listOf(google, youtube, RegionalSite("dba", "DBA", "DBA", "https://www.dba.dk"), RegionalSite("dr", "DR", "DR", "https://www.dr.dk"), reddit, x, github, wikipedia)
    private val fi = listOf(google, youtube, RegionalSite("tori", "Tori", "Tori", "https://www.tori.fi"), RegionalSite("yle", "Yle", "Yle", "https://yle.fi"), reddit, x, github, wikipedia)
    private val pl = listOf(google, youtube, RegionalSite("allegro", "Allegro", "Allegro", "https://allegro.pl"), RegionalSite("onet", "Onet", "Onet", "https://www.onet.pl"), reddit, x, github, wikipedia)
    private val ch = listOf(google, youtube, RegionalSite("ricardo", "Ricardo", "Ricardo", "https://www.ricardo.ch"), RegionalSite("srf", "SRF", "SRF", "https://www.srf.ch"), reddit, x, github, wikipedia)
    private val at = listOf(google, youtube, RegionalSite("willhaben", "Willhaben", "Willhaben", "https://www.willhaben.at"), RegionalSite("orf", "ORF", "ORF", "https://orf.at"), reddit, x, github, wikipedia)
    private val be = listOf(google, youtube, RegionalSite("bol", "Bol.com", "Bol.com", "https://www.bol.com"), RegionalSite("rtbf", "RTBF", "RTBF", "https://www.rtbf.be"), reddit, x, github, wikipedia)
    private val ie = listOf(google, youtube, RegionalSite("amazon_uk", "亚马逊英国", "Amazon UK", "https://www.amazon.co.uk"), RegionalSite("rte", "RTÉ", "RTÉ", "https://www.rte.ie"), reddit, x, github, wikipedia)
    private val nz = listOf(google, youtube, RegionalSite("trademe", "Trade Me", "Trade Me", "https://www.trademe.co.nz"), RegionalSite("stuff", "Stuff", "Stuff", "https://www.stuff.co.nz"), reddit, x, github, wikipedia)
    private val za = listOf(google, youtube, RegionalSite("takealot", "Takealot", "Takealot", "https://www.takealot.com"), RegionalSite("news24", "News24", "News24", "https://www.news24.com"), reddit, x, github, wikipedia)
    private val ng = listOf(google, youtube, RegionalSite("jumia", "Jumia", "Jumia", "https://www.jumia.com.ng"), RegionalSite("punch", "Punch", "Punch", "https://punchng.com"), reddit, x, github, wikipedia)
    private val ke = listOf(google, youtube, RegionalSite("jumia", "Jumia", "Jumia", "https://www.jumia.co.ke"), RegionalSite("nation", "Nation", "Nation", "https://nation.africa"), reddit, x, github, wikipedia)
    private val eg = listOf(google, youtube, RegionalSite("amazon_eg", "亚马逊埃及", "Amazon Egypt", "https://www.amazon.eg"), RegionalSite("noon", "Noon", "Noon", "https://www.noon.com"), reddit, x, github, wikipedia)
    private val sg = listOf(google, youtube, RegionalSite("shopee", "Shopee", "Shopee", "https://shopee.sg"), RegionalSite("grab", "Grab", "Grab", "https://www.grab.com/sg"), reddit, github, wikipedia, RegionalSite("straitstimes", "海峡时报", "The Straits Times", "https://www.straitstimes.com"))
    private val my = listOf(google, youtube, RegionalSite("shopee", "Shopee", "Shopee", "https://shopee.com.my"), RegionalSite("lazada", "Lazada", "Lazada", "https://www.lazada.com.my"), RegionalSite("grab", "Grab", "Grab", "https://www.grab.com/my"), github, wikipedia, RegionalSite("thestar", "星报", "The Star", "https://www.thestar.com.my"))
    private val th = listOf(google, youtube, RegionalSite("shopee", "Shopee", "Shopee", "https://shopee.co.th"), RegionalSite("lazada", "Lazada", "Lazada", "https://www.lazada.co.th"), RegionalSite("grab", "Grab", "Grab", "https://www.grab.co.th"), github, wikipedia, RegionalSite("bangkokpost", "曼谷邮报", "Bangkok Post", "https://www.bangkokpost.com"))
    private val vn = listOf(google, youtube, RegionalSite("shopee", "Shopee", "Shopee", "https://shopee.vn"), RegionalSite("lazada", "Lazada", "Lazada", "https://www.lazada.vn"), RegionalSite("grab", "Grab", "Grab", "https://www.grab.com/vn"), github, wikipedia, RegionalSite("vnexpress", "VnExpress", "VnExpress", "https://vnexpress.net"))
    private val id = listOf(google, youtube, RegionalSite("shopee", "Shopee", "Shopee", "https://shopee.co.id"), RegionalSite("tokopedia", "Tokopedia", "Tokopedia", "https://www.tokopedia.com"), RegionalSite("grab", "Grab", "Grab", "https://www.grab.com/id"), github, wikipedia, RegionalSite("detik", "Detik", "Detik", "https://www.detik.com"))
    private val ph = listOf(google, youtube, RegionalSite("shopee", "Shopee", "Shopee", "https://shopee.ph"), RegionalSite("lazada", "Lazada", "Lazada", "https://www.lazada.com.ph"), RegionalSite("grab", "Grab", "Grab", "https://www.grab.com/ph"), github, wikipedia, RegionalSite("rappler", "Rappler", "Rappler", "https://www.rappler.com"))
    private val hk = listOf(google, youtube, facebook, instagram, RegionalSite("hk01", "香港01", "HK01", "https://www.hk01.com"), RegionalSite("openrice", "OpenRice", "OpenRice", "https://www.openrice.com"), github, wikipedia)
    private val mo = listOf(google, youtube, facebook, instagram, RegionalSite("macaodaily", "澳门日报", "Macao Daily", "https://www.macaodaily.com"), github, wikipedia)
    private val tw = listOf(google, youtube, facebook, instagram, RegionalSite("pchome", "PChome", "PChome", "https://www.pchome.com.tw"), RegionalSite("momo", "momo购物网", "momo", "https://www.momoshop.com.tw"), github, wikipedia)
    private val world = listOf(google, youtube, wikipedia, github, reddit, x, amazon, bbc)

    private val byCountry: Map<String, List<RegionalSite>> = mapOf(
        "CN" to cn, "US" to us, "GB" to gb, "JP" to jp, "KR" to kr, "IN" to india,
        "DE" to de, "FR" to fr, "RU" to ru, "AU" to au, "CA" to ca, "BR" to br,
        "MX" to mx, "AE" to ae, "SA" to sa, "TR" to tr, "IT" to it, "ES" to es,
        "NL" to nl, "SE" to se, "NO" to no, "DK" to dk, "FI" to fi, "PL" to pl,
        "CH" to ch, "AT" to at, "BE" to be, "IE" to ie, "NZ" to nz, "ZA" to za,
        "NG" to ng, "KE" to ke, "EG" to eg, "SG" to sg, "MY" to my, "TH" to th,
        "VN" to vn, "ID" to id, "PH" to ph, "HK" to hk, "MO" to mo, "TW" to tw,
    )

    /** 所有内置站点标题的中英对照，注册到翻译表后语言包也能改站点名称。 */
    val siteTitles: Map<String, String> by lazy {
        (byCountry.values.flatten() + world).associate { it.zh to it.en }
    }

    /** 可在设置中手动选择的地区，与内置站点表保持一致。 */
    val codes: List<String> = byCountry.keys.toList()

    fun sites(country: String): List<RegionalSite> = byCountry[country.uppercase(Locale.US)] ?: world

    fun quickSites(country: String): List<QuickSite> = sites(country).map { it.toQuickSite(country) }

    /** 只对内置地区站点按当前语言重新取标题；用户自己添加的站点保持原样。 */
    fun titleFor(site: QuickSite): String {
        if (site.regionalKey.contains('|')) {
            val country = site.regionalKey.substringBefore('|')
            val key = site.regionalKey.substringAfter('|')
            sites(country).firstOrNull { it.key == key }?.let { return it.title() }
        }
        return site.title
    }

    /** 手动添加网址时，能识别成常用站点就沿用地区站点的本地化标题。 */
    fun regionalKeyFor(url: String): String {
        val host = hostOf(url).removePrefix("www.").lowercase()
        val country = DeviceRegion.country()
        sites(country).firstOrNull { hostOf(it.url).removePrefix("www.").lowercase() == host }?.let {
            return "$country|${it.key}"
        }
        for ((c, list) in byCountry) {
            list.firstOrNull { hostOf(it.url).removePrefix("www.").lowercase() == host }?.let { return "$c|${it.key}" }
        }
        return ""
    }

    fun defaultEngineKey(country: String): String = when (country.uppercase(Locale.US)) {
        "CN" -> "baidu"
        "RU" -> "yandex"
        "KR" -> "naver"
        else -> "google"
    }

    fun regionName(code: String): String {
        val c = code.uppercase(Locale.US)
        val zh = mapOf(
            "CN" to "中国", "US" to "美国", "GB" to "英国", "JP" to "日本", "KR" to "韩国", "IN" to "印度",
            "DE" to "德国", "FR" to "法国", "RU" to "俄罗斯", "AU" to "澳大利亚", "CA" to "加拿大",
            "BR" to "巴西", "MX" to "墨西哥", "AE" to "阿联酋", "SA" to "沙特阿拉伯", "TR" to "土耳其",
            "IT" to "意大利", "ES" to "西班牙", "NL" to "荷兰", "SE" to "瑞典", "NO" to "挪威",
            "DK" to "丹麦", "FI" to "芬兰", "PL" to "波兰", "CH" to "瑞士", "AT" to "奥地利",
            "BE" to "比利时", "IE" to "爱尔兰", "NZ" to "新西兰", "ZA" to "南非", "NG" to "尼日利亚",
            "KE" to "肯尼亚", "EG" to "埃及", "SG" to "新加坡", "MY" to "马来西亚", "TH" to "泰国",
            "VN" to "越南", "ID" to "印度尼西亚", "PH" to "菲律宾", "HK" to "中国香港",
            "MO" to "中国澳门", "TW" to "中国台湾",
        )
        val en = mapOf(
            "CN" to "China", "US" to "United States", "GB" to "United Kingdom", "JP" to "Japan",
            "KR" to "South Korea", "IN" to "India", "DE" to "Germany", "FR" to "France", "RU" to "Russia",
            "AU" to "Australia", "CA" to "Canada", "BR" to "Brazil", "MX" to "Mexico",
            "AE" to "United Arab Emirates", "SA" to "Saudi Arabia", "TR" to "Türkiye", "IT" to "Italy",
            "ES" to "Spain", "NL" to "Netherlands", "SE" to "Sweden", "NO" to "Norway", "DK" to "Denmark",
            "FI" to "Finland", "PL" to "Poland", "CH" to "Switzerland", "AT" to "Austria",
            "BE" to "Belgium", "IE" to "Ireland", "NZ" to "New Zealand", "ZA" to "South Africa",
            "NG" to "Nigeria", "KE" to "Kenya", "EG" to "Egypt", "SG" to "Singapore", "MY" to "Malaysia",
            "TH" to "Thailand", "VN" to "Vietnam", "ID" to "Indonesia", "PH" to "Philippines",
            "HK" to "Hong Kong, China", "MO" to "Macao, China", "TW" to "Taiwan, China",
        )
        val zhName = zh[c] ?: c
        val enName = en[c] ?: c
        val translated = Strings.t(zhName)
        return when {
            translated != zhName -> translated
            Strings.lang.value == "zh" -> zhName
            else -> enName
        }
    }
}
