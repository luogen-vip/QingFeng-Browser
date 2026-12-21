package com.qingfeng.browser.features.backup

import android.content.ContentValues
import android.net.Uri
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Settings
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.features.bookmarks.Bookmarks
import com.qingfeng.browser.features.history.History
import com.qingfeng.browser.features.passwords.PasswordStore
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** 可备份的数据部分 */
enum class Part(val key: String, val zh: String, val table: String?, val columns: List<String>, val needsPass: Boolean) {
    SETTINGS("settings", "设置", null, emptyList(), false),
    BOOKMARKS("bookmarks", "书签", "bookmarks", listOf("nid", "parentId", "title", "url", "isFolder", "ord", "created"), false),
    HISTORY("history", "历史记录", "history", listOf("url", "title", "time", "visits"), false),
    SEARCH_HISTORY("search_history", "搜索历史", "search_history", listOf("term", "time"), false),
    PERMISSIONS("permissions", "网站权限", "site_permissions", listOf("host", "location", "camera", "microphone", "notifications"), false),
    RSS("rss", "RSS源", "rss_sources", listOf("title", "url", "ord"), false),
    SCRIPTS("userscripts", "用户脚本", "userscripts", listOf("name", "source", "enabled", "ord", "addedTime"), false),
    DOWNLOADS("downloads", "下载记录", "downloads", listOf("url", "fileName", "filePath", "mime", "totalBytes", "receivedBytes", "status", "error", "referer", "createTime", "finishTime", "source"), false),
    PASSWORDS("passwords", "密码", "passwords", listOf("host", "username", "secret", "note", "time"), true),
    FORM_DATA("form_data", "表单数据", "form_data", listOf("host", "name", "value", "time"), true);

    val label: String get() = L(zh)

    companion object {
        fun byKey(k: String): Part? = values().firstOrNull { it.key == k }
    }
}

class BackupFormatException(message: String) : Exception(message)

/** 单个部分的导入结果 */
data class PartResult(val part: Part, val imported: Int, val skipped: Int, val failed: Boolean = false, val error: String? = null)

/** 读取到的备份文件内容 */
class ParsedBackup(val appVersion: String, val format: Int, val parts: List<String>, val time: Long, val encrypted: Set<String>, val entries: Map<String, JsonElement>)

/**
 * 备份文件的生成与恢复。文件为 zip：manifest.json + 每个部分一个 JSON。
 * 普通部分形如 {"columns":[...],"rows":[[...]]}；加密部分为 {"salt":"..","iv":"..","ct":".."}，
 * 其明文与普通部分结构相同。
 */
object BackupEngine {
    const val FORMAT = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private const val MAX_ENTRY = 64L * 1024 * 1024

    fun appVersion(): String = try {
        App.ctx.packageManager.getPackageInfo(App.ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) { "" }

    fun dateStamp(): String =
        java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())

    // ---------- 导出 ----------

    class ExportOutcome(val parts: List<String>, /** 解密失败而未包含的密码/表单条数 */ val skipped: Int)

    private fun tablePart(part: Part): JsonObject {
        val cols = part.columns
        val rows = ArrayList<JsonArray>()
        App.db.q("SELECT ${cols.joinToString(",")} FROM ${part.table}").use { c ->
            while (c.moveToNext()) {
                rows.add(JsonArray(cols.map { col ->
                    val i = c.getColumnIndexOrThrow(col)
                    if (c.getType(i) == android.database.Cursor.FIELD_TYPE_INTEGER) JsonPrimitive(c.getLong(i))
                    else JsonPrimitive(c.getString(i) ?: "")
                }))
            }
        }
        return buildJsonObject {
            put("columns", JsonArray(cols.map { JsonPrimitive(it) }))
            put("rows", JsonArray(rows))
        }
    }

    private fun secretPart(part: Part): Pair<JsonObject, Int> {
        val cols = part.columns
        val rows = ArrayList<JsonArray>()
        var skipped = 0
        val secretCol = if (part == Part.PASSWORDS) "secret" else "value"
        App.db.q("SELECT ${cols.joinToString(",")} FROM ${part.table}").use { c ->
            while (c.moveToNext()) {
                // 密码表中保存的是 Keystore 密文；表单数据表中保存的是明文 value，无需解密。
                val si = c.getColumnIndexOrThrow(secretCol)
                val raw = c.getString(si)
                val plain = if (part == Part.PASSWORDS) PasswordStore.decryptSecret(raw) else raw
                if (plain.isEmpty()) { skipped++; continue }
                rows.add(JsonArray(cols.map { col ->
                    val i = c.getColumnIndexOrThrow(col)
                    if (col == secretCol) JsonPrimitive(plain)
                    else if (c.getType(i) == android.database.Cursor.FIELD_TYPE_INTEGER) JsonPrimitive(c.getLong(i))
                    else JsonPrimitive(c.getString(i) ?: "")
                }))
            }
        }
        return buildJsonObject {
            put("columns", JsonArray(cols.map { JsonPrimitive(it) }))
            put("rows", JsonArray(rows))
        } to skipped
    }

    private fun bookmarksPart(): JsonObject {
        val rows = ArrayList<JsonArray>()
        val ids = HashMap<Int, Int>()   // 数据库 id -> 备份内编号，根目录为 0
        ids[0] = 0
        var n = 0
        fun walk(parent: Int) {
            for (b in Bookmarks.list(parent)) {
                val nid = ++n
                ids[b.id] = nid
                rows.add(buildJsonArray {
                    add(JsonPrimitive(nid))
                    add(JsonPrimitive(ids[b.parentId] ?: 0))
                    add(JsonPrimitive(b.title))
                    add(JsonPrimitive(b.url))
                    add(JsonPrimitive(b.isFolder))
                    add(JsonPrimitive(b.ord))
                    add(JsonPrimitive(b.created))
                })
                if (b.isFolder == 1) walk(b.id)
            }
        }
        walk(0)
        return buildJsonObject {
            put("columns", JsonArray(Part.BOOKMARKS.columns.map { JsonPrimitive(it) }))
            put("rows", JsonArray(rows))
        }
    }

    private fun settingsPart(): JsonObject = json.parseToJsonElement(json.encodeToString(Settings.serializer(), App.settings.value)).jsonObject

    /** 把选中的部分写成一个 zip 备份文件 */
    fun export(ctx: android.content.Context, uri: Uri, parts: List<Part>, passphrase: String?): ExportOutcome {
        val os = ctx.contentResolver.openOutputStream(uri, "wt") ?: throw BackupFormatException(L("无法写入这个位置"))
        var skipped = 0
        os.use { stream ->
            ZipOutputStream(stream.buffered()).use { zip ->
                fun put(name: String, text: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(text.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
                val manifest = buildJsonObject {
                    put("format", FORMAT)
                    put("app", "qingfeng")
                    put("version", appVersion())
                    put("time", System.currentTimeMillis())
                    put("parts", JsonArray(parts.map { JsonPrimitive(it.key) }))
                    put("encrypted", JsonArray(parts.filter { it.needsPass }.map { JsonPrimitive(it.key) }))
                }
                put("manifest.json", json.encodeToString(JsonObject.serializer(), manifest))
                for (p in parts) {
                    val obj: JsonObject = when (p) {
                        Part.SETTINGS -> settingsPart()
                        Part.BOOKMARKS -> bookmarksPart()
                        Part.PASSWORDS, Part.FORM_DATA -> {
                            val (o, s) = secretPart(p)
                            skipped += s
                            o
                        }
                        else -> tablePart(p)
                    }
                    if (p.needsPass) {
                        val pass = passphrase ?: throw BackupFormatException(L("导出密码和表单数据需要设置口令"))
                        val e = BackupCrypto.encrypt(json.encodeToString(JsonObject.serializer(), obj), pass)
                        put("${p.key}.enc.json", buildJsonObject {
                            put("salt", e.salt); put("iv", e.iv); put("ct", e.ct)
                        }.let { json.encodeToString(JsonObject.serializer(), it) })
                    } else {
                        put("${p.key}.json", json.encodeToString(JsonObject.serializer(), obj))
                    }
                }
            }
        }
        return ExportOutcome(parts.map { it.key }, skipped)
    }

    // ---------- 读取 ----------

    fun read(ctx: android.content.Context, uri: Uri): ParsedBackup {
        val ins = ctx.contentResolver.openInputStream(uri) ?: throw BackupFormatException(L("无法读取这个文件"))
        val entries = HashMap<String, JsonElement>()
        var manifest: JsonObject? = null
        ZipInputStream(ins.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory || e.name.contains("..")) { zip.closeEntry(); continue }
                val bos = ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var bad = false
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    if (bos.size() > MAX_ENTRY) { bad = true; break }
                    bos.write(buf, 0, n)
                }
                zip.closeEntry()
                if (bad) continue
                val text = bos.toString("UTF-8")
                val el = try { json.parseToJsonElement(text) } catch (_: Exception) { continue }
                if (e.name == "manifest.json") manifest = el as? JsonObject else entries[e.name] = el
            }
        }
        val m = manifest ?: throw BackupFormatException(L("这不是青枫浏览器的备份文件"))
        val format = m["format"]?.jsonPrimitive?.intOrNull ?: throw BackupFormatException(L("这不是青枫浏览器的备份文件"))
        if (format != FORMAT) throw BackupFormatException(String.format(L("不支持的备份格式版本：%d"), format))
        val parts = (m["parts"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.filter { Part.byKey(it) != null }.orEmpty()
        val enc = (m["encrypted"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty()
        return ParsedBackup(m["version"]?.jsonPrimitive?.contentOrNull ?: "", format, parts, m["time"]?.jsonPrimitive?.longOrNull ?: 0L, enc, entries)
    }

    private fun plainElement(parsed: ParsedBackup, part: Part, passphrase: String?): JsonElement {
        if (part.key in parsed.encrypted) {
            val pass = passphrase ?: throw BackupCrypto.WrongPassphraseException()
            val o = parsed.entries["${part.key}.enc.json"] as? JsonObject ?: throw BackupFormatException(L("备份文件缺少数据：") + part.label)
            val text = BackupCrypto.decrypt(
                o["salt"]?.jsonPrimitive?.contentOrNull ?: "",
                o["iv"]?.jsonPrimitive?.contentOrNull ?: "",
                o["ct"]?.jsonPrimitive?.contentOrNull ?: "",
                pass,
            )
            return json.parseToJsonElement(text)
        }
        return parsed.entries["${part.key}.json"] ?: throw BackupFormatException(L("备份文件缺少数据：") + part.label)
    }

    private class Table(el: JsonElement) {
        val cols: List<String>
        val rows: List<List<JsonElement>>
        init {
            val o = el as? JsonObject ?: throw BackupFormatException(L("备份数据格式不正确"))
            cols = (o["columns"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                ?: throw BackupFormatException(L("备份数据格式不正确"))
            rows = (o["rows"] as? JsonArray)?.mapNotNull { r -> (r as? JsonArray)?.map { it } }.orEmpty()
        }
        fun row(r: List<JsonElement>, col: String): JsonElement? = cols.indexOf(col).let { if (it < 0 || it >= r.size) null else r[it] }
        fun str(r: List<JsonElement>, col: String): String = row(r, col)?.jsonPrimitive?.contentOrNull ?: ""
        fun num(r: List<JsonElement>, col: String): Long = row(r, col)?.jsonPrimitive?.longOrNull ?: 0L
        fun cv(r: List<JsonElement>): ContentValues = ContentValues().apply {
            for ((i, c) in cols.withIndex()) {
                if (i >= r.size) continue
                val p = r[i] as? JsonPrimitive ?: continue
                if (p.isString) put(c, p.content) else if (p.longOrNull != null) put(c, p.long) else put(c, p.content)
            }
        }
    }

    // ---------- 导入 ----------

    /**
     * 恢复选中的部分。某个部分失败不影响其它部分。
     * 加密部分口令错误时抛出 [BackupCrypto.WrongPassphraseException]。
     */
    fun import(parsed: ParsedBackup, parts: List<Part>, passphrase: String?): List<PartResult> {
        val out = ArrayList<PartResult>()
        for (p in parts.filter { parsed.parts.contains(it.key) }) {
            try {
                out += importPart(parsed, p, passphrase)
            } catch (e: BackupCrypto.WrongPassphraseException) {
                throw e
            } catch (e: Exception) {
                out += PartResult(p, 0, 0, failed = true, error = e.message ?: L("未知错误"))
            }
        }
        return out
    }

    private fun importPart(parsed: ParsedBackup, p: Part, pass: String?): PartResult {
        val db = App.db
        var imported = 0
        var skipped = 0
        when (p) {
            Part.SETTINGS -> {
                val backup = plainElement(parsed, p, pass) as? JsonObject ?: throw BackupFormatException(L("备份数据格式不正确"))
                val current = json.parseToJsonElement(json.encodeToString(Settings.serializer(), App.settings.value)).jsonObject
                val merged = JsonObject(current + backup)
                val s = json.decodeFromJsonElement(Settings.serializer(), merged)
                SettingsStore.replace(s)
                imported = backup.keys.size
            }
            Part.BOOKMARKS -> {
                val t = Table(plainElement(parsed, p, pass))
                val idMap = HashMap<Int, Int>()
                idMap[0] = 0
                db.tx {
                    for (r in t.rows) {
                        val nid = t.num(r, "nid").toInt()
                        val parent = idMap[t.num(r, "parentId").toInt()] ?: 0
                        val title = t.str(r, "title")
                        val url = t.str(r, "url")
                        val isFolder = t.num(r, "isFolder").toInt() == 1
                        if (isFolder) {
                            val existing = db.q("SELECT id FROM bookmarks WHERE parentId=? AND isFolder=1 AND title=? LIMIT 1", arrayOf(parent.toString(), title)).use { c ->
                                if (c.moveToFirst()) c.getInt(0) else 0
                            }
                            val id = if (existing != 0) existing else Bookmarks.addFolder(parent, title).toInt()
                            idMap[nid] = id
                            if (existing == 0) imported++ else skipped++
                        } else {
                            if (url.isBlank()) { skipped++; continue }
                            val dup = db.q("SELECT 1 FROM bookmarks WHERE parentId=? AND isFolder=0 AND url=? LIMIT 1", arrayOf(parent.toString(), url)).use { it.moveToFirst() }
                            if (dup) { skipped++; continue }
                            Bookmarks.addIn(parent, title, url)
                            imported++
                        }
                    }
                }
            }
            Part.HISTORY -> {
                val t = Table(plainElement(parsed, p, pass))
                db.tx {
                    for (r in t.rows) {
                        val url = t.str(r, "url")
                        if (url.isBlank()) { skipped++; continue }
                        val cv = t.cv(r)
                        val backupTime = t.num(r, "time")
                        var existingTime = 0L
                        var existingVisits = 0
                        val exists = db.q("SELECT time, visits FROM history WHERE url=? ORDER BY time DESC LIMIT 1", arrayOf(url)).use {
                            if (it.moveToFirst()) {
                                existingTime = it.getLong(0)
                                existingVisits = it.getInt(1)
                                true
                            } else false
                        }
                        if (exists) {
                            // 历史记录按 URL 只保留一条；同一 URL 的旧备份不应再插入第二条。
                            if (backupTime > existingTime) {
                                db.update(
                                    "history",
                                    ContentValues().apply {
                                        put("time", backupTime)
                                        put("title", t.str(r, "title"))
                                        put("visits", maxOf(existingVisits, t.num(r, "visits").toInt()))
                                    },
                                    "url=?", arrayOf(url),
                                )
                            }
                            skipped++
                        } else {
                            db.insert("history", cv)
                            imported++
                        }
                    }
                }
                History.trim()
                History.notifyChanged()
            }
            Part.PASSWORDS -> {
                val t = Table(plainElement(parsed, p, pass))
                for (r in t.rows) {
                    val host = t.str(r, "host"); val user = t.str(r, "username"); val plain = t.str(r, "secret")
                    if (host.isBlank() || plain.isEmpty()) { skipped++; continue }
                    val dup = db.q("SELECT 1 FROM passwords WHERE host=? AND username=? LIMIT 1", arrayOf(host, user)).use { it.moveToFirst() }
                    if (dup) { skipped++; continue }
                    val secret = try { PasswordStore.encryptSecret(plain) } catch (_: Exception) { "" }
                    if (secret.isEmpty()) { skipped++; continue }
                    db.insert("passwords", ContentValues().apply {
                        put("host", host); put("username", user); put("secret", secret)
                        put("note", t.str(r, "note")); put("time", t.num(r, "time"))
                    })
                    imported++
                }
            }
            Part.FORM_DATA -> {
                val t = Table(plainElement(parsed, p, pass))
                for (r in t.rows) {
                    val host = t.str(r, "host"); val name = t.str(r, "name"); val value = t.str(r, "value")
                    if (host.isBlank()) { skipped++; continue }
                    val dup = db.q("SELECT 1 FROM form_data WHERE host=? AND name=? AND value=? LIMIT 1", arrayOf(host, name, value)).use { it.moveToFirst() }
                    if (dup) { skipped++; continue }
                    db.insert("form_data", ContentValues().apply {
                        put("host", host); put("name", name); put("value", value); put("time", t.num(r, "time"))
                    })
                    imported++
                }
            }
            else -> {
                val t = Table(plainElement(parsed, p, pass))
                db.tx {
                    for (r in t.rows) {
                        val cv = t.cv(r)
                        when (p) {
                            Part.SEARCH_HISTORY -> { db.insert("search_history", cv, "REPLACE"); imported++ }
                            Part.PERMISSIONS -> {
                                val host = t.str(r, "host")
                                val dup = db.q("SELECT 1 FROM site_permissions WHERE host=?", arrayOf(host)).use { it.moveToFirst() }
                                if (dup || host.isBlank()) skipped++ else { db.insert("site_permissions", cv); imported++ }
                            }
                            Part.RSS -> {
                                val url = t.str(r, "url")
                                val dup = db.q("SELECT 1 FROM rss_sources WHERE url=?", arrayOf(url)).use { it.moveToFirst() }
                                if (url.isBlank()) skipped++ else if (dup) skipped++ else { db.insert("rss_sources", cv); imported++ }
                            }
                            Part.SCRIPTS -> {
                                val dup = db.q("SELECT 1 FROM userscripts WHERE name=? AND source=?", arrayOf(t.str(r, "name"), t.str(r, "source"))).use { it.moveToFirst() }
                                if (dup) skipped++ else { db.insert("userscripts", cv); imported++ }
                            }
                            Part.DOWNLOADS -> {
                                val dup = db.q(
                                    "SELECT 1 FROM downloads WHERE url=? AND fileName=? AND createTime=?",
                                    arrayOf(t.str(r, "url"), t.str(r, "fileName"), t.num(r, "createTime").toString()),
                                ).use { it.moveToFirst() }
                                if (dup) skipped++ else { cv.remove("id"); db.insert("downloads", cv); imported++ }
                            }
                            else -> skipped += t.rows.size
                        }
                    }
                }
            }
        }
        if (p == Part.PASSWORDS) PasswordStore.clearMemoryCache()
        return PartResult(p, imported, skipped)
    }

    fun summary(results: List<PartResult>): String {
        val sb = StringBuilder()
        for (r in results) {
            if (sb.isNotEmpty()) sb.append('\n')
            sb.append(r.part.label).append("：")
            when {
                r.failed -> sb.append(String.format(L("失败（%s）"), r.error ?: ""))
                r.skipped > 0 -> sb.append(String.format(L("新增 %d，跳过 %d"), r.imported, r.skipped))
                else -> sb.append(String.format(L("新增 %d"), r.imported))
            }
        }
        return sb.toString()
    }
}
