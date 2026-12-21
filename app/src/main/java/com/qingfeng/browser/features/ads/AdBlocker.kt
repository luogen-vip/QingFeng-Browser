package com.qingfeng.browser.features.ads

import android.content.Context
import android.net.Uri
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.hostOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 广告拦截。规则加载完成前不拦截任何请求。
 */
data class BlockedHit(
    val url: String,
    val pageHost: String,
    val resourceType: String,
    val time: Long,
)

object AdBlocker {
    private val engine = AtomicReference<RuleEngine?>(null)
    private val exceptions = AtomicReference<RuleEngine?>(null)
    private val loadedFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    private val lock = Any()
    private val loadJob = AtomicReference<Job?>(null)

    private val _blockedTotal = MutableStateFlow(0L)
    private val _blockedThisSession = MutableStateFlow(0L)
    private val _userRuleFiles = MutableStateFlow(0)
    private val _ruleCount = MutableStateFlow(0)
    private val _recent = MutableStateFlow<List<BlockedHit>>(emptyList())

    /** 累计拦截数（ad_stats 表全部之和） */
    val blockedTotal: StateFlow<Long> = _blockedTotal
    /** 本次运行期间的拦截数 */
    val blockedThisSession: StateFlow<Long> = _blockedThisSession
    /** 用户规则文件数 */
    val userRuleFiles: StateFlow<Int> = _userRuleFiles
    /** 已加载的规则条数（不含用户文件） */
    val ruleCount: StateFlow<Int> = _ruleCount
    /** 本次运行最近被拦截的具体请求（最多 200 条），用于在设置里查看广告来源。 */
    val recent: StateFlow<List<BlockedHit>> = _recent

    private val pending = AtomicLong(0)
    private var flushJob: Job? = null
    private val flushLock = Any()

    fun init(ctx: Context) {
        load()
        AppScope.launch {
            val total = withContext(Dispatchers.IO) {
                try {
                    App.db.long("SELECT IFNULL(SUM(blocked),0) FROM ad_stats")
                } catch (_: Exception) {
                    0L
                }
            }
            _blockedTotal.value = total
        }
    }

    fun loaded(): Boolean = loadedFlag.get()

    private fun load() {
        val job = AppScope.launch(Dispatchers.IO) {
            try {
                val ctx = App.ctx
                val lines = ArrayList<String>(150000)
                var count = 0
                fun addLine(s: String) {
                    lines.add(s)
                    count++
                }
                for (name in listOf("rules/ads.txt")) {
                    ctx.assets.open(name).bufferedReader(Charsets.UTF_8).useLines { seq ->
                        seq.forEach { addLine(it) }
                    }
                }
                val dir = Files.rules(ctx)
                val files = (dir.listFiles { f -> f.isFile && f.name.endsWith(".txt", true) } ?: emptyArray())
                    .sortedBy { it.name }
                for (f in files) {
                    try {
                        f.forEachLine { addLine(convertUserLine(it)) }
                    } catch (_: Exception) {
                    }
                }
                val blocker = RuleEngine.build(lines.asSequence().filter { !it.trimStart().startsWith("@@") })
                val exempt = RuleEngine.build(lines.asSequence().filter { it.trimStart().startsWith("@@") })
                engine.set(blocker)
                exceptions.set(exempt)
                _userRuleFiles.value = files.size
                _ruleCount.value = count
                loadedFlag.set(true)
            } catch (_: Exception) {
                // 读取失败：保持未加载状态，不拦截任何请求
            } finally {
                synchronized(lock) { loadJob.set(null) }
            }
        }
        loadJob.set(job)
    }

    /** 用户规则文件里的 hosts 行（`0.0.0.0 domain` / `127.0.0.1 domain`）转换成 `||domain^` */
    internal fun convertUserLine(raw: String): String {
        val line = raw.substringBefore('#').trim()
        if (line.isEmpty()) return ""
        val parts = line.split(Regex("\\s+"))
        if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::1" || parts[0] == "::")) {
            return parts.drop(1).filter { validHost(it) }.joinToString("\n") { "||${it.lowercase().trimEnd('.')}^" }
        }
        if (parts.size == 1 && !line.startsWith("|") && !line.startsWith("@@") && !line.startsWith("/") && !line.startsWith("!") && !line.startsWith("[") && validHost(line) && !line.startsWith("~")) {
            return "||${line.lowercase().trimEnd('.')}^"
        }
        return line
    }

    private fun validHost(s: String): Boolean =
        s.contains('.') && Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?(\\.[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?)+\\.?$").matches(s)

    /**
     * 是否应拦截请求。
     * @param resourceType main_frame / sub_frame / stylesheet / script / image / font / xmlhttprequest / media / other
     */
    fun shouldBlock(url: String, pageUrl: String, resourceType: String): Boolean {
        if (!App.settings.value.blockAds) return false
        val e = engine.get() ?: return false
        if (!loadedFlag.get()) return false
        val scheme = url.substringBefore(':', "")
        if (scheme != "http" && scheme != "https") return false
        val host = hostOf(url).lowercase()
        val pageHost = hostOf(pageUrl).lowercase()
        val bit = RuleEngine.typeBit(resourceType)
        val third = RuleEngine.isThirdParty(host, pageHost)
        val path = RuleEngine.lowerPath(url)
        val x = exceptions.get()
        if (x != null && x.matches(url, host, pageHost, bit, third, path)) return false
        return e.matches(url, host, pageHost, bit, third, path)
    }

    /** 浏览器内核拦截到一个请求后调用 */
    fun recordBlocked(pageHost: String, url: String = "", resourceType: String = "") {
        if (url.isNotBlank()) {
            val list = ArrayList<BlockedHit>(201)
            list.add(BlockedHit(url.take(600), pageHost, resourceType, System.currentTimeMillis()))
            list.addAll(_recent.value.take(199))
            _recent.value = list
        }
        val now = _blockedThisSession.value + 1
        _blockedThisSession.value = now
        _blockedTotal.value = _blockedTotal.value + 1
        pending.incrementAndGet()
        synchronized(flushLock) {
            if (flushJob?.isActive != true) {
                flushJob = AppScope.launch {
                    delay(2000)
                    flush()
                }
            }
        }
    }

    /** 立即把计数写入数据库（退出前可调用） */
    fun flush() {
        val n = pending.getAndSet(0)
        if (n <= 0) return
        AppScope.launch(Dispatchers.IO) {
            try {
                val day = dayKey()
                // ON CONFLICT DO UPDATE 需要 SQLite 3.24（Android 9+）；改用 update + insert 兼容旧系统。
                App.db.tx {
                    val cv = android.content.ContentValues().apply { put("blocked", n) }
                    val updated = App.db.update("ad_stats", cv, "day=?", arrayOf(day))
                    if (updated == 0) {
                        App.db.insert("ad_stats", android.content.ContentValues().apply {
                            put("day", day); put("blocked", n)
                        })
                    }
                }
            } catch (_: Exception) {
                pending.addAndGet(n)
            }
        }
    }

    internal fun dayKey(): String {
        val c = java.util.Calendar.getInstance()
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    }

    fun reloadCustomRules() {
        loadedFlag.set(false)
        load()
    }

    /** 最近 30 天的每日拦截数，按日期升序 */
    suspend fun dailyStats(days: Int = 30): List<Pair<String, Long>> = withContext(Dispatchers.IO) {
        try {
            App.db.q("SELECT day, blocked FROM ad_stats ORDER BY day DESC LIMIT ?", arrayOf(days.toString())).use { c ->
                val out = ArrayList<Pair<String, Long>>()
                while (c.moveToNext()) out.add(c.getString(0) to c.getLong(1))
                out.reversed()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun rulesDir(ctx: Context): File = Files.rules(ctx)

    /** 导入用户规则文件（复制到规则目录，文件名冲突时自动加序号） */
    suspend fun importFile(ctx: Context, uri: Uri, displayName: String): Result<File> = withContext(Dispatchers.IO) {
        try {
            val dir = Files.rules(ctx)
            var name = (displayName.substringAfterLast('/')).ifBlank { "user_rules.txt" }
            name = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").trim()
            if (!name.endsWith(".txt", true)) name += ".txt"
            var target = File(dir, name)
            var i = 1
            while (target.exists()) {
                target = File(dir, name.removeSuffix(".txt") + "_${i}.txt")
                i++
            }
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        total += r
                        if (total > 20L * 1024 * 1024) throw IllegalStateException("too large")
                        out.write(buf, 0, r)
                    }
                }
            } ?: throw IllegalStateException("cannot open")
            Result.success(target)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun deleteUserFile(file: File): Boolean = try {
        file.delete()
    } catch (_: Exception) {
        false
    }
}
