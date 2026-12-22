package com.qingfeng.browser.features.permissions

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.fmtSize
import com.qingfeng.browser.core.fmtTime
import com.qingfeng.browser.core.hostOf
import com.qingfeng.browser.core.long
import com.qingfeng.browser.core.str
import com.qingfeng.browser.browser.SiteIcon
import com.qingfeng.browser.features.downloads.DownloadTask
import com.qingfeng.browser.features.downloads.Downloads
import com.qingfeng.browser.features.downloads.TaskStore
import com.qingfeng.browser.features.history.History
import com.qingfeng.browser.features.passwords.FormData
import com.qingfeng.browser.features.passwords.PasswordStore
import com.qingfeng.browser.features.passwords.SavedLogin
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.Card
import com.qingfeng.browser.ui.QCheck
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.Loading
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.Sheet
import com.qingfeng.browser.ui.SheetHeader
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 清除项目的键 */
object ClearKinds {
    const val COOKIES = "cookies"
    const val CACHE = "cache"
    const val HISTORY = "history"
    const val FORMS = "forms"
    const val DOWNLOADS = "downloads"
    const val PASSWORDS = "passwords"
    val ALL = listOf(COOKIES, CACHE, HISTORY, FORMS, DOWNLOADS, PASSWORDS)

    fun label(kind: String): String = when (kind) {
        COOKIES -> L("Cookie 与网站数据")
        CACHE -> L("缓存的图片和文件")
        HISTORY -> L("历史记录")
        FORMS -> L("表单数据")
        DOWNLOADS -> L("下载记录")
        else -> L("已保存的密码")
    }

    /** 各时间范围的毫秒数，null 表示全部 */
    val RANGES: List<Long?> = listOf(null, 3600_000L, 24 * 3600_000L, 7 * 24 * 3600_000L)
    fun rangeLabel(i: Int): String = when (i) {
        0 -> L("全部")
        1 -> L("1小时")
        2 -> L("24小时")
        else -> L("7天")
    }
}

/** 一条可单独勾选的 Cookie（站点 + 名称） */
data class CookieEntry(val host: String, val name: String) {
    val key: String get() = "$host|$name"
}

/** 清除详情页的一行：历史/搜索/下载/密码/表单统一结构 */
data class ClearItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val host: String,
    val time: Long,
)

/** 实际的清除逻辑，全部在 IO 线程执行 */
object ClearData {
    private val _revision = MutableStateFlow(0L)
    /** 每次真正清除后 +1，父页面据此重新统计 */
    val revision: StateFlow<Long> = _revision
    private fun bump() { _revision.value = _revision.value + 1 }

    private fun cacheDirs(): List<File> =
        App.ctx.cacheDir.listFiles()?.filter { it.isDirectory && it.name.lowercase().contains("webview") } ?: emptyList()

    private fun dirSize(f: File): Long {
        if (f.isFile) return f.length()
        var s = 0L
        f.listFiles()?.forEach { s += dirSize(it) }
        return s
    }

    /** 按时间范围统计各项：缓存始终是整体大小，其余按 rangeMs 精确过滤 */
    suspend fun sizes(rangeMs: Long? = null): Map<String, Long> = withContext(Dispatchers.IO) {
        val since = rangeMs?.let { System.currentTimeMillis() - it }
        val m = HashMap<String, Long>()
        try { m[ClearKinds.COOKIES] = cookieEntries(since).size.toLong() } catch (_: Exception) { }
        try { m[ClearKinds.CACHE] = cacheDirs().sumOf { dirSize(it) } } catch (_: Exception) { }
        try {
            val h = if (since == null) App.db.long("SELECT count(*) FROM history")
            else App.db.long("SELECT count(*) FROM history WHERE time >= ?", arrayOf(since.toString()))
            val sh = if (since == null) App.db.long("SELECT count(*) FROM search_history")
            else App.db.long("SELECT count(*) FROM search_history WHERE time >= ?", arrayOf(since.toString()))
            m[ClearKinds.HISTORY] = h + sh
        } catch (_: Exception) { }
        try {
            m[ClearKinds.FORMS] = if (since == null) App.db.long("SELECT count(*) FROM form_data")
            else App.db.long("SELECT count(*) FROM form_data WHERE time >= ?", arrayOf(since.toString()))
        } catch (_: Exception) { }
        try {
            val expr = "(CASE WHEN finishTime > 0 THEN finishTime ELSE createTime END)"
            val where = if (since == null) "1=1" else "$expr >= ?"
            val args = if (since == null) null else arrayOf(since.toString())
            m[ClearKinds.DOWNLOADS] = App.db.long("SELECT count(*) FROM downloads WHERE $where", args)
        } catch (_: Exception) { }
        try {
            m[ClearKinds.PASSWORDS] = if (since == null) App.db.long("SELECT count(*) FROM passwords")
            else App.db.long("SELECT count(*) FROM passwords WHERE time >= ?", arrayOf(since.toString()))
        } catch (_: Exception) { }
        m
    }

    /** 可逐条勾选的 Cookie：来自历史站点，名称按 getCookie 的真实结果拆分 */
    suspend fun cookieEntries(since: Long?): List<CookieEntry> = withContext(Dispatchers.IO) {
        val hosts = LinkedHashSet<String>()
        try {
            val sql = if (since == null) "SELECT DISTINCT url FROM history ORDER BY time DESC LIMIT 4000"
            else "SELECT DISTINCT url FROM history WHERE time >= ? ORDER BY time DESC LIMIT 4000"
            App.db.q(sql, if (since == null) null else arrayOf(since.toString())).use { c ->
                while (c.moveToNext()) hostOf(c.str("url")).takeIf { it.isNotBlank() }?.let { hosts.add(it) }
            }
        } catch (_: Exception) { }
        // 再加书签里的站点，覆盖“访问过但历史已清”的常见场景
        try {
            App.db.q("SELECT url FROM bookmarks LIMIT 2000").use { c ->
                while (c.moveToNext()) hostOf(c.str("url")).takeIf { it.isNotBlank() }?.let { hosts.add(it) }
            }
        } catch (_: Exception) { }
        val out = LinkedHashMap<String, CookieEntry>()
        val cm = CookieManager.getInstance()
        for (h in hosts) {
            val header = try { cm.getCookie("https://$h") } catch (_: Exception) { null }
                ?: try { cm.getCookie("http://$h") } catch (_: Exception) { null } ?: continue
            for (pair in header.split(';')) {
                val name = pair.substringBefore('=').trim()
                if (name.isNotEmpty()) {
                    val e = CookieEntry(h, name)
                    out[e.key] = e
                }
            }
        }
        out.values.toList()
    }

    suspend fun historyEntries(since: Long?): List<ClearItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<ClearItem>()
        val where = if (since == null) "" else " WHERE time >= ?"
        val args = if (since == null) null else arrayOf(since.toString())
        try {
            App.db.q("SELECT id,url,title,time FROM history$where ORDER BY time DESC, id DESC", args).use { c ->
                while (c.moveToNext()) {
                    val url = c.str("url")
                    out.add(ClearItem("h:${c.long("id")}", c.str("title").ifBlank { url }, url, hostOf(url), c.long("time")))
                }
            }
        } catch (_: Exception) { }
        try {
            App.db.q("SELECT id,term,time FROM search_history$where ORDER BY time DESC, id DESC", args).use { c ->
                while (c.moveToNext()) {
                    out.add(ClearItem("s:${c.long("id")}", c.str("term"), L("搜索记录"), "", c.long("time")))
                }
            }
        } catch (_: Exception) { }
        out.sortedByDescending { it.time }
    }

    suspend fun downloadEntries(since: Long?): List<ClearItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<ClearItem>()
        for ((t, _) in TaskStore.all()) {
            val at = if (t.finishTime > 0) t.finishTime else t.createTime
            if (since != null && at < since) continue
            val sub = buildString {
                append(fmtSize(t.receivedBytes))
                if (t.done) append(" · ").append(L("已完成"))
                else if (t.status == DownloadTask.STATUS_FAILED) append(" · ").append(L("失败"))
                append(" · ").append(fmtTime(at))
            }
            out.add(ClearItem("d:${t.id}", t.fileName.ifBlank { t.url }, sub, hostOf(t.url), at))
        }
        out
    }

    suspend fun passwordEntries(since: Long?): List<ClearItem> = withContext(Dispatchers.IO) {
        PasswordStore.list()
            .filter { since == null || it.time >= since }
            .map { ClearItem("p:${it.id}", it.host, it.username.ifBlank { L("未填写用户名") }, it.host, it.time) }
    }

    suspend fun formEntries(since: Long?): List<ClearItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<ClearItem>()
        val where = if (since == null) "" else " WHERE time >= ?"
        val args = if (since == null) null else arrayOf(since.toString())
        try {
            App.db.q("SELECT id,host,name,value,time FROM form_data$where ORDER BY time DESC, id DESC", args).use { c ->
                while (c.moveToNext()) {
                    val host = c.str("host")
                    out.add(ClearItem("f:${c.long("id")}", "$host · ${c.str("name")}", c.str("value"), host, c.long("time")))
                }
            }
        } catch (_: Exception) { }
        out
    }

    /** 按详情页勾选的条目精确删除；Cookie 只清选中的名称，不碰其它站点。 */
    suspend fun clearSelected(kind: String, keys: Set<String>, deleteFiles: Boolean) = withContext(Dispatchers.IO) {
        if (keys.isEmpty()) return@withContext
        when (kind) {
            ClearKinds.COOKIES -> {
                val cm = CookieManager.getInstance()
                for (key in keys) {
                    val raw = key.removePrefix("c:")
                    val host = raw.substringBefore('|')
                    val name = raw.substringAfter('|', "")
                    if (host.isBlank() || name.isBlank()) continue
                    for (d in parentDomains(host)) for (scheme in listOf("https", "http")) {
                        val url = "$scheme://$d"
                        runCatching { cm.setCookie(url, "$name=; Max-Age=0; path=/") }
                        runCatching { cm.setCookie(url, "$name=; Max-Age=0; path=/; domain=.$d") }
                    }
                }
                cm.flush()
            }
            ClearKinds.HISTORY -> for (key in keys) runCatching {
                if (key.startsWith("h:")) History.deleteId(key.removePrefix("h:").toIntOrNull() ?: return@runCatching)
                else App.db.delete("search_history", "id = ?", arrayOf(key.removePrefix("s:")))
            }
            ClearKinds.DOWNLOADS -> for (key in keys) runCatching {
                Downloads.deleteRecord(key.removePrefix("d:").toLongOrNull() ?: return@runCatching, deleteFiles)
            }
            ClearKinds.PASSWORDS -> for (key in keys) runCatching {
                PasswordStore.delete(key.removePrefix("p:").toLongOrNull() ?: return@runCatching)
            }
            ClearKinds.FORMS -> for (key in keys) runCatching {
                App.db.delete("form_data", "id = ?", arrayOf(key.removePrefix("f:")))
            }
        }
        bump()
    }

    fun sizeLabel(kind: String, v: Long?): String =
        if (kind == ClearKinds.CACHE) fmtSize(v ?: -1) else String.format(L("共 %d 项"), v ?: 0)

    private fun parentDomains(h: String): List<String> {
        val parts = h.split('.').filter { it.isNotBlank() }
        return (0 until parts.size - 1).map { i -> parts.drop(i).joinToString(".") }
    }

    private fun clearCookies(since: Long?) {
        val cm = CookieManager.getInstance()
        if (since == null) {
            cm.removeAllCookies(null)
            cm.removeSessionCookies(null)
            cm.flush()
            return
        }
        val hosts = HashSet<String>()
        App.db.q("SELECT DISTINCT url FROM history WHERE time >= ?", arrayOf(since.toString())).use { c ->
            while (c.moveToNext()) hostOf(c.str("url")).takeIf { it.isNotBlank() }?.let { hosts.add(it) }
        }
        val domains = HashSet<String>()
        hosts.forEach { parentDomains(it).forEach { d -> domains.add(d) } }
        val expired = HashSet<String>()
        for (d in domains) for (scheme in listOf("https", "http")) {
            val url = "$scheme://$d"
            val header = try { cm.getCookie(url) } catch (_: Exception) { null } ?: continue
            for (pair in header.split(';')) {
                val name = pair.substringBefore('=').trim()
                if (name.isNotEmpty() && name !in expired) {
                    expired.add(name)
                    cm.setCookie(url, "$name=; Max-Age=0; path=/")
                    cm.setCookie(url, "$name=; Max-Age=0; path=/; domain=.$d")
                }
            }
        }
        cm.flush()
    }

    private fun deleteRecursively(f: File) {
        f.listFiles()?.forEach { deleteRecursively(it) }
        f.delete()
    }

    /** [kinds] 选中的项目；[rangeMs] null 表示全部时间；返回释放的缓存字节数 */
    suspend fun clear(kinds: Set<String>, rangeMs: Long?, deleteFiles: Boolean): Long = withContext(Dispatchers.IO) {
        val since = rangeMs?.let { System.currentTimeMillis() - it }
        var freed = 0L
        if (ClearKinds.COOKIES in kinds) try { clearCookies(since) } catch (_: Exception) { }
        if (ClearKinds.CACHE in kinds) try {
            freed = cacheDirs().sumOf { dirSize(it) }
            runCatching { android.webkit.WebView(com.qingfeng.browser.core.App.ctx).clearCache(true) }
            cacheDirs().forEach { deleteRecursively(it) }
        } catch (_: Exception) { }
        if (ClearKinds.HISTORY in kinds) {
            try {
                if (since == null) {
                    History.clearAll()
                    App.db.delete("search_history", "1=1")
                } else {
                    History.deleteBetween(since, System.currentTimeMillis())
                    App.db.delete("search_history", "time >= ?", arrayOf(since.toString()))
                }
            } catch (_: Exception) { }
        }
        if (ClearKinds.FORMS in kinds) try { if (since == null) FormData.deleteAll() else FormData.deleteSince(since) } catch (_: Exception) { }
        if (ClearKinds.DOWNLOADS in kinds) {
            try {
                val files = ArrayList<String>()
                if (deleteFiles) {
                    val expr = "(CASE WHEN finishTime > 0 THEN finishTime ELSE createTime END)"
                    val where = if (since == null) "1=1" else "$expr >= ?"
                    val args = if (since == null) null else arrayOf(since.toString())
                    App.db.q("SELECT filePath FROM downloads WHERE $where", args).use { c ->
                        while (c.moveToNext()) if (c.str("filePath").isNotBlank()) files.add(c.str("filePath"))
                    }
                }
                if (since == null) App.db.delete("downloads", "1=1")
                else {
                    val expr = "(CASE WHEN finishTime > 0 THEN finishTime ELSE createTime END)"
                    App.db.delete("downloads", "$expr >= ?", arrayOf(since.toString()))
                }
                files.forEach { p -> try { File(p).takeIf { it.exists() }?.delete() } catch (_: Exception) { } }
            } catch (_: Exception) { }
        }
        if (ClearKinds.PASSWORDS in kinds) try { if (since == null) PasswordStore.deleteAll() else PasswordStore.deleteSince(since) } catch (_: Exception) { }
        bump()
        freed
    }
}

/** 记住上次勾选的清除项，避免再次进入被默认勾选误导 */
private object ClearPrefs {
    private const val SP = "clear_data_selection"
    private fun sp() = App.ctx.getSharedPreferences(SP, android.content.Context.MODE_PRIVATE)
    fun load(): Set<String> {
        val raw = sp().getString("kinds", null) ?: return setOf(ClearKinds.CACHE)
        return raw.split(',').filter { it in ClearKinds.ALL }.toSet()
    }
    fun save(kinds: Set<String>) {
        sp().edit().putString("kinds", kinds.joinToString(",")).apply()
    }
}

/** 清除内容（底部弹层与整页共用） */
@Composable
fun ClearDataContent(
    selected: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    range: Int,
    onRange: (Int) -> Unit,
    deleteFiles: Boolean,
    onDeleteFiles: (Boolean) -> Unit,
    sizes: Map<String, Long>?,
    onOpenDetail: ((String) -> Unit)? = null,
) {
    val c = colors()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        QText(L("时间范围"), fontSize = 13.sp, color = c.sub, modifier = Modifier.padding(bottom = 8.dp))
        Segmented((0..3).map { ClearKinds.rangeLabel(it) }, range, onRange)
        Spacer(Modifier.height(14.dp))
        ClearKinds.ALL.forEach { kind ->
            Row(
                Modifier.fillMaxWidth().tap { onToggle(kind, kind !in selected) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QCheck(kind in selected, { onToggle(kind, it) })
                Spacer(Modifier.width(12.dp))
                QText(ClearKinds.label(kind), fontSize = 15.sp, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                QText(
                    if (sizes == null) "-" else ClearData.sizeLabel(kind, sizes[kind]),
                    color = c.sub, fontSize = 13.sp,
                )
                if (onOpenDetail != null && kind != ClearKinds.CACHE) {
                    Spacer(Modifier.width(8.dp))
                    QIconButton("chevron_right", { onOpenDetail(kind) }, size = 28.dp, iconSize = 15.dp, tint = c.sub)
                }
            }
            if (kind == ClearKinds.HISTORY) {
                QText(
                    L("可开启“退出应用时清空历史记录”，每次退出时自动清除"),
                    color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(start = 32.dp, bottom = 4.dp),
                )
            }
            if (kind == ClearKinds.CACHE) {
                QText(
                    if (range == 0) L("缓存只能整体清除")
                    else L("缓存无法按时间拆分，统计与清除均按整体"),
                    color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(start = 32.dp, bottom = 4.dp),
                )
            }
            if (kind == ClearKinds.DOWNLOADS && ClearKinds.DOWNLOADS in selected) {
                Row(
                    Modifier.fillMaxWidth().tap { onDeleteFiles(!deleteFiles) }.padding(start = 16.dp, top = 2.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QCheck(deleteFiles, { onDeleteFiles(it) }, size = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    QText(L("同时删除已下载的文件"), color = c.sub, fontSize = 14.sp)
                }
            }
            if (kind != ClearKinds.ALL.last()) Spacer(Modifier.height(6.dp))
        }
    }
}

/** 清除浏览数据底部弹层 */
@Composable
fun ClearDataSheet(onDismiss: () -> Unit) {
    var selected by remember { mutableStateOf(ClearPrefs.load()) }
    var range by remember { mutableStateOf(0) }
    var deleteFiles by remember { mutableStateOf(false) }
    var sizes by remember { mutableStateOf<Map<String, Long>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val revision by ClearData.revision.collectAsState()
    val toggle: (String, Boolean) -> Unit = { k, v ->
        selected = if (v) selected + k else selected - k
        ClearPrefs.save(selected)
    }
    LaunchedEffect(range, revision) {
        sizes = try { ClearData.sizes(ClearKinds.RANGES[range]) } catch (_: Exception) { null }
    }
    Sheet(onDismiss) {
        SheetHeader(L("清除浏览数据"), onDismiss)
        ClearDataContent(
            selected, toggle, range, { range = it }, deleteFiles, { deleteFiles = it }, sizes,
            onOpenDetail = { kind -> onDismiss(); Router.push("clear_detail", mapOf("kind" to kind, "range" to range.toString())) },
        )
        Spacer(Modifier.height(12.dp))
        QButton(
            L("清除数据"), { if (!busy) confirm = true }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            style = BtnStyle.Danger, enabled = selected.isNotEmpty() && !busy,
        )
        Spacer(Modifier.height(20.dp))
    }
    if (confirm) {
        ConfirmDialog(
            title = L("清除浏览数据"),
            message = L("确定要清除所选数据吗？此操作无法撤销。"),
            onConfirm = {
                confirm = false
                busy = true
                doClear(selected, ClearKinds.RANGES[range], deleteFiles) { busy = false; onDismiss() }
            },
            onDismiss = { confirm = false }, danger = true, confirmText = L("清除"),
        )
    }
}

private fun doClear(kinds: Set<String>, rangeMs: Long?, deleteFiles: Boolean, done: () -> Unit) {
    AppScope.launch {
        try {
            ClearData.clear(kinds, rangeMs, deleteFiles)
            Toasts.show(L("已清除所选数据"))
        } catch (_: Exception) {
            Toasts.show(L("清除失败"))
        }
        done()
    }
}

/** 清除浏览数据整页（route "clear_data"） */
@Composable
fun ClearDataScreen() {
    var selected by remember { mutableStateOf(ClearPrefs.load()) }
    var range by remember { mutableStateOf(0) }
    var deleteFiles by remember { mutableStateOf(false) }
    var sizes by remember { mutableStateOf<Map<String, Long>?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val revision by ClearData.revision.collectAsState()
    val toggle: (String, Boolean) -> Unit = { k, v ->
        selected = if (v) selected + k else selected - k
        ClearPrefs.save(selected)
    }
    LaunchedEffect(range, revision) {
        sizes = try { ClearData.sizes(ClearKinds.RANGES[range]) } catch (_: Exception) { null }
    }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("清除浏览数据"), { Router.pop() })
        ClearDataContent(
            selected, toggle, range, { range = it }, deleteFiles, { deleteFiles = it }, sizes,
            onOpenDetail = { kind -> Router.push("clear_detail", mapOf("kind" to kind, "range" to range.toString())) },
        )
        Spacer(Modifier.height(16.dp))
        QButton(
            L("清除数据"), { if (!busy) confirm = true }, Modifier.fillMaxWidth(),
            style = BtnStyle.Danger, enabled = selected.isNotEmpty() && !busy,
        )
        Spacer(Modifier.height(24.dp))
    }
    if (confirm) {
        ConfirmDialog(
            title = L("清除浏览数据"),
            message = L("确定要清除所选数据吗？此操作无法撤销。"),
            onConfirm = {
                confirm = false
                busy = true
                doClear(selected, ClearKinds.RANGES[range], deleteFiles) { busy = false; Router.pop() }
            },
            onDismiss = { confirm = false }, danger = true, confirmText = L("清除"),
        )
    }
}


/** 清除数据详情：Cookie/历史/下载/密码/表单逐项勾选，默认全选 */
@Composable
fun ClearDetailScreen(args: Map<String, String>) {
    val c = colors()
    val kind = args["kind"].orEmpty().takeIf { it in ClearKinds.ALL } ?: ClearKinds.COOKIES
    val range = args["range"]?.toIntOrNull()?.coerceIn(0, ClearKinds.RANGES.lastIndex) ?: 0
    val since = ClearKinds.RANGES[range]?.let { System.currentTimeMillis() - it }
    var items by remember { mutableStateOf<List<ClearItem>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var deleteFiles by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(kind, range, reload) {
        loading = true
        val list = try { loadClearItems(kind, since) } catch (_: Exception) { emptyList() }
        items = list
        // 进入详情页默认全选：用户可以直接清除，也可以取消不想清的项目。
        selected = list.map { it.key }.toSet()
        loading = false
    }
    BackHandler { Router.pop() }

    Column(Modifier.fillMaxSize()) {
        ActionBar(L(ClearKinds.label(kind)), { Router.pop() }) {
            if (items.isNotEmpty()) {
                QText(
                    if (selected.size == items.size) L("取消全选") else L("全选"),
                    color = c.primary, fontSize = 13.sp,
                    modifier = Modifier.tap {
                        selected = if (selected.size == items.size) emptySet() else items.map { it.key }.toSet()
                    }.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            QText(
                String.format(L("时间范围：%s"), L(ClearKinds.rangeLabel(range))),
                color = c.sub, fontSize = 12.sp, modifier = Modifier.weight(1f),
            )
            QText(String.format(L("已选 %d / %d"), selected.size, items.size), color = c.sub, fontSize = 12.sp)
        }
        if (kind == ClearKinds.DOWNLOADS) {
            Row(
                Modifier.fillMaxWidth().tap { deleteFiles = !deleteFiles }.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QCheck(deleteFiles, { deleteFiles = it }, size = 18.dp)
                Spacer(Modifier.width(10.dp))
                QText(L("同时删除已下载的文件"), color = c.sub, fontSize = 13.sp)
            }
        }
        when {
            loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { Loading() }
            items.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                QText(L("当前时间范围没有可清除的记录"), color = c.sub, fontSize = 14.sp)
            }
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(items, key = { it.key }) { item ->
                    Row(
                        Modifier.fillMaxWidth().tap {
                            selected = if (item.key in selected) selected - item.key else selected + item.key
                        }.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        QCheck(item.key in selected, { on ->
                            selected = if (on) selected + item.key else selected - item.key
                        }, size = 20.dp)
                        Spacer(Modifier.width(12.dp))
                        if (item.host.isNotBlank()) {
                            SiteIcon("https://${item.host}", 30.dp, radius = 8.dp, placeholder = "globe", showLetter = true)
                            Spacer(Modifier.width(10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            QText(item.title, fontSize = 14.sp, maxLines = 2)
                            if (item.subtitle.isNotBlank()) {
                                QText(item.subtitle, color = c.sub, fontSize = 11.sp, maxLines = 2)
                            }
                        }
                        if (item.time > 0) QText(fmtTime(item.time), color = c.sub, fontSize = 11.sp)
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
        QButton(
            String.format(L("清除选中（%d）"), selected.size),
            { if (!busy) confirm = true },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            style = BtnStyle.Danger,
            enabled = selected.isNotEmpty() && !busy,
        )
        Spacer(Modifier.height(14.dp))
    }

    if (confirm) {
        ConfirmDialog(
            title = L("清除所选记录"),
            message = L("只清除你勾选的条目，未勾选的内容会保留。此操作无法撤销。"),
            onConfirm = {
                confirm = false
                busy = true
                AppScope.launch {
                    try {
                        ClearData.clearSelected(kind, selected, deleteFiles)
                        Toasts.show(L("已清除所选记录"))
                        reload++
                    } catch (_: Exception) {
                        Toasts.show(L("清除失败"))
                    }
                    busy = false
                }
            },
            onDismiss = { confirm = false },
            danger = true, confirmText = L("清除"),
        )
    }
}

private suspend fun loadClearItems(kind: String, since: Long?): List<ClearItem> = when (kind) {
    ClearKinds.COOKIES -> ClearData.cookieEntries(since).map {
        ClearItem("c:${it.key}", it.host, it.name, it.host, 0)
    }
    ClearKinds.HISTORY -> ClearData.historyEntries(since)
    ClearKinds.DOWNLOADS -> ClearData.downloadEntries(since)
    ClearKinds.PASSWORDS -> ClearData.passwordEntries(since)
    ClearKinds.FORMS -> ClearData.formEntries(since)
    else -> emptyList()
}
