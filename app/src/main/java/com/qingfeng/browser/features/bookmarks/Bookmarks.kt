package com.qingfeng.browser.features.bookmarks

import android.content.ContentValues
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.qingfeng.browser.core.int
import com.qingfeng.browser.core.long
import com.qingfeng.browser.core.str

/** 一条书签或文件夹。[isFolder] 为 1 时是文件夹，此时 [url] 为空。parentId = 0 表示根目录。 */
data class Bookmark(
    val id: Int,
    val parentId: Int,
    val title: String,
    val url: String,
    val isFolder: Int,
    val ord: Int,
    val created: Long,
)

private fun read(c: android.database.Cursor): List<Bookmark> = ArrayList<Bookmark>(c.count).also { list ->
    while (c.moveToNext()) {
        list.add(
            Bookmark(
                id = c.int("id"), parentId = c.int("parentId"), title = c.str("title"), url = c.str("url"),
                isFolder = c.int("isFolder"), ord = c.int("ord"), created = c.long("created"),
            ),
        )
    }
}

/**
 * 书签存储。所有方法同步执行，查询都很轻量，可直接在主线程调用。
 * 任何修改之后 [changed] 自增，界面据此刷新。
 */
object Bookmarks {
    private val _changed = MutableStateFlow(0L)
    /** 修改计数器，任何写操作后 +1 */
    val changed: StateFlow<Long> = _changed

    private val db get() = App.db

    private fun bump() { _changed.value = _changed.value + 1 }

    private fun cv(parentId: Int, title: String, url: String, isFolder: Int, ord: Int): ContentValues = ContentValues().apply {
        put("parentId", parentId)
        put("title", title)
        put("url", url)
        put("isFolder", isFolder)
        put("ord", ord)
        put("created", System.currentTimeMillis())
    }

    /** 某个文件夹内的条目：文件夹在前，其余按 ord、再按创建时间排序 */
    fun list(parentId: Int): List<Bookmark> =
        db.q(
            "SELECT * FROM bookmarks WHERE parentId=? ORDER BY isFolder DESC, ord ASC, id ASC",
            arrayOf(parentId.toString()),
        ).use { read(it) }

    fun all(): List<Bookmark> = db.q("SELECT * FROM bookmarks ORDER BY isFolder DESC, ord ASC, id ASC").use { read(it) }

    fun get(id: Int): Bookmark? =
        db.q("SELECT * FROM bookmarks WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) read(it).first() else null }

    fun folders(): List<Bookmark> = db.q("SELECT * FROM bookmarks WHERE isFolder=1 ORDER BY title ASC").use { read(it) }

    /** 从根目录到某文件夹的路径（含该文件夹） */
    fun path(folderId: Int): List<Bookmark> {
        val out = ArrayList<Bookmark>()
        var cur: Bookmark? = get(folderId)
        var guard = 0
        while (cur != null && guard++ < 64) {
            out.add(0, cur)
            cur = if (cur!!.parentId == 0) null else get(cur!!.parentId)
        }
        return out
    }

    /** 文件夹 [folderId] 及其全部子孙文件夹的 id */
    fun descendantFolders(folderId: Int): Set<Int> {
        val out = HashSet<Int>()
        out.add(folderId)
        val all = folders()
        var grew = true
        while (grew) {
            grew = false
            for (f in all) {
                if (f.id !in out && f.parentId in out) { out.add(f.id); grew = true }
            }
        }
        return out
    }

    /** 递归搜索标题或网址（不区分大小写的子串匹配） */
    fun search(q: String): List<Bookmark> {
        val needle = q.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return all().filter { it.isFolder == 0 && (it.title.lowercase().contains(needle) || it.url.lowercase().contains(needle)) }
    }

    fun isBookmarked(url: String): Boolean =
        db.long("SELECT COUNT(*) FROM bookmarks WHERE isFolder=0 AND url=?", arrayOf(url)) > 0

    fun titleOf(url: String): String? = db.string("SELECT title FROM bookmarks WHERE isFolder=0 AND url=? LIMIT 1", arrayOf(url))

    private fun nextOrd(parentId: Int, isFolder: Int): Int =
        (db.long("SELECT IFNULL(MAX(ord),-1)+1 FROM bookmarks WHERE parentId=? AND isFolder=?", arrayOf(parentId.toString(), isFolder.toString()))).toInt()

    /** 把网页加入根目录（若已存在则更新标题） */
    fun add(url: String, title: String) = addIn(0, title, url)

    fun addIn(parentId: Int, title: String, url: String): Long {
        val t = title.trim().ifBlank { url }
        val dup = db.q(
            "SELECT id FROM bookmarks WHERE parentId=? AND isFolder=0 AND url=? LIMIT 1",
            arrayOf(parentId.toString(), url),
        ).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        if (dup != 0) {
            db.update("bookmarks", ContentValues().apply { put("title", t) }, "id=?", arrayOf(dup.toString()))
            bump()
            return dup.toLong()
        }
        val id = db.insert("bookmarks", cv(parentId, t, url, 0, nextOrd(parentId, 0)))
        bump()
        return id
    }

    fun addFolder(parentId: Int, title: String): Long {
        val id = db.insert("bookmarks", cv(parentId, title.trim().ifBlank { L("新建文件夹") }, "", 1, nextOrd(parentId, 1)))
        bump()
        return id
    }

    fun update(id: Int, title: String, url: String) {
        db.update("bookmarks", ContentValues().apply {
            put("title", title.trim().ifBlank { url })
            put("url", url.trim())
        }, "id=?", arrayOf(id.toString()))
        bump()
    }

    fun rename(id: Int, title: String) {
        db.update("bookmarks", ContentValues().apply { put("title", title.trim()) }, "id=?", arrayOf(id.toString()))
        bump()
    }

    /** 移动到另一个文件夹（放到末尾）。目标为自身或自身的子孙文件夹时忽略。 */
    fun moveTo(id: Int, newParentId: Int) {
        val item = get(id) ?: return
        if (item.parentId == newParentId) return
        if (item.isFolder == 1 && newParentId in descendantFolders(id)) return
        db.update(
            "bookmarks",
            ContentValues().apply { put("parentId", newParentId); put("ord", nextOrd(newParentId, item.isFolder)) },
            "id=?", arrayOf(id.toString()),
        )
        bump()
    }

    /** 删除一条。删除文件夹时，其中的内容移动到上一级，不删除任何书签。 */
    fun delete(id: Int) {
        val item = get(id) ?: return
        db.tx {
            if (item.isFolder == 1) {
                db.exec("UPDATE bookmarks SET parentId=? WHERE parentId=?", arrayOf(item.parentId, id))
            }
            db.delete("bookmarks", "id=?", arrayOf(id.toString()))
        }
        bump()
    }

    /** 上移/下移。文件夹与书签不互相穿插。 */
    fun moveBy(id: Int, delta: Int) {
        val item = get(id) ?: return
        val sibs = list(item.parentId)
        val i = sibs.indexOfFirst { it.id == id }
        if (i < 0) return
        val j = i + delta
        if (j < 0 || j >= sibs.size || sibs[j].isFolder != item.isFolder) return
        db.tx {
            db.exec("UPDATE bookmarks SET ord=? WHERE id=?", arrayOf(j, id))
            db.exec("UPDATE bookmarks SET ord=? WHERE id=?", arrayOf(i, sibs[j].id))
        }
        bump()
    }

    fun remove(url: String) {
        db.delete("bookmarks", "isFolder=0 AND url=?", arrayOf(url))
        bump()
    }

    fun count(): Int = db.long("SELECT COUNT(*) FROM bookmarks WHERE isFolder=0").toInt()
}
