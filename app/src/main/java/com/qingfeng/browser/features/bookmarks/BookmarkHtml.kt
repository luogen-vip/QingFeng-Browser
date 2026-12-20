package com.qingfeng.browser.features.bookmarks

import android.net.Uri
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L

/** Netscape 格式书签 HTML 的解析与生成。 */
object BookmarkHtml {

    data class Imported(val folders: Int, val links: Int, val skipped: Int)

    private val TOKEN = Regex(
        """<DT>\s*<H3([^>]*)>(.*?)</H3\s*>|<H3([^>]*)>(.*?)</H3\s*>|<DT>\s*<A\s([^>]*)>(.*?)</A\s*>|<A\s([^>]*HREF[^>]*)>(.*?)</A\s*>|<DL[^>]*>|</DL\s*>""",
        RegexOption.IGNORE_CASE,
    )
    private val HREF = Regex("""HREF\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""", RegexOption.IGNORE_CASE)

    fun unescape(s: String): String {
        if (!s.contains('&')) return s.trim()
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch != '&') { sb.append(ch); i++; continue }
            val semi = s.indexOf(';', i + 1)
            if (semi < 0 || semi - i > 10) { sb.append(ch); i++; continue }
            val e = s.substring(i + 1, semi)
            val rep: String? = when {
                e.startsWith("#x") || e.startsWith("#X") -> e.substring(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
                e.startsWith("#") -> e.substring(1).toIntOrNull()?.let { String(Character.toChars(it)) }
                else -> when (e) {
                    "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""
                    "apos", "#39" -> "'"; "nbsp" -> " "; "ensp" -> " "; "emsp" -> " "
                    "middot" -> "·"; "hellip" -> "…"; "copy" -> "©"; "mdash" -> "—"; "ndash" -> "–"
                    else -> null
                }
            }
            if (rep == null || rep.length == 1 && rep[0].code < 0x20) { sb.append(ch); i++ } else { sb.append(rep); i = semi + 1 }
        }
        return sb.toString().trim()
    }

    fun escape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** 读取文件内容：优先 UTF-8，出现乱码时按 GBK 重试 */
    fun readText(bytes: ByteArray): String {
        fun valid(cs: java.nio.charset.Charset): Boolean = cs.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes)).let { true }
        val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
        val m = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE).find(head)
        val declared = m?.groupValues?.get(1)?.let { try { java.nio.charset.Charset.forName(it) } catch (_: Exception) { null } }
        val candidates = listOfNotNull(declared, Charsets.UTF_8, charset("GBK"))
        for (cs in candidates) {
            try { if (valid(cs)) return String(bytes, cs) } catch (_: Exception) { }
        }
        return String(bytes, Charsets.UTF_8)
    }

    /**
     * 解析并把内容合并进书签库（文件中的文件夹合并到根目录下同名文件夹）。
     * 同一文件夹内网址 + 标题都相同的条目只保留一条。
     */
    fun import(text: String): Imported {
        val db = App.db
        // folderId -> 已有 "url\u0000title"
        val existing = HashMap<Int, MutableSet<String>>()
        db.q("SELECT parentId,url,title,isFolder FROM bookmarks").use { c ->
            while (c.moveToNext()) {
                existing.getOrPut(c.getInt(0)) { HashSet() }.add(c.getString(1) + "\u0000" + c.getString(2))
            }
        }
        // (parentId, 文件夹名) -> id
        val folderIds = HashMap<String, Int>()
        for (f in Bookmarks.folders()) folderIds[f.parentId.toString() + "\u0000" + f.title] = f.id

        var folders = 0
        var links = 0
        var skipped = 0
        val stack = ArrayDeque<Int>()
        stack.addLast(0)
        var pendingTitle: String? = null

        fun openFolder(title: String): Int {
            val parent = stack.last()
            val key = parent.toString() + "\u0000" + title
            var id = folderIds[key]
            if (id == null) {
                id = Bookmarks.addFolder(parent, title).toInt()
                folderIds[key] = id
                folders++
            }
            return id
        }

        db.tx {
            for (m in TOKEN.findAll(text)) {
                val t = m.value
                val lower = t.lowercase()
                when {
                    lower.startsWith("<dl") -> {
                        val id = pendingTitle?.let { openFolder(it) } ?: stack.last()
                        pendingTitle = null
                        stack.addLast(id)
                    }
                    lower.startsWith("</dl") -> { if (stack.size > 1) stack.removeLast() }
                    lower.contains("<h3") -> {
                        val body = m.groups[2]?.value ?: m.groups[4]?.value ?: ""
                        val title = unescape(body.replace(Regex("<[^>]*>"), ""))
                        pendingTitle = title.ifBlank { L("新建文件夹") }
                    }
                    lower.contains("<a") -> {
                        val attrs = m.groups[5]?.value ?: m.groups[7]?.value ?: ""
                        val h = HREF.find(attrs) ?: continue
                        val url = unescape(h.groupValues[1] + h.groupValues[2] + h.groupValues[3])
                        if (url.isEmpty()) continue
                        val title = unescape((m.groups[6]?.value ?: m.groups[8]?.value ?: "").replace(Regex("<[^>]*>"), ""))
                            .ifBlank { url }
                        val parent = stack.last()
                        val k = url + "\u0000" + title
                        val set = existing.getOrPut(parent) { HashSet() }
                        if (set.contains(k)) { skipped++; continue }
                        set.add(k)
                        Bookmarks.addIn(parent, title, url)
                        links++
                    }
                }
            }
        }
        return Imported(folders, links, skipped)
    }

    /** 生成整棵书签树的 Netscape HTML */
    fun export(): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        sb.append("<!-- This is an automatically generated file. It will be read and overwritten. DO NOT EDIT! -->\n")
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        writeFolder(sb, 0, 1)
        sb.append("</DL><p>\n")
        return sb.toString()
    }

    private fun indent(sb: StringBuilder, n: Int) { repeat(n) { sb.append("    ") } }

    private fun writeFolder(sb: StringBuilder, parentId: Int, depth: Int) {
        for (b in Bookmarks.list(parentId)) {
            indent(sb, depth)
            if (b.isFolder == 1) {
                sb.append("<DT><H3 ADD_DATE=\"").append(b.created / 1000).append("\">").append(escape(b.title)).append("</H3>\n")
                indent(sb, depth); sb.append("<DL><p>\n")
                writeFolder(sb, b.id, depth + 1)
                indent(sb, depth); sb.append("</DL><p>\n")
            } else {
                sb.append("<DT><A HREF=\"").append(escape(b.url)).append("\" ADD_DATE=\"").append(b.created / 1000)
                    .append("\">").append(escape(b.title)).append("</A>\n")
            }
        }
    }
}

/** 书签文件的读写（通过 SAF 返回的 Uri） */
object BookmarkFiles {
    fun read(uri: Uri): String {
        val ins = App.ctx.contentResolver.openInputStream(uri) ?: throw IllegalStateException("open failed")
        return ins.use {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = it.read(buf)
                if (n < 0) break
                if (out.size() > 64L * 1024 * 1024) break
                out.write(buf, 0, n)
            }
            BookmarkHtml.readText(out.toByteArray())
        }
    }

    fun write(uri: Uri, text: String) {
        val os = App.ctx.contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("open failed")
        os.use { it.write(text.toByteArray(Charsets.UTF_8)); it.flush() }
    }

    fun dateStamp(): String {
        val f = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
        return f.format(java.util.Date())
    }
}
