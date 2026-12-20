package com.qingfeng.browser.features.history

import android.content.ContentValues
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.int
import com.qingfeng.browser.core.long
import com.qingfeng.browser.core.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HistoryItem(
    val id: Int,
    val url: String,
    val title: String,
    val time: Long,
    val visits: Int,
)

/**
 * 历史记录存储。[visit] 供浏览器页面加载完成时在主线程调用，只做一次异步派发，不阻塞页面。
 */
object History {
    const val MAX_ROWS = 20000
    const val DAY_MS = 86400000L

    private val _changed = MutableStateFlow(0L)
    /** 修改计数器，任何写操作后 +1 */
    val changed: StateFlow<Long> = _changed

    private val db get() = App.db

    private fun bump() { _changed.value = _changed.value + 1 }

    private fun read(c: android.database.Cursor): HistoryItem = HistoryItem(
        id = c.int("id"), url = c.str("url"), title = c.str("title"), time = c.long("time"), visits = c.int("visits"),
    )

    /** 记录一次访问：同一网址更新时间、标题并把访问次数 +1 */
    fun visit(url: String, title: String) {
        val u = url.trim()
        if (u.isEmpty() || u.startsWith("about:")) return
        AppScope.launch {
            try {
                withContext(Dispatchers.IO) { record(u, title) }
            } catch (_: Exception) {
            }
        }
    }

    /** 同步写入（供备份恢复等需要立即落盘的场景） */
    fun record(url: String, title: String) {
        val t = System.currentTimeMillis()
        db.tx {
            val n = db.update(
                "history",
                ContentValues().apply { put("time", t); put("title", title) },
                "url=?", arrayOf(url),
            )
            if (n > 0) {
                // 直接在旧值上递增；之前先置 0 再加 1 会让 visits 永远停在 1。
                db.exec("UPDATE history SET visits=visits+1 WHERE url=?", arrayOf(url))
            } else {
                db.insert(
                    "history",
                    ContentValues().apply { put("url", url); put("title", title); put("time", t); put("visits", 1) },
                )
            }
            if (db.long("SELECT COUNT(*) FROM history") > MAX_ROWS) {
                db.exec("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY time DESC, id DESC LIMIT $MAX_ROWS)")
            }
        }
        bump()
    }

    fun all(): List<HistoryItem> =
        db.q("SELECT * FROM history ORDER BY time DESC, id DESC").use { c ->
            ArrayList<HistoryItem>(c.count).also { list -> while (c.moveToNext()) list.add(read(c)) }
        }

    /** 超出上限时删除最旧的记录 */
    fun trim() {
        if (db.long("SELECT COUNT(*) FROM history") > MAX_ROWS) {
            db.exec("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY time DESC, id DESC LIMIT $MAX_ROWS)")
        }
    }

    /** 数据被外部批量修改后刷新界面 */
    fun notifyChanged() = bump()

    fun count(): Int = db.long("SELECT COUNT(*) FROM history").toInt()

    fun search(q: String): List<HistoryItem> {
        val needle = q.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return all().filter { it.title.lowercase().contains(needle) || it.url.lowercase().contains(needle) }.take(500)
    }

    fun deleteUrl(url: String) {
        db.delete("history", "url=?", arrayOf(url))
        bump()
    }

    fun deleteId(id: Int) {
        db.delete("history", "id=?", arrayOf(id.toString()))
        bump()
    }

    fun deleteOlderThan(timeMs: Long) {
        db.delete("history", "time<?", arrayOf(timeMs.toString()))
        bump()
    }

    /** 删除时间段 [from, to) 内的记录 */
    fun deleteBetween(from: Long, to: Long) {
        db.exec("DELETE FROM history WHERE time>=? AND time<?", arrayOf(from, to))
        bump()
    }

    fun clearAll() {
        db.delete("history", "1=1")
        bump()
    }

    /** 某条记录所在自然日的零点时间 */
    fun dayStart(ms: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = ms
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** 按天分组，保持时间倒序 */
    fun group(items: List<HistoryItem>): List<Pair<String, List<HistoryItem>>> {
        val out = ArrayList<Pair<String, List<HistoryItem>>>()
        for (h in items) {
            val day = com.qingfeng.browser.core.fmtDay(h.time)
            val last = out.lastOrNull()
            if (last != null && last.first == day) out[out.lastIndex] = last.first to (last.second + h)
            else out.add(day to listOf(h))
        }
        return out
    }
}
