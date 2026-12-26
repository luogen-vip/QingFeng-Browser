package com.qingfeng.browser.core

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * 本地数据库。各功能模块共用一个 SQLite 文件，建表语句集中在 [Tables]。
 */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "qf_browser.db", null, VERSION) {

    companion object {
        const val VERSION = 2
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(false)
    }

    override fun onCreate(db: SQLiteDatabase) {
        Tables.ALL.forEach(db::execSQL)
        Tables.INDEXES.forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1.0.1 的 downloads 表没有 cookies/tree/ua；老用户升级时补齐，否则下载/导出 PDF 会因 SQL 报错闪退。
        if (oldVersion < 2) {
            for (col in listOf("cookies TEXT NOT NULL DEFAULT ''", "tree TEXT NOT NULL DEFAULT ''", "ua TEXT NOT NULL DEFAULT ''")) {
                try { db.execSQL("ALTER TABLE downloads ADD COLUMN $col") } catch (_: Exception) { }
            }
        }
    }

    fun q(sql: String, args: Array<String>? = null): Cursor =
        readableDatabase.rawQuery(sql, args)

    fun long(sql: String, args: Array<String>? = null): Long {
        readableDatabase.rawQuery(sql, args).use { c -> return if (c.moveToFirst()) c.getLong(0) else 0L }
    }

    fun string(sql: String, args: Array<String>? = null): String? {
        readableDatabase.rawQuery(sql, args).use { c -> return if (c.moveToFirst()) c.getString(0) else null }
    }

    fun insert(table: String, values: ContentValues, conflict: String? = null): Long =
        writableDatabase.insertWithOnConflict(table, null, values, conflictToInt(conflict))

    fun update(table: String, values: ContentValues, where: String, args: Array<String>): Int =
        writableDatabase.update(table, values, where, args)

    fun delete(table: String, where: String, args: Array<String>? = null): Int =
        writableDatabase.delete(table, where, args)

    private val execSqlWithArgs by lazy {
        android.database.sqlite.SQLiteDatabase::class.java.getMethod(
            "execSQL", String::class.java, Array<Any>::class.java,
        )
    }

    /** SQLiteDatabase.execSQL 的 Object[] 在 compileSdk 35 下 Kotlin 空类型推断会打架，走反射保持原行为。 */
    fun exec(sql: String, args: Array<Any?>? = null) {
        if (args == null) writableDatabase.execSQL(sql) else execSqlWithArgs.invoke(writableDatabase, sql, args)
    }

    fun <T> tx(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val r = block()
            db.setTransactionSuccessful()
            return r
        } finally {
            db.endTransaction()
        }
    }

    private fun conflictToInt(c: String?): Int = when (c) {
        "REPLACE" -> SQLiteDatabase.CONFLICT_REPLACE
        "IGNORE" -> SQLiteDatabase.CONFLICT_IGNORE
        else -> SQLiteDatabase.CONFLICT_NONE
    }
}

object Tables {
    val ALL = listOf(
        // 书签：parentId = 0 表示根目录；isFolder=1 为文件夹
        """CREATE TABLE bookmarks(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            parentId INTEGER NOT NULL DEFAULT 0,
            title TEXT NOT NULL,
            url TEXT NOT NULL DEFAULT '',
            isFolder INTEGER NOT NULL DEFAULT 0,
            ord INTEGER NOT NULL DEFAULT 0,
            created INTEGER NOT NULL DEFAULT 0)""",
        "CREATE INDEX idx_bm_parent ON bookmarks(parentId, ord)",
        // 历史记录
        """CREATE TABLE history(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            url TEXT NOT NULL,
            title TEXT NOT NULL DEFAULT '',
            time INTEGER NOT NULL,
            visits INTEGER NOT NULL DEFAULT 1)""",
        "CREATE INDEX idx_hist_time ON history(time DESC)",
        // 搜索历史
        "CREATE TABLE search_history(id INTEGER PRIMARY KEY AUTOINCREMENT, term TEXT NOT NULL UNIQUE ON CONFLICT REPLACE, time INTEGER NOT NULL)",
        // 网站权限：每站一行，值为 allow | deny | ask
        """CREATE TABLE site_permissions(
            host TEXT PRIMARY KEY,
            location TEXT NOT NULL DEFAULT 'ask',
            camera TEXT NOT NULL DEFAULT 'ask',
            microphone TEXT NOT NULL DEFAULT 'ask',
            notifications TEXT NOT NULL DEFAULT 'ask')""",
        // 已保存密码（密文）
        """CREATE TABLE passwords(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            host TEXT NOT NULL,
            username TEXT NOT NULL,
            secret TEXT NOT NULL,
            note TEXT NOT NULL DEFAULT '',
            time INTEGER NOT NULL DEFAULT 0)""",
        "CREATE INDEX idx_pw_host ON passwords(host)",
        // 表单数据（地址、邮箱等）
        """CREATE TABLE form_data(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            host TEXT NOT NULL,
            name TEXT NOT NULL,
            value TEXT NOT NULL,
            time INTEGER NOT NULL DEFAULT 0)""",
        "CREATE INDEX idx_form_host ON form_data(host, name)",
        // 下载任务
        """CREATE TABLE downloads(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            url TEXT NOT NULL,
            fileName TEXT NOT NULL,
            filePath TEXT NOT NULL DEFAULT '',
            mime TEXT NOT NULL DEFAULT '',
            totalBytes INTEGER NOT NULL DEFAULT 0,
            receivedBytes INTEGER NOT NULL DEFAULT 0,
            status INTEGER NOT NULL DEFAULT 0,
            error TEXT NOT NULL DEFAULT '',
            referer TEXT NOT NULL DEFAULT '',
            createTime INTEGER NOT NULL DEFAULT 0,
            finishTime INTEGER NOT NULL DEFAULT 0,
            source INTEGER NOT NULL DEFAULT 0,
            cookies TEXT NOT NULL DEFAULT '',
            tree TEXT NOT NULL DEFAULT '',
            ua TEXT NOT NULL DEFAULT '')""",
        "CREATE INDEX idx_dl_status ON downloads(status, createTime DESC)",
        // RSS 源
        "CREATE TABLE rss_sources(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, url TEXT NOT NULL UNIQUE ON CONFLICT REPLACE, ord INTEGER NOT NULL DEFAULT 0)",
        // 用户脚本
        """CREATE TABLE userscripts(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            source TEXT NOT NULL,
            enabled INTEGER NOT NULL DEFAULT 1,
            ord INTEGER NOT NULL DEFAULT 0,
            addedTime INTEGER NOT NULL DEFAULT 0)""",
        // 标签页（仅普通标签；无痕标签永不落盘）
        """CREATE TABLE tabs_state(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            ord INTEGER NOT NULL DEFAULT 0,
            url TEXT NOT NULL DEFAULT '',
            title TEXT NOT NULL DEFAULT '',
            scrollY INTEGER NOT NULL DEFAULT 0,
            splitUrl TEXT NOT NULL DEFAULT '',
            splitActive INTEGER NOT NULL DEFAULT 0)""",
        // 广告拦截统计
        "CREATE TABLE ad_stats(day TEXT PRIMARY KEY, blocked INTEGER NOT NULL DEFAULT 0)",
    )

    val INDEXES = listOf<String>()
}

/** 行读取小工具 */
fun Cursor.str(col: String): String = getColumnIndex(col).let { if (it < 0) "" else getString(it) ?: "" }
fun Cursor.int(col: String): Int = getColumnIndex(col).let { if (it < 0) 0 else getInt(it) }
fun Cursor.long(col: String): Long = getColumnIndex(col).let { if (it < 0) 0L else getLong(it) }
