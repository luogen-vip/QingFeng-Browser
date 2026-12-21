package com.qingfeng.browser.festival

import com.qingfeng.browser.core.Strings
import java.util.Calendar

enum class FestivalVisual(val key: String) {
    SPRING("spring"), DRAGON("dragon"), MOON("moon"), NATIONAL("national"),
    NEWYEAR("newyear"), CHRISTMAS("christmas"), AUTUMN("autumn"), DIWALI("diwali"),
    SAKURA("sakura"), GENERIC("generic");

    companion object {
        fun of(key: String?): FestivalVisual = entries.firstOrNull { it.key == key } ?: GENERIC
    }
}

sealed interface FestivalRule {
    data class Fixed(val month: Int, val day: Int) : FestivalRule
    data class Lunar(val kind: LunarKind) : FestivalRule
    data class NthWeekday(val month: Int, val dayOfWeek: Int, val n: Int) : FestivalRule
    data object Qingming : FestivalRule
}

enum class LunarKind { CNY, LANTERN, DRAGON, MID, DOUBLE }

data class Festival(
    val id: String,
    val zh: String,
    val en: String,
    val rule: FestivalRule,
    val visual: FestivalVisual,
    val greetingZh: String,
    val greetingEn: String,
    /** null 表示所有国家都显示；否则只在列出的国家显示 */
    val countries: Set<String>? = null,
    /** 节日持续天数，例如国庆 7 天、春节 7 天 */
    val span: Int = 1,
    val priority: Int = 50,
    val noteZh: String = "",
    val noteEn: String = "",
) {
    fun name(): String = if (Strings.lang.value == "zh") zh else en
    fun greeting(): String = if (Strings.lang.value == "zh") greetingZh else greetingEn
    fun note(): String = if (Strings.lang.value == "zh") noteZh else noteEn
}

data class FestivalOccurrence(
    val festival: Festival,
    val startKey: Int,
    val dateKey: Int,
    val dayIndex: Int,
    val test: Boolean = false,
) {
    fun name(): String = festival.name()
    fun greeting(): String = festival.greeting()
}

object Festivals {
    private val CN = setOf("CN")
    private val US = setOf("US")
    private val GB = setOf("GB")
    private val IN = setOf("IN")
    private val JP = setOf("JP")
    private val KR = setOf("KR")
    private val DE = setOf("DE")
    private val FR = setOf("FR")
    private val CA = setOf("CA")
    private val AU = setOf("AU")
    private val BR = setOf("BR")
    private val RU = setOf("RU")
    private val WEST = setOf("US", "GB", "DE", "FR", "CA", "AU", "BR")

    private val WESTERN_CHRISTMAS = setOf("US", "GB", "DE", "FR", "CA", "AU", "BR")

    val all: List<Festival> = listOf(
        // 全球 / 中国
        Festival("newyear", "元旦", "New Year's Day", FestivalRule.Fixed(1, 1), FestivalVisual.NEWYEAR,
            "新年快乐，愿新的一年万事顺意", "Happy New Year — may the year ahead treat you kindly", span = 1, priority = 70),
        Festival("spring", "春节", "Spring Festival", FestivalRule.Lunar(LunarKind.CNY), FestivalVisual.SPRING,
            "新春快乐，阖家团圆，万事顺意", "Happy Spring Festival — warmth, reunion and good fortune", CN, span = 7, priority = 99),
        Festival("lantern", "元宵节", "Lantern Festival", FestivalRule.Lunar(LunarKind.LANTERN), FestivalVisual.SPRING,
            "元宵节快乐，月圆人圆事事圆", "Happy Lantern Festival — may every reunion be complete", CN, priority = 82),
        Festival("qingming", "清明节", "Qingming Festival", FestivalRule.Qingming, FestivalVisual.SAKURA,
            "清明安康，慎终追远，珍惜眼前人", "Peaceful Qingming — remember, and cherish those beside you", CN, priority = 72),
        Festival("labour", "劳动节", "Labour Day", FestivalRule.Fixed(5, 1), FestivalVisual.NATIONAL,
            "劳动节快乐，向每一位努力生活的人致敬", "Happy Labour Day — respect to everyone who keeps going", CN, priority = 55),
        Festival("dragonboat", "端午节", "Dragon Boat Festival", FestivalRule.Lunar(LunarKind.DRAGON), FestivalVisual.DRAGON,
            "端午安康，粽香满屋，平安顺遂", "Happy Dragon Boat Festival — zongzi, health and peace", CN, priority = 86),
        Festival("midautumn", "中秋节", "Mid-Autumn Festival", FestivalRule.Lunar(LunarKind.MID), FestivalVisual.MOON,
            "中秋快乐，月圆人团圆，所愿皆如愿", "Happy Mid-Autumn — full moon, reunion, and wishes fulfilled", CN, priority = 92),
        Festival("national", "国庆节", "National Day", FestivalRule.Fixed(10, 1), FestivalVisual.NATIONAL,
            "国庆快乐，愿山河锦绣，家国安宁", "Happy National Day — peace and prosperity to all", CN, span = 7, priority = 90),
        Festival("double9", "重阳节", "Double Ninth Festival", FestivalRule.Lunar(LunarKind.DOUBLE), FestivalVisual.AUTUMN,
            "重阳安康，登高望远，岁岁长安", "Peaceful Double Ninth — may health stay with you", CN, priority = 60),
        Festival("children", "儿童节", "Children's Day", FestivalRule.Fixed(6, 1), FestivalVisual.GENERIC,
            "儿童节快乐，愿你永远保持好奇与热爱", "Happy Children's Day — keep your curiosity and joy", CN, priority = 45),
        Festival("teachers", "教师节", "Teachers' Day", FestivalRule.Fixed(9, 10), FestivalVisual.AUTUMN,
            "教师节快乐，感谢每一份耐心与照亮", "Happy Teachers' Day — thank you for every light you lit", CN, priority = 45),

        // 美国
        Festival("mlk", "马丁·路德·金日", "Martin Luther King Jr. Day", FestivalRule.NthWeekday(1, Calendar.MONDAY, 3), FestivalVisual.GENERIC,
            "愿公平与善意在今天被更多人看见", "May fairness and kindness be seen by more people today", US, priority = 40),
        Festival("presidents", "总统日", "Presidents' Day", FestivalRule.NthWeekday(2, Calendar.MONDAY, 3), FestivalVisual.NATIONAL,
            "总统日快乐，愿公共生活更有担当", "Happy Presidents' Day", US, priority = 35),
        Festival("memorial", "阵亡将士纪念日", "Memorial Day", FestivalRule.NthWeekday(5, Calendar.MONDAY, -1), FestivalVisual.GENERIC,
            "纪念与感恩，愿和平常伴", "Remember and give thanks — may peace endure", US, priority = 40),
        Festival("independence", "独立日", "Independence Day", FestivalRule.Fixed(7, 4), FestivalVisual.NATIONAL,
            "独立日快乐，愿自由与团结同在", "Happy Independence Day — freedom and unity", US, priority = 75),
        Festival("uslabor", "美国劳动节", "Labor Day", FestivalRule.NthWeekday(9, Calendar.MONDAY, 1), FestivalVisual.GENERIC,
            "劳动节快乐，愿你享有应得的休息", "Happy Labor Day — enjoy the rest you earned", US, priority = 40),
        Festival("columbus", "哥伦布日", "Columbus Day", FestivalRule.NthWeekday(10, Calendar.MONDAY, 2), FestivalVisual.GENERIC,
            "哥伦布日快乐，愿探索之心不灭", "Happy Columbus Day — keep exploring", US, priority = 25),
        Festival("thanksgiving", "感恩节", "Thanksgiving", FestivalRule.NthWeekday(11, Calendar.THURSDAY, 4), FestivalVisual.AUTUMN,
            "感恩节快乐，感谢生命里的每一份温暖", "Happy Thanksgiving — grateful for every warmth", US, span = 1, priority = 70),
        Festival("veterans", "退伍军人节", "Veterans Day", FestivalRule.Fixed(11, 11), FestivalVisual.GENERIC,
            "向所有服役者致敬，愿平安归家", "Honoring all who served — may they come home safe", US, priority = 45),
        Festival("halloween", "万圣节", "Halloween", FestivalRule.Fixed(10, 31), FestivalVisual.AUTUMN,
            "万圣节快乐，愿今夜充满惊喜与欢笑", "Happy Halloween — a night of surprises and laughter", US, priority = 35),
        Festival("christmas", "圣诞节", "Christmas", FestivalRule.Fixed(12, 25), FestivalVisual.CHRISTMAS,
            "圣诞快乐，愿温暖与祝福常伴", "Merry Christmas — warmth and blessings to you", WESTERN_CHRISTMAS, priority = 80),

        // 英国
        Festival("boxing", "节礼日", "Boxing Day", FestivalRule.Fixed(12, 26), FestivalVisual.CHRISTMAS,
            "节礼日快乐，愿分享带来更多快乐", "Happy Boxing Day — sharing brings more joy", GB, priority = 45),

        // 印度
        Festival("republic", "印度共和国日", "Republic Day", FestivalRule.Fixed(1, 26), FestivalVisual.NATIONAL,
            "共和国日快乐，愿团结与进步同行", "Happy Republic Day — unity and progress", IN, priority = 55),
        Festival("independence_in", "印度独立日", "Independence Day", FestivalRule.Fixed(8, 15), FestivalVisual.NATIONAL,
            "独立日快乐，愿自由与希望常在", "Happy Independence Day — freedom and hope", IN, priority = 60),
        Festival("gandhi", "甘地诞辰", "Gandhi Jayanti", FestivalRule.Fixed(10, 2), FestivalVisual.GENERIC,
            "甘地诞辰纪念日，愿和平与善意长存", "Gandhi Jayanti — peace and goodwill", IN, priority = 45),

        // 日本
        Festival("seijin", "成人日", "Coming of Age Day", FestivalRule.NthWeekday(1, Calendar.MONDAY, 2), FestivalVisual.SAKURA,
            "成人日快乐，愿新的人生阶段充满勇气", "Happy Coming of Age Day — courage for the road ahead", JP, priority = 40),
        Festival("kenkoku", "建国纪念日", "National Foundation Day", FestivalRule.Fixed(2, 11), FestivalVisual.NATIONAL,
            "建国纪念日快乐", "Happy National Foundation Day", JP, priority = 35),
        Festival("showa", "昭和日", "Showa Day", FestivalRule.Fixed(4, 29), FestivalVisual.SAKURA,
            "昭和日快乐，愿历史被温柔记住", "Happy Showa Day", JP, priority = 30),
        Festival("kenpo", "宪法纪念日", "Constitution Memorial Day", FestivalRule.Fixed(5, 3), FestivalVisual.GENERIC,
            "宪法纪念日快乐，愿权利与责任并肩", "Happy Constitution Memorial Day", JP, priority = 30),
        Festival("midori", "绿之日", "Greenery Day", FestivalRule.Fixed(5, 4), FestivalVisual.SAKURA,
            "绿之日快乐，愿自然与生活常青", "Happy Greenery Day — may nature stay green", JP, priority = 30),
        Festival("kodomo_jp", "儿童节", "Children's Day", FestivalRule.Fixed(5, 5), FestivalVisual.GENERIC,
            "儿童节快乐，愿每个孩子都被温柔以待", "Happy Children's Day — every child deserves kindness", JP, priority = 35),
        Festival("marine", "海之日", "Marine Day", FestivalRule.NthWeekday(7, Calendar.MONDAY, 3), FestivalVisual.GENERIC,
            "海之日快乐，愿夏天有风有浪有自由", "Happy Marine Day", JP, priority = 30),
        Festival("mountain", "山之日", "Mountain Day", FestivalRule.Fixed(8, 11), FestivalVisual.GENERIC,
            "山之日快乐，愿你有机会走进山海", "Happy Mountain Day", JP, priority = 30),
        Festival("respect", "敬老日", "Respect for the Aged Day", FestivalRule.NthWeekday(9, Calendar.MONDAY, 3), FestivalVisual.AUTUMN,
            "敬老日快乐，愿长辈安康，陪伴常在", "Happy Respect for the Aged Day", JP, priority = 35),
        Festival("sports", "体育日", "Sports Day", FestivalRule.NthWeekday(10, Calendar.MONDAY, 2), FestivalVisual.GENERIC,
            "体育日快乐，愿身体与心情都轻盈", "Happy Sports Day", JP, priority = 30),
        Festival("culture", "文化日", "Culture Day", FestivalRule.Fixed(11, 3), FestivalVisual.SAKURA,
            "文化日快乐，愿创造与审美常新", "Happy Culture Day", JP, priority = 30),
        Festival("thanks_jp", "勤劳感谢日", "Labour Thanksgiving Day", FestivalRule.Fixed(11, 23), FestivalVisual.AUTUMN,
            "勤劳感谢日，感谢每一份付出", "Labour Thanksgiving Day — thank you for every effort", JP, priority = 30),

        // 韩国
        Festival("seollal", "春节", "Seollal", FestivalRule.Lunar(LunarKind.CNY), FestivalVisual.SPRING,
            "春节快乐，愿新年阖家安康", "Happy Seollal — health and reunion", KR, span = 3, priority = 90),
        Festival("chuseok", "秋夕", "Chuseok", FestivalRule.Lunar(LunarKind.MID), FestivalVisual.MOON,
            "秋夕快乐，愿团圆与感恩常在", "Happy Chuseok — reunion and gratitude", KR, span = 3, priority = 90),
        Festival("children_kr", "儿童节", "Children's Day", FestivalRule.Fixed(5, 5), FestivalVisual.GENERIC,
            "儿童节快乐，愿孩子们笑得灿烂", "Happy Children's Day", KR, priority = 40),
        Festival("liberation_kr", "光复节", "Liberation Day", FestivalRule.Fixed(8, 15), FestivalVisual.NATIONAL,
            "光复节快乐，愿和平与自由长存", "Happy Liberation Day", KR, priority = 45),

        // 德国 / 法国 / 加拿大 / 澳大利亚 / 巴西 / 俄罗斯
        Festival("unity", "德国统一日", "German Unity Day", FestivalRule.Fixed(10, 3), FestivalVisual.NATIONAL,
            "德国统一日快乐，愿团结带来力量", "Happy German Unity Day", DE, priority = 50),
        Festival("mayday", "五一劳动节", "May Day", FestivalRule.Fixed(5, 1), FestivalVisual.GENERIC,
            "劳动节快乐，愿每一份劳动被尊重", "Happy May Day", DE, priority = 40),
        Festival("bastille", "法国国庆日", "Bastille Day", FestivalRule.Fixed(7, 14), FestivalVisual.NATIONAL,
            "法国国庆日快乐，愿自由平等博爱长存", "Happy Bastille Day — liberty, equality, fraternity", FR, priority = 55),
        Festival("canada", "加拿大日", "Canada Day", FestivalRule.Fixed(7, 1), FestivalVisual.NATIONAL,
            "加拿大日快乐，愿多元与友善同在", "Happy Canada Day", CA, priority = 55),
        Festival("thanks_ca", "感恩节", "Thanksgiving", FestivalRule.NthWeekday(10, Calendar.MONDAY, 2), FestivalVisual.AUTUMN,
            "感恩节快乐，感谢身边的温暖", "Happy Thanksgiving", CA, priority = 50),
        Festival("australia", "澳大利亚日", "Australia Day", FestivalRule.Fixed(1, 26), FestivalVisual.NATIONAL,
            "澳大利亚日快乐，愿阳光与友善常在", "Happy Australia Day", AU, priority = 55),
        Festival("anzac", "澳新军团日", "Anzac Day", FestivalRule.Fixed(4, 25), FestivalVisual.GENERIC,
            "澳新军团日，纪念与感恩", "Anzac Day — remembrance and gratitude", AU, priority = 45),
        Festival("br_independence", "巴西独立日", "Independence Day", FestivalRule.Fixed(9, 7), FestivalVisual.NATIONAL,
            "巴西独立日快乐，愿自由与希望常在", "Happy Independence Day", BR, priority = 55),
        Festival("victory", "胜利日", "Victory Day", FestivalRule.Fixed(5, 9), FestivalVisual.NATIONAL,
            "胜利日，愿和平与记忆长存", "Victory Day — peace and memory", RU, priority = 50),
        Festival("russia", "俄罗斯日", "Russia Day", FestivalRule.Fixed(6, 12), FestivalVisual.NATIONAL,
            "俄罗斯日快乐", "Happy Russia Day", RU, priority = 45),
    )

    fun byId(id: String): Festival? = all.firstOrNull { it.id == id }

    /** 返回今天正在过的节日；节日跨多天时 dayIndex 从 0 开始。 */
    fun current(country: String, today: Calendar = Calendar.getInstance()): FestivalOccurrence? {
        val y = today.get(Calendar.YEAR)
        val m = today.get(Calendar.MONTH) + 1
        val d = today.get(Calendar.DAY_OF_MONTH)
        val todayKey = y * 10000 + m * 100 + d
        val candidates = all.asSequence()
            .filter { f -> f.countries == null || country in f.countries }
            .mapNotNull { f ->
                val start = startKey(f, y) ?: return@mapNotNull null
                val end = endKey(start, f.span)
                if (todayKey < start || todayKey > end) return@mapNotNull null
                val idx = daysBetween(start, todayKey)
                if (idx < 0 || idx >= f.span) return@mapNotNull null
                FestivalOccurrence(f, start, todayKey, idx)
            }
            .sortedWith(compareByDescending<FestivalOccurrence> { it.festival.priority }.thenByDescending { it.festival.span })
            .toList()
        return candidates.firstOrNull()
    }

    fun occurrenceFor(id: String, day: Int = 0): FestivalOccurrence? {
        val f = byId(id) ?: return null
        val cal = Calendar.getInstance()
        val y = cal.get(Calendar.YEAR)
        val start = startKey(f, y) ?: return null
        return FestivalOccurrence(f, start, start, day, test = true)
    }

    private fun startKey(f: Festival, year: Int): Int? = when (val r = f.rule) {
        is FestivalRule.Fixed -> year * 10000 + r.month * 100 + r.day
        is FestivalRule.Lunar -> when (r.kind) {
            LunarKind.CNY -> LunarDates.get(LunarDates.CNY, year)
            LunarKind.LANTERN -> LunarDates.get(LunarDates.LANTERN, year)
            LunarKind.DRAGON -> LunarDates.get(LunarDates.DRAGON, year)
            LunarKind.MID -> LunarDates.get(LunarDates.MID, year)
            LunarKind.DOUBLE -> LunarDates.get(LunarDates.DOUBLE, year)
        }
        is FestivalRule.Qingming -> LunarDates.get(LunarDates.QINGMING, year)
        is FestivalRule.NthWeekday -> nthWeekday(year, r.month, r.dayOfWeek, r.n)
    }

    private fun nthWeekday(year: Int, month: Int, dow: Int, n: Int): Int? {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year); set(Calendar.MONTH, month - 1); set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (n > 0) {
            while (cal.get(Calendar.DAY_OF_WEEK) != dow) cal.add(Calendar.DAY_OF_MONTH, 1)
            cal.add(Calendar.DAY_OF_MONTH, (n - 1) * 7)
        } else {
            cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            while (cal.get(Calendar.DAY_OF_WEEK) != dow) cal.add(Calendar.DAY_OF_MONTH, -1)
        }
        if (cal.get(Calendar.MONTH) + 1 != month) return null
        return cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
    }

    private fun endKey(start: Int, span: Int): Int {
        if (span <= 1) return start
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, start / 10000)
            set(Calendar.MONTH, (start / 100 % 100) - 1)
            set(Calendar.DAY_OF_MONTH, start % 100)
        }
        cal.add(Calendar.DAY_OF_MONTH, span - 1)
        return cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH)
    }

    private fun daysBetween(start: Int, end: Int): Int {
        fun ordinal(key: Int): Int {
            val y = key / 10000
            val m = key / 100 % 100
            val d = key % 100
            var days = 0
            for (yy in 1 until y) days += if (isLeap(yy)) 366 else 365
            val monthDays = intArrayOf(31, if (isLeap(y)) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
            for (mm in 1 until m) days += monthDays[mm - 1]
            return days + d
        }
        return ordinal(end) - ordinal(start)
    }

    private fun isLeap(y: Int): Boolean = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
}
