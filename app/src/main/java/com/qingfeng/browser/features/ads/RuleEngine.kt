package com.qingfeng.browser.features.ads

import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Adblock 规则匹配引擎。加载完成后不可变、线程安全（正则按需编译并缓存）。
 *
 * 索引：
 *  - `||host^`（无选项）进入域名集合，匹配时检查请求主机的每一段后缀；
 *  - 其它规则按关键字索引：取规则文本中最长的字母数字片段的前 8 个字符作为关键字，
 *    查询时对 URL 中每个片段的各个前缀查表；
 *  - 提取不到关键字的规则（短规则、正则规则）进入通用列表逐条匹配。
 */
internal class RuleEngine private constructor(
    private val domainSet: Set<String>,
    private val keywordIndex: Map<String, List<Rule>>,
    private val generic: List<Rule>,
) {
    internal class Rule(
        val types: Int,
        /** 0 不限，1 要求第三方，-1 要求第一方 */
        val third: Int,
        val domains: List<String>,
        val negDomains: List<String>,
        val exception: Boolean,
        val matcher: Matcher,
        val keyword: String?,
    )

    /** @param url 小写化的完整地址；@param path 小写化的 path+query */
    internal fun interface Matcher {
        fun matches(url: String, path: String): Boolean
    }

    fun matchAny(host: String): Boolean {
        val labels = host.split('.')
        for (i in labels.indices) {
            if (domainSet.contains(labels.subList(i, labels.size).joinToString("."))) return true
        }
        return false
    }

    fun matches(
        url: String,
        host: String,
        pageHost: String,
        typeBit: Int,
        thirdParty: Boolean,
        path: String,
    ): Boolean {
        if (host.isNotEmpty() && matchAny(host)) return true
        val lower = url.lowercase()
        val checked = HashSet<Rule>()
        fun test(r: Rule): Boolean {
            if (!checked.add(r)) return false
            if (r.types != 0 && (r.types and typeBit) == 0) return false
            if (r.third == 1 && !thirdParty) return false
            if (r.third == -1 && thirdParty) return false
            if (r.domains.isNotEmpty() || r.negDomains.isNotEmpty()) {
                if (r.negDomains.any { pageHost == it || pageHost.endsWith(".$it") }) return false
                if (r.domains.isNotEmpty() && r.domains.none { pageHost == it || pageHost.endsWith(".$it") }) return false
            }
            return r.matcher.matches(lower, path)
        }
        for (m in TOKEN.findAll(lower)) {
            val t = m.value
            val max = minOf(KEY_LEN, t.length)
            for (n in 1..max) {
                val list = keywordIndex[t.substring(0, n)] ?: continue
                for (r in list) if (test(r)) return true
            }
        }
        for (r in generic) if (test(r)) return true
        return false
    }

    companion object {
        const val T_SCRIPT = 1
        const val T_IMAGE = 2
        const val T_CSS = 4
        const val T_OBJECT = 8
        const val T_SUB = 16
        const val T_DOC = 32
        const val T_MEDIA = 64
        const val T_FONT = 128
        const val T_XHR = 256
        const val T_WS = 512
        const val T_OTHER = 1024
        const val T_POPUP = 2048

        private val TOKEN = Regex("[a-z0-9%][a-z0-9_%\\-]{2,}")
        private const val KEY_LEN = 8
        private val DOM_RE = Regex("^\\|\\|([a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+)\\^?$")
        private val OPT_TAIL = Regex("^[A-Za-z0-9~_,.=|\\-]+$")
        private val NEVER = Pattern.compile("(?!x)x")
        private val patternCache = ConcurrentHashMap<String, Pattern>()

        fun typeBit(resourceType: String): Int = when (resourceType) {
            "script" -> T_SCRIPT
            "image" -> T_IMAGE
            "stylesheet" -> T_CSS
            "font" -> T_FONT
            "sub_frame" -> T_SUB
            "main_frame" -> T_DOC
            "media" -> T_MEDIA
            "xmlhttprequest" -> T_XHR
            "websocket" -> T_WS
            "other" -> T_OTHER
            else -> T_OTHER
        }

        fun isThirdParty(reqHost: String, pageHost: String): Boolean {
            if (reqHost.isEmpty() || pageHost.isEmpty()) return false
            if (reqHost == pageHost) return false
            return !(reqHost.endsWith(".$pageHost") || pageHost.endsWith(".$reqHost"))
        }

        /** 请求地址小写化后的 path + query */
        fun lowerPath(url: String): String {
            val schemeEnd = url.indexOf("://")
            val start = if (schemeEnd < 0) 0 else url.indexOf('/', schemeEnd + 3)
            return if (start < 0) "/" else url.substring(start).lowercase()
        }

        /**
         * 把规则体编译成正则：`*`→`.*`，`^`→分隔符或结尾，起始 `|`→`^`，`||`→协议+域名开头，结尾 `|`→`$`。
         * 不以 `|` 开头的规则可在地址任意位置匹配。
         */
        fun toRegex(body: String): Pattern? {
            val sb = StringBuilder()
            val n = body.length
            var i = 0
            if (body.startsWith("||")) {
                sb.append("^[a-z][a-z0-9+\\-]*://(?:[a-z0-9_\\-]+\\.)*")
                i = 2
            } else if (body.startsWith("|")) {
                sb.append('^')
                i = 1
            }
            while (i < n) {
                val ch = body[i]
                when {
                    ch == '^' -> { sb.append("(?:[^a-zA-Z0-9_.%-]|$)"); i++ }
                    ch == '*' -> { sb.append(".*"); i++ }
                    ch == '|' && i == n - 1 -> { sb.append('$'); i++ }
                    else -> {
                        var j = i
                        while (j < n) {
                            val c = body[j]
                            if (c == '^' || c == '*' || (c == '|' && j == n - 1)) break
                            j++
                        }
                        val lit = body.substring(i, j)
                        if (lit.contains("\\E")) return null
                        sb.append("\\Q").append(lit).append("\\E")
                        i = j
                    }
                }
            }
            return try {
                Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE)
            } catch (_: Exception) {
                null
            }
        }

        private fun patternFor(body: String): Pattern = patternCache.getOrPut(body) {
            if (patternCache.size > 80000) patternCache.clear()
            toRegex(body) ?: NEVER
        }

        private fun splitOptions(line: String): Pair<String, List<String>> {
            var idx = line.lastIndexOf('$')
            while (idx > 0) {
                val rest = line.substring(idx + 1)
                if (OPT_TAIL.matches(rest) && !rest.all { it.isDigit() } && rest.any { it.isLetter() }) {
                    return line.substring(0, idx) to rest.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                }
                idx = line.lastIndexOf('$', idx - 1)
            }
            return line to emptyList()
        }

        fun parse(lineRaw: String): Rule? {
            var line = lineRaw.trim()
            if (line.isEmpty() || line[0] == '!' || line[0] == '[') return null
            if (line.contains("##") || line.contains("#@#") || line.contains("#?#") || line.contains("#$#")) return null
            var exception = false
            if (line.startsWith("@@")) {
                exception = true
                line = line.substring(2)
            }
            if (line.isEmpty()) return null
            val (body, opts) = splitOptions(line)
            if (body.isEmpty()) return null
            var types = 0
            var third = 0
            val domains = ArrayList<String>()
            val negDomains = ArrayList<String>()
            for (o in opts) {
                val eq = o.indexOf('=')
                if (eq >= 0) {
                    if (o.substring(0, eq) != "domain") return null
                    o.substring(eq + 1).split('|').forEach { d ->
                        val t = d.trim().lowercase()
                        when {
                            t.startsWith("~") -> negDomains.add(t.substring(1))
                            t.isNotEmpty() -> domains.add(t)
                        }
                    }
                    continue
                }
                val neg = o.startsWith("~")
                val name = if (neg) o.substring(1) else o
                when (name) {
                    "third-party", "3p" -> third = if (neg) 1 else -1
                    "first-party", "1p" -> third = if (neg) -1 else 1
                    "script" -> types = types or T_SCRIPT
                    "image" -> types = types or T_IMAGE
                    "stylesheet" -> types = types or T_CSS
                    "object", "object-subrequest" -> types = types or T_OBJECT
                    "subdocument" -> types = types or T_SUB
                    "document" -> types = types or T_DOC
                    "media" -> types = types or T_MEDIA
                    "font" -> types = types or T_FONT
                    "xmlhttprequest" -> types = types or T_XHR
                    "websocket" -> types = types or T_WS
                    "other", "ping" -> types = types or T_OTHER
                    "popup" -> types = types or T_POPUP
                    "match-case", "important", "network", "~match-case", "~important", "~network" -> { }
                    else -> return null
                }
            }
            val lower = body.lowercase()
            // 正则规则 /.../
            if (body.length > 2 && body.startsWith('/') && body.endsWith('/')) {
                val p = try {
                    Pattern.compile(body.substring(1, body.length - 1), Pattern.CASE_INSENSITIVE)
                } catch (_: Exception) {
                    return null
                }
                val kw = keywordOf(body.substring(1, body.length - 1))
                return Rule(types, third, domains, negDomains, exception, Matcher { u, _ -> p.matcher(u).find() }, kw)
            }
            val p = patternFor(lower)
            val pathOnly = body.startsWith("/")
            val matcher = if (pathOnly) Matcher { _, path -> p.matcher(path).find() }
            else Matcher { u, _ -> p.matcher(u).find() }
            return Rule(types, third, domains, negDomains, exception, matcher, keywordOf(lower))
        }

        private fun keywordOf(lower: String): String? {
            var best = ""
            for (m in TOKEN.findAll(lower)) {
                if (m.value.length > best.length) best = m.value
            }
            return if (best.isEmpty()) null else best.take(KEY_LEN)
        }

        fun build(lines: Sequence<String>): RuleEngine {
            val domains = HashSet<String>()
            val index = HashMap<String, MutableList<Rule>>()
            val generic = ArrayList<Rule>()
            for (l in lines) {
                val r = parse(l) ?: continue
                if (!r.exception && r.types == 0 && r.third == 0 && r.domains.isEmpty() && r.negDomains.isEmpty()) {
                    val m = DOM_RE.matchEntire(l.trim().lowercase())
                    if (m != null) {
                        domains.add(m.groupValues[1])
                        continue
                    }
                }
                val k = r.keyword
                if (k == null) generic.add(r) else index.getOrPut(k) { ArrayList() }.add(r)
            }
            return RuleEngine(domains, index, generic)
        }
    }
}
