package com.qingfeng.browser.features.permissions

import android.webkit.CookieManager
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.qingfeng.browser.core.hostOf
import com.qingfeng.browser.core.str
import com.qingfeng.browser.features.history.History
import com.qingfeng.browser.features.passwords.FormData
import com.qingfeng.browser.features.passwords.PasswordStore
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QCheck
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.Segmented
import com.qingfeng.browser.ui.Sheet
import com.qingfeng.browser.ui.SheetHeader
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.Dispatchers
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
        1 -> L("最近1小时")
        2 -> L("最近24小时")
        else -> L("最近7天")
    }
}

/** 实际的清除逻辑，全部在 IO 线程执行 */
object ClearData {
    private fun cacheDirs(): List<File> =
        App.ctx.cacheDir.listFiles()?.filter { it.isDirectory && it.name.lowercase().contains("webview") } ?: emptyList()

    private fun dirSize(f: File): Long {
        if (f.isFile) return f.length()
        var s = 0L
        f.listFiles()?.forEach { s += dirSize(it) }
        return s
    }

    /** 计算各项大小；缓存为字节数，其余为条数 */
    suspend fun sizes(): Map<String, Long> = withContext(Dispatchers.IO) {
        val m = HashMap<String, Long>()
        try {
            // Cookie：按历史记录中的站点统计
            val hosts = ArrayList<String>()
            App.db.q("SELECT DISTINCT url FROM history ORDER BY time DESC LIMIT 4000").use { c ->
                while (c.moveToNext() && hosts.size < 2000) {
                    val h = hostOf(c.str("url"))
                    if (h.isNotBlank() && !hosts.contains(h)) hosts.add(h)
                }
            }
            val cm = CookieManager.getInstance()
            var n = 0
            for (h in hosts) {
                val header = try { cm.getCookie("https://$h") } catch (_: Exception) { null } ?: continue
                n += header.split(';').count { it.contains('=') }
            }
            m[ClearKinds.COOKIES] = n.toLong()
        } catch (_: Exception) {
        }
        try {
            m[ClearKinds.CACHE] = cacheDirs().sumOf { dirSize(it) }
        } catch (_: Exception) {
        }
        try { m[ClearKinds.HISTORY] = App.db.long("SELECT count(*) FROM history") } catch (_: Exception) { }
        try { m[ClearKinds.FORMS] = App.db.long("SELECT count(*) FROM form_data") } catch (_: Exception) { }
        try { m[ClearKinds.DOWNLOADS] = App.db.long("SELECT count(*) FROM downloads") } catch (_: Exception) { }
        try { m[ClearKinds.PASSWORDS] = App.db.long("SELECT count(*) FROM passwords") } catch (_: Exception) { }
        m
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
                    val where = if (since == null) "1=1" else "(finishTime >= ? OR (status < 3 AND createTime >= ?))"
                    val args = if (since == null) null else arrayOf(since.toString(), since.toString())
                    App.db.q("SELECT filePath FROM downloads WHERE $where", args).use { c ->
                        while (c.moveToNext()) if (c.str("filePath").isNotBlank()) files.add(c.str("filePath"))
                    }
                }
                if (since == null) App.db.delete("downloads", "1=1")
                else App.db.delete("downloads", "finishTime >= ? OR (status < 3 AND createTime >= ?)", arrayOf(since.toString(), since.toString()))
                files.forEach { p -> try { File(p).takeIf { it.exists() }?.delete() } catch (_: Exception) { } }
            } catch (_: Exception) { }
        }
        if (ClearKinds.PASSWORDS in kinds) try { if (since == null) PasswordStore.deleteAll() else PasswordStore.deleteSince(since) } catch (_: Exception) { }
        freed
    }
}

/** 记住上次勾选的清除项，避免再次进入被默认勾选误导 */
private object ClearPrefs {
    private const val SP = "clear_data_selection"
    private fun sp() = App.ctx.getSharedPreferences(SP, android.content.Context.MODE_PRIVATE)
    fun load(): Set<String> {
        val raw = sp().getString("kinds", null) ?: return setOf(ClearKinds.COOKIES, ClearKinds.CACHE, ClearKinds.HISTORY)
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
            }
            if (kind == ClearKinds.HISTORY) {
                QText(
                    L("可开启“退出应用时清空历史记录”，每次退出时自动清除"),
                    color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(start = 32.dp, bottom = 4.dp),
                )
            }
            if (kind == ClearKinds.CACHE) {
                QText(L("缓存只能整体清除"), color = c.sub, fontSize = 12.sp, modifier = Modifier.padding(start = 32.dp, bottom = 4.dp))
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
    val toggle: (String, Boolean) -> Unit = { k, v ->
        selected = if (v) selected + k else selected - k
        ClearPrefs.save(selected)
    }
    LaunchedEffect(Unit) { sizes = try { ClearData.sizes() } catch (_: Exception) { null } }
    Sheet(onDismiss) {
        SheetHeader(L("清除浏览数据"), onDismiss)
        ClearDataContent(selected, toggle, range, { range = it }, deleteFiles, { deleteFiles = it }, sizes)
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
    val toggle: (String, Boolean) -> Unit = { k, v ->
        selected = if (v) selected + k else selected - k
        ClearPrefs.save(selected)
    }
    LaunchedEffect(Unit) { sizes = try { ClearData.sizes() } catch (_: Exception) { null } }
    BackHandler { Router.pop() }
    Column(Modifier.fillMaxSize()) {
        ActionBar(L("清除浏览数据"), { Router.pop() })
        ClearDataContent(selected, toggle, range, { range = it }, deleteFiles, { deleteFiles = it }, sizes)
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
