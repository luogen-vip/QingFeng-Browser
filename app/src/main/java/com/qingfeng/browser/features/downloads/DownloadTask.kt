package com.qingfeng.browser.features.downloads

import android.content.ContentValues
import android.database.Cursor
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.long
import com.qingfeng.browser.core.str

/** 下载任务。status 取值见 STATUS_* 常量；source：0 网页下载，1 保存图片，2 导出文件。 */
data class DownloadTask(
    val id: Long,
    val url: String,
    val fileName: String,
    val filePath: String,
    val mime: String,
    val totalBytes: Long,
    val receivedBytes: Long,
    val status: Int,
    val error: String,
    val referer: String,
    val createTime: Long,
    val finishTime: Long,
    val source: Int,
) {
    val running: Boolean get() = status == STATUS_RUNNING
    val done: Boolean get() = status == STATUS_DONE
    val active: Boolean get() = status == STATUS_WAITING || status == STATUS_RUNNING
    val apk: Boolean get() = fileName.lowercase().endsWith(".apk")

    companion object {
        const val STATUS_WAITING = 0
        const val STATUS_RUNNING = 1
        const val STATUS_PAUSED = 2
        const val STATUS_DONE = 3
        const val STATUS_FAILED = 4
        /** 无痕网页下载：关闭无痕标签时连同记录和文件一起删除 */
        const val SOURCE_INCOGNITO = 3
    }
}

/** 任务行中不属于 [DownloadTask] 的附加字段 */
class TaskExtra(
    val cookies: String,
    val tree: String,
    val ua: String = "",
    /** 主线路失败后依次尝试的备用镜像 */
    val mirrors: List<String> = emptyList(),
)

private const val COLS =
    "id,url,fileName,filePath,mime,totalBytes,receivedBytes,status,error,referer,createTime,finishTime,source,cookies,tree,ua"

private fun Cursor.toTask() = DownloadTask(
    id = long("id"), url = str("url"), fileName = str("fileName"), filePath = str("filePath"), mime = str("mime"),
    totalBytes = long("totalBytes"), receivedBytes = long("receivedBytes"), status = int("status"), error = str("error"),
    referer = str("referer"), createTime = long("createTime"), finishTime = long("finishTime"), source = int("source"),
)

private fun Cursor.int(col: String): Int = getColumnIndex(col).let { if (it < 0) 0 else getInt(it) }

/** downloads 表的读写。所有 SQL 均使用显式列名。 */
internal object TaskStore {
    @Volatile private var schemaReady = false

    /** 给旧库补上后来增加的列；只补真正缺失的列，并把失败暴露到日志。 */
    @Synchronized
    fun migrate() {
        if (schemaReady) return
        val existing = HashSet<String>()
        try {
            App.db.q("PRAGMA table_info(downloads)").use { c ->
                while (c.moveToNext()) existing.add(c.getString(c.getColumnIndexOrThrow("name")))
            }
        } catch (_: Exception) {
        }
        for ((name, ddl) in listOf(
            "cookies" to "cookies TEXT NOT NULL DEFAULT ''",
            "tree" to "tree TEXT NOT NULL DEFAULT ''",
            "ua" to "ua TEXT NOT NULL DEFAULT ''",
        )) {
            if (name in existing) continue
            try {
                App.db.exec("ALTER TABLE downloads ADD COLUMN $ddl")
                existing.add(name)
            } catch (e: Exception) {
                android.util.Log.w("TaskStore", "add downloads.$name failed", e)
            }
        }
        schemaReady = "tree" in existing && "cookies" in existing && "ua" in existing
    }

    fun all(): List<Pair<DownloadTask, TaskExtra>> {
        migrate()
        val out = ArrayList<Pair<DownloadTask, TaskExtra>>()
        try {
            App.db.q("SELECT $COLS FROM downloads ORDER BY id DESC").use { c ->
                while (c.moveToNext()) out.add(c.toTask() to TaskExtra(c.str("cookies"), c.str("tree"), c.str("ua")))
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun insert(
        url: String, fileName: String, mime: String, referer: String, source: Int, cookies: String, tree: String,
        status: Int, filePath: String = "", total: Long = 0, received: Long = 0, finishTime: Long = 0, error: String = "",
    ): Long {
        migrate()
        val v = ContentValues().apply {
            put("url", url); put("fileName", fileName); put("filePath", filePath); put("mime", mime)
            put("totalBytes", total); put("receivedBytes", received); put("status", status); put("error", error)
            put("referer", referer); put("createTime", System.currentTimeMillis()); put("finishTime", finishTime)
            put("source", source); put("cookies", cookies); put("tree", tree)
        }
        return try {
            App.db.insert("downloads", v)
        } catch (e: Exception) {
            android.util.Log.e("TaskStore", "insert download failed", e)
            -1L
        }
    }

    fun setUserAgent(id: Long, ua: String) {
        App.db.exec("UPDATE downloads SET ua=? WHERE id=?", arrayOf(ua, id))
    }

    fun update(t: DownloadTask, progressOnly: Boolean = false) {
        val v = ContentValues().apply {
            put("fileName", t.fileName); put("filePath", t.filePath); put("mime", t.mime)
            put("totalBytes", t.totalBytes); put("receivedBytes", t.receivedBytes)
            if (!progressOnly) {
                put("status", t.status); put("error", t.error); put("finishTime", t.finishTime)
            }
        }
        App.db.update("downloads", v, "id=?", arrayOf(t.id.toString()))
    }

    fun delete(id: Long) {
        App.db.delete("downloads", "id=?", arrayOf(id.toString()))
    }
}

/** 距离/时间等下载列表用的小工具 */
internal fun fmtEta(seconds: Long): String {
    if (seconds < 0 || seconds > 3600L * 24 * 30) return ""
    if (seconds < 60) return L("%d 秒").format(seconds)
    if (seconds < 3600) return L("%d 分 %d 秒").format(seconds / 60, seconds % 60)
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    return if (m == 0L) L("%d 小时").format(h) else L("%d 小时 %d 分").format(h, m)
}
