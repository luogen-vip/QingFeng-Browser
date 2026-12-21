package com.qingfeng.browser.features.userscripts

import android.content.ContentValues
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.int
import com.qingfeng.browser.core.long
import com.qingfeng.browser.core.str
import com.qingfeng.browser.core.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class UserScript(
    val id: Long,
    val name: String,
    val namespace: String,
    val version: String,
    val description: String,
    val author: String = "",
    val homepage: String = "",
    val icon: String = "",
    val matches: List<String>,
    val includes: List<String>,
    val excludes: List<String>,
    /** start | end */
    val runAt: String,
    val grants: List<String>,
    val requires: List<String>,
    val connects: List<String>,
    val source: String,
    val enabled: Boolean,
)

/** 解析出的元数据（尚未入库） */
data class ScriptMeta(
    val name: String,
    val namespace: String,
    val version: String,
    val description: String,
    val author: String,
    val homepage: String,
    val icon: String,
    val matches: List<String>,
    val includes: List<String>,
    val excludes: List<String>,
    val runAt: String,
    val grants: List<String>,
    val requires: List<String>,
    val connects: List<String>,
)

/**
 * 用户脚本（Tampermonkey / Greasemonkey 风格）管理与注入。
 */
object Userscripts {
    private val _installed = MutableStateFlow<List<UserScript>>(emptyList())
    val installed: StateFlow<List<UserScript>> = _installed

    /** @require 缓存：url -> 脚本文本 */
    internal val requireCache = ConcurrentHashMap<String, String>()

    /** 支持的 @grant */
    val supportedGrants = listOf(
        "none", "GM_setValue", "GM_getValue", "GM_deleteValue", "GM_listValues", "GM_addStyle",
        "GM_openInTab", "GM_setClipboard", "GM_notification", "GM_addValueChangeListener",
        "GM_removeValueChangeListener", "GM_registerMenuCommand", "GM_xmlhttpRequest", "unsafeWindow",
    )

    fun init(ctx: android.content.Context) {
        AppScope.launch {
            reload()
            // 预热已启用脚本的 @require 缓存
            withContext(Dispatchers.IO) {
                _installed.value.filter { it.enabled }.forEach { fetchRequires(it) }
            }
        }
    }

    suspend fun reload() = withContext(Dispatchers.IO) {
        val list = ArrayList<UserScript>()
        try {
            App.db.q("SELECT * FROM userscripts ORDER BY ord, id").use { c ->
                while (c.moveToNext()) {
                    val src = c.str("source")
                    val m = parse(src)
                    if (m == null) continue
                    list.add(
                        UserScript(
                            id = c.long("id"), name = m.name, namespace = m.namespace, version = m.version,
                            description = m.description, author = m.author, homepage = m.homepage, icon = m.icon,
                            matches = m.matches, includes = m.includes, excludes = m.excludes, runAt = m.runAt,
                            grants = m.grants, requires = m.requires, connects = m.connects, source = src, enabled = c.int("enabled") != 0,
                        ),
                    )
                }
            }
        } catch (_: Exception) {
        }
        _installed.value = list
    }

    /** 解析 ==UserScript== 元数据块；没有元数据块或没有 @match/@include 时返回 null */
    fun parse(source: String): ScriptMeta? {
        val open = Regex("(?m)^\\s*//\\s*==UserScript==\\s*$").find(source) ?: return null
        val close = Regex("(?m)^\\s*//\\s*==/UserScript==\\s*$").find(source, open.range.last) ?: return null
        val block = source.substring(open.range.last + 1, close.range.first)
        val single = HashMap<String, String>()
        val matches = ArrayList<String>()
        val includes = ArrayList<String>()
        val excludes = ArrayList<String>()
        val grants = ArrayList<String>()
        val requires = ArrayList<String>()
        val connects = ArrayList<String>()
        for (raw in block.lines()) {
            val line = raw.trim()
            if (!line.startsWith("//")) continue
            val body = line.removePrefix("//").trim()
            if (!body.startsWith("@")) continue
            val sp = body.indexOf(' ')
            if (sp < 0) continue
            val key = body.substring(1, sp).trim()
            val value = body.substring(sp + 1).trim()
            when (key) {
                "match" -> matches.add(value)
                "include" -> includes.add(value)
                "exclude" -> excludes.add(value)
                "grant" -> grants.add(value)
                "require" -> requires.add(value)
                "connect" -> connects.add(value)
                "name", "namespace", "version", "description", "author", "homepageURL", "icon", "run-at" ->
                    if (!single.containsKey(key)) single[key] = value
            }
        }
        if (matches.isEmpty() && includes.isEmpty()) return null
        val name = single["name"]?.takeIf { it.isNotBlank() } ?: return null
        return ScriptMeta(
            name = name,
            namespace = single["namespace"] ?: "",
            version = single["version"] ?: "",
            description = single["description"] ?: "",
            author = single["author"] ?: "",
            homepage = single["homepageURL"] ?: "",
            icon = single["icon"] ?: "",
            matches = matches, includes = includes, excludes = excludes,
            runAt = if (single["run-at"] == "document-start") "start" else "end",
            grants = grants, requires = requires, connects = connects,
        )
    }

    /** 脚本正文（元数据块之后） */
    fun body(source: String): String {
        val close = Regex("(?m)^\\s*//\\s*==/UserScript==\\s*$").find(source) ?: return source
        return source.substring(close.range.last + 1).trim()
    }

    fun add(source: String): Result<Unit> = save(0L, source)

    fun update(id: Long, source: String): Result<Unit> = save(id, source)

    private fun save(id: Long, source: String): Result<Unit> {
        var targetId = id
        val meta = parse(source) ?: return Result.failure(IllegalArgumentException(L("脚本缺少 ==UserScript== 元数据块、@name 或 @match/@include")))
        val result: Result<Unit> = try {
            val cv = ContentValues().apply {
                put("name", meta.name)
                put("source", source)
                put("addedTime", System.currentTimeMillis())
            }
            if (id != 0L) {
                App.db.update("userscripts", cv, "id = ?", arrayOf(id.toString()))
                targetId = id
            } else {
                val ord = (App.db.long("SELECT IFNULL(MAX(ord),0) FROM userscripts") + 1).toInt()
                cv.put("ord", ord)
                cv.put("enabled", 1)
                // 同名 + 同命名空间视为同一脚本：替换
                App.db.delete("userscripts", "name = ?", arrayOf(meta.name))
                targetId = App.db.insert("userscripts", cv)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            return Result.failure(e)
        }
        AppScope.launch {
            reload()
            val s = _installed.value.firstOrNull { it.id == targetId } ?: return@launch
            withContext(Dispatchers.IO) { fetchRequires(s) }
        }
        return result
    }

    fun remove(id: Long) {
        AppScope.launch(Dispatchers.IO) {
            App.db.delete("userscripts", "id = ?", arrayOf(id.toString()))
            reload()
        }
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        AppScope.launch(Dispatchers.IO) {
            App.db.update("userscripts", ContentValues().apply { put("enabled", if (enabled) 1 else 0) }, "id = ?", arrayOf(id.toString()))
            reload()
            if (enabled) _installed.value.firstOrNull { it.id == id }?.let { fetchRequires(it) }
        }
    }

    /** 从文件导入（路径为本地可读文件） */
    fun importFile(path: String): Result<Unit> = try {
        val text = readText(File(path), 4_000_000)
        if (text.isBlank()) Result.failure(IllegalArgumentException(L("文件为空或无法读取")))
        else add(text)
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** 预取 @require 列表：缓存缺失或超过 7 天时下载 */
    suspend fun fetchRequires(script: UserScript) = withContext(Dispatchers.IO) {
        val dir = Files.scripts(App.ctx)
        for (url in script.requires) {
            try {
                val f = File(dir, sha1(url) + ".js")
                val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000
                if (fresh && requireCache[url] == null) {
                    requireCache[url] = f.readText()
                }
                if (!fresh) {
                    val req = Request.Builder().url(url).header("User-Agent", Http.ua()).build()
                    Http.client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val bytes = resp.body?.bytes() ?: return@use
                        val text = String(if (bytes.size > 5_000_000) bytes.copyOf(5_000_000) else bytes, Charsets.UTF_8)
                        f.writeText(text)
                        requireCache[url] = text
                        // 避免脚本反复更换 @require 地址导致内存无限增长
                        while (requireCache.size > 32) {
                            val oldest = requireCache.keys.firstOrNull() ?: break
                            requireCache.remove(oldest)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun sha1(s: String): String {
        val d = java.security.MessageDigest.getInstance("SHA-1").digest(s.toByteArray())
        return d.joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    // ---------- 匹配 ----------

    private fun globToRegex(glob: String): Regex? = try {
        val sb = StringBuilder("^")
        var i = 0
        var inClass = false
        while (i < glob.length) {
            val ch = glob[i]
            when {
                ch == '*' && !inClass -> sb.append(".*")
                ch == '?' && !inClass -> sb.append(".")
                ch == '[' && !inClass -> { inClass = true; sb.append('['); if (i + 1 < glob.length && glob[i + 1] == '!') { sb.append('^'); i++ } }
                ch == ']' && inClass -> { inClass = false; sb.append(']') }
                else -> sb.append(Regex.escape(ch.toString()))
            }
            i++
        }
        sb.append('$')
        Regex(sb.toString(), RegexOption.IGNORE_CASE)
    } catch (_: Exception) {
        null
    }

    /** @match 模式 → 正则 */
    fun matchToRegex(pattern: String): Regex? {
        val m = Regex("^([^:/]+)://([^/]*)(/.*)?$").find(pattern.trim()) ?: return null
        val scheme = m.groupValues[1].lowercase()
        val schemeRe = when (scheme) {
            "*" -> "https?"
            "http*" -> "https?"
            else -> Regex.escape(scheme)
        }
        var host = m.groupValues[2].lowercase()
        if (host.endsWith(".tld")) host = host.dropLast(4) + "[a-z0-9.-]+"
        val hostRe = StringBuilder()
        var i = 0
        if (host.startsWith("*.")) {
            hostRe.append("(?:[^/]*\\.)?")
            i = 2
        }
        while (i < host.length) {
            val ch = host[i]
            if (ch == '*') hostRe.append("[^/]*") else hostRe.append(Regex.escape(ch.toString()))
            i++
        }
        val path = m.groupValues[3].ifEmpty { "/" }
        val pathRe = StringBuilder()
        for (ch in path) {
            if (ch == '*') pathRe.append(".*") else pathRe.append(Regex.escape(ch.toString()))
        }
        return try {
            Regex("^$schemeRe://$hostRe$pathRe(?:[?#].*)?$", RegexOption.IGNORE_CASE)
        } catch (_: Exception) {
            null
        }
    }

    /** URL 是否命中脚本 */
    fun matches(script: UserScript, url: String): Boolean {
        if (!script.enabled) return false
        val u = url.lowercase()
        for (p in script.excludes) {
            val r1 = cached("m:" + p) { matchToRegex(p) }
            val r2 = cached("g:" + p) { globToRegex(p) }
            if ((r1 != null && r1.matches(u)) || (r2 != null && r2.find(u) != null)) return false
        }
        for (p in script.matches) {
            val r = cached("m:" + p) { matchToRegex(p) } ?: continue
            if (r.matches(u)) return true
        }
        for (p in script.includes) {
            val r = cached("g:" + p) { globToRegex(p) } ?: continue
            if (r.find(u) != null) return true
        }
        return false
    }

    /** 匹配该 URL 的已启用脚本 */
    fun scriptsFor(url: String): List<UserScript> = _installed.value.filter { matches(it, url) }

    private val regexCache = ConcurrentHashMap<String, Regex?>()
    private fun cached(key: String, build: () -> Regex?): Regex? {
        if (regexCache.size > 2000) regexCache.clear()
        return regexCache.getOrPut(key) { build() }
    }

    /** 判断 URL 上是否有用户脚本（用于 GM 桥权限检查） */
    fun hasScriptFor(url: String): Boolean = scriptsFor(url).isNotEmpty()

    /** 只允许确实匹配当前网址的那个脚本调用 GM 桥 */
    fun scriptAllowed(id: Long, url: String): Boolean = scriptsFor(url).any { it.id == id }

    /** GM_xmlhttpRequest 的 @connect 白名单校验。跨域未声明白名单一律拒绝。 */
    fun connectAllowed(scriptId: Long, targetUrl: String, pageUrl: String): Boolean {
        val target = hostOnly(targetUrl) ?: return false
        val page = hostOnly(pageUrl)
        if (target == page) return true
        val script = _installed.value.firstOrNull { it.id == scriptId } ?: return false
        if (script.connects.isEmpty()) return false
        return script.connects.any { raw ->
            val value = raw.trim()
            if (value == "*") return@any true
            val host = if (value == "self") page else hostOnly(value) ?: value.substringBefore(':').lowercase(Locale.ROOT)
            if (host.isNullOrBlank()) return@any false
            if (host == "*") return@any true
            if (host.startsWith("*.")) target.endsWith(host.removePrefix("*")) || target == host.removePrefix("*.").removePrefix(".")
            else target == host || target.endsWith(".$host")
        }
    }

    private fun hostOnly(raw: String): String? = runCatching {
        val text = raw.trim().substringAfter("://", raw.trim())
        if (text.startsWith("*.")) return@runCatching text.substringBefore('/').substringBefore(':').lowercase(Locale.ROOT)
        java.net.URI(if (raw.contains("://")) raw else "https://$raw").host?.lowercase(Locale.ROOT)
    }.getOrNull()
}
