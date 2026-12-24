package com.qingfeng.browser.features.downloads

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.canInstallApk
import com.qingfeng.browser.core.guessFileName
import com.qingfeng.browser.core.installApk
import com.qingfeng.browser.core.mimeOf
import com.qingfeng.browser.core.openFileWith
import com.qingfeng.browser.core.openFileWithChooser
import com.qingfeng.browser.core.shareFile
import com.qingfeng.browser.features.preview.isPreviewable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** 等待用户确认的下载请求 */
data class ConfirmRequest(
    val id: Long,
    val url: String,
    val userAgent: String?,
    val contentDisposition: String?,
    val mimeType: String?,
    val referer: String?,
    /** 本次下载使用的目录树 URI，空为默认目录 */
    val tree: String? = null,
)

/**
 * 下载引擎。负责任务表的内存镜像、确认流程、文件定位与打开/分享；
 * 实际的网络传输在 [DownloadService] 中进行。
 */
object Downloads {
    const val ACTION_OPEN_FILE = "com.qingfeng.browser.OPEN_FILE"
    const val ACTION_OPEN_DOWNLOADS = "com.qingfeng.browser.OPEN_DOWNLOADS"
    const val ACTION_INSTALL_APK = "com.qingfeng.browser.INSTALL_APK"
    const val ACTION_DELETE = "com.qingfeng.browser.DELETE_DOWNLOAD"
    const val ACTION_CANCEL_ALL = "com.qingfeng.browser.CANCEL_ALL_DOWNLOADS"
    const val NOTIF_PROGRESS = 1001
    const val MAX_CONCURRENT = 3
    private const val TREE_PREFIX = "tree:"

    lateinit var ctx: Context
        private set

    private val lock = Any()
    private val dbExec = Executors.newSingleThreadExecutor { r -> Thread(r, "downloads-db").apply { isDaemon = true } }

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    /** 全部任务（含正在确认的），按创建时间倒序 */
    val tasks: StateFlow<List<DownloadTask>> = _tasks
    private val _speeds = MutableStateFlow<Map<Long, Long>>(emptyMap())
    /** 运行中任务的速度（字节/秒） */
    val speeds: StateFlow<Map<Long, Long>> = _speeds
    private val _confirm = MutableStateFlow<ConfirmRequest?>(null)
    /** 当前等待用户确认的下载请求 */
    val confirm: StateFlow<ConfirmRequest?> = _confirm
    private val _pendingInstall = MutableStateFlow<String?>(null)
    /** 等待“安装未知应用”授权后要安装的 APK 路径 */
    val pendingInstall: StateFlow<String?> = _pendingInstall
    private val _finished = MutableStateFlow<Long?>(null)
    /** 刚刚下载完成、需要在界面底部提示“打开/安装”的任务 */
    val finished: StateFlow<Long?> = _finished

    private val extras = ConcurrentHashMap<Long, TaskExtra>()
    private val confirming = ConcurrentHashMap<Long, Boolean>()
    private val confirmQueue = ArrayDeque<ConfirmRequest>()

    /** 由 Service 注入：中断某个任务正在进行的连接 */
    internal var canceller: ((Long) -> Unit)? = null

    fun init(context: Context) {
        ctx = context.applicationContext
        TaskStore.migrate()
        synchronized(lock) {
            val list = ArrayList<DownloadTask>()
            val interrupted = ArrayList<DownloadTask>()
            for ((t, e) in TaskStore.all()) {
                extras[t.id] = e
                if (t.status == DownloadTask.STATUS_RUNNING) {
                    val p = t.copy(status = DownloadTask.STATUS_PAUSED, error = L("下载已中断，点击继续"))
                    interrupted.add(p)
                    list.add(p)
                } else list.add(t)
            }
            _tasks.value = list
            interrupted.forEach { persist(it) }
        }
    }

    // ---------------------------------------------------------------- 状态读写

    internal fun task(id: Long): DownloadTask? = _tasks.value.firstOrNull { it.id == id }
    internal fun extra(id: Long): TaskExtra = extras[id] ?: TaskExtra("", "")

    /** 主线路失败后切换到下一个备用镜像；返回是否还有镜像可试。 */
    internal fun useNextMirror(id: Long): Boolean = synchronized(lock) {
        val t = task(id) ?: return false
        val e = extras[id] ?: return false
        val next = e.mirrors.firstOrNull() ?: return false
        extras[id] = TaskExtra(e.cookies, e.tree, e.ua, e.mirrors.drop(1))
        edit(id) { it.copy(url = next, receivedBytes = 0, totalBytes = 0, error = "") }
        true
    }
    internal fun isConfirming(id: Long): Boolean = confirming.containsKey(id)

    /** 修改任务：更新内存镜像并异步写库。线程安全。 */
    internal fun edit(id: Long, progressOnly: Boolean = false, block: (DownloadTask) -> DownloadTask) {
        synchronized(lock) {
            val cur = _tasks.value
            val i = cur.indexOfFirst { it.id == id }
            if (i < 0) return
            val next = cur.toMutableList()
            next[i] = block(next[i])
            _tasks.value = next
            persist(next[i], progressOnly)
        }
    }

    private fun persist(t: DownloadTask, progressOnly: Boolean = false) {
        dbExec.execute {
            try {
                TaskStore.update(t, progressOnly)
            } catch (e: Exception) {
                Log.w("Downloads", "persist failed", e)
            }
        }
    }

    /** Service 定时把进度镜像到任务表和数据库 */
    internal fun publishProgress(received: Map<Long, Long>, speeds: Map<Long, Long>) {
        synchronized(lock) {
            val cur = _tasks.value
            var changed = false
            val next = cur.map { t ->
                val r = received[t.id] ?: return@map t
                if (!t.running || t.receivedBytes == r) return@map t
                changed = true
                val u = t.copy(receivedBytes = r)
                persist(u, progressOnly = true)
                u
            }
            if (changed) _tasks.value = next
        }
        _speeds.value = speeds
    }

    internal fun clearSpeeds() {
        _speeds.value = emptyMap()
    }

    private fun addTask(t: DownloadTask, e: TaskExtra) {
        synchronized(lock) {
            extras[t.id] = e
            _tasks.value = listOf(t) + _tasks.value
            persist(t)
        }
    }

    private fun removeTask(id: Long) {
        synchronized(lock) {
            extras.remove(id)
            confirming.remove(id)
            _tasks.value = _tasks.value.filterNot { it.id == id }
            dbExec.execute { try { TaskStore.delete(id) } catch (_: Exception) { } }
        }
    }

    private fun saveExtra(id: Long, cookies: String, tree: String) {
        extras[id] = TaskExtra(cookies, tree)
        dbExec.execute {
            try {
                App.db.exec("UPDATE downloads SET cookies=?, tree=? WHERE id=?", arrayOf(cookies, tree, id))
            } catch (_: Exception) {
            }
        }
    }

    private fun cookieHeader(url: String): String = try {
        android.webkit.CookieManager.getInstance().getCookie(url) ?: ""
    } catch (_: Exception) { "" }

    /** 媒体地址没有扩展名时，按分类补一个能播放的 MIME，避免落成 .bin。 */
    internal fun mediaMime(url: String, audio: Boolean = false): String {
        val u = url.lowercase()
        return when {
            u.contains(".m3u8") -> "application/vnd.apple.mpegurl"
            u.contains(".mpd") -> "application/dash+xml"
            u.contains(".webm") -> "video/webm"
            u.contains(".mov") -> "video/quicktime"
            u.contains(".mp3") -> "audio/mpeg"
            u.contains(".m4a") -> "audio/mp4"
            u.contains(".aac") -> "audio/aac"
            u.contains(".flac") -> "audio/flac"
            u.contains(".wav") -> "audio/wav"
            u.contains(".ogg") -> "audio/ogg"
            audio -> "audio/mpeg"
            else -> "video/mp4"
        }
    }

    /** GitHub 直链的加速镜像候选；非 GitHub 链接返回空列表。 */
    internal fun githubMirrors(url: String): List<String> {
        if (!url.contains("github.com/") && !url.contains("raw.githubusercontent.com/")) return emptyList()
        return listOf(
            "https://ghproxy.net/$url",
            "https://gh-proxy.com/$url",
            "https://ghfast.top/$url",
            "https://mirror.ghproxy.com/$url",
        ).distinct()
    }

    // ---------------------------------------------------------------- 文件名

    private val badChars = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")

    internal fun safeName(raw: String): String {
        val n = raw.substringAfterLast('/').replace(badChars, "_").trim().trim('.').take(120)
        return n.ifBlank { "download" }
    }

    /** 把名字改成不与 dir 中已有文件/分区冲突的名字：name.ext、name (2).ext …… */
    internal fun freeName(dir: File, base: String, skipId: Long = -1): String {
        val name = safeName(base)
        if (isFree(dir, name, skipId)) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (n < 10000) {
            val c = "$stem ($n)$ext"
            if (isFree(dir, c, skipId)) return c
            n++
        }
        return "$stem-${System.currentTimeMillis()}$ext"
    }

    private fun isFree(dir: File, name: String, skipId: Long): Boolean {
        if (File(dir, name).exists() || File(dir, "$name.part").exists()) return false
        return _tasks.value.none { it.id != skipId && it.fileName == name }
    }

    // ---------------------------------------------------------------- 提交任务

    /**
     * 提交一个下载。先创建等待确认的任务，由 [DownloadConfirmHost] 弹出确认框；
     * 用户确认后才开始下载。返回任务 id。
     */
    fun submit(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        referer: String?,
        suggestedName: String? = null,
        skipConfirm: Boolean = false,
        mirrors: List<String> = emptyList(),
        /** 应用自身更新必须走内置下载与安装链路；网页/用户新建下载则应尊重“下载方式”设置。 */
        allowExternal: Boolean = true,
        /** 0 普通网页下载；[DownloadTask.SOURCE_INCOGNITO] 无痕下载，退出无痕时自动删除 */
        source: Int = 0,
        /** 批量下载时静默逐条提示，只由调用方汇总提示一次 */
        quiet: Boolean = false,
    ): Long {
        // 用户指定了外部下载器时，把下载链接直接交给它处理。
        // 注意：网页确认框点击“下载”后会传 skipConfirm=true，那只是跳过确认，不是跳过外部下载器。
        val external = App.settings.value.externalDownloader
        if (allowExternal && source != DownloadTask.SOURCE_INCOGNITO && external.isNotBlank()) {
            fun send(intent: Intent): Boolean = try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                true
            } catch (_: Exception) { false }
            val sent = send(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { setPackage(external) }) ||
                send(Intent(Intent.ACTION_SEND).apply {
                    setPackage(external)
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, url)
                })
            if (sent) {
                if (!quiet) Toasts.show(L("已交给外部下载器"))
                return -1
            }
            if (!quiet) Toasts.show(L("外部下载器不可用，已改用内置下载"))
        }
        val base = suggestedName?.takeIf { it.isNotBlank() } ?: guessFileName(url, contentDisposition, mimeType)
        val name = freeName(Files.root(ctx), base)
        val mime = if (mimeType.isNullOrBlank()) mimeOf(name) else mimeType
        val cookies = cookieHeader(url)
        val tree = if (skipConfirm) App.settings.value.downloadDir else ""
        val id = TaskStore.insert(url, name, mime, referer ?: "", source, cookies, tree, DownloadTask.STATUS_WAITING)
        if (id <= 0) {
            Toasts.show(L("无法创建下载任务，请重试"))
            return -1
        }
        val now = System.currentTimeMillis()
        val t = DownloadTask(id, url, name, "", mime, 0, 0, DownloadTask.STATUS_WAITING, "", referer ?: "", now, 0, source)
        // GitHub Release / 源码直链在国内经常被限速或断连：自动带一组加速镜像，
        // 直连失败时由 DownloadTransfer 自动切下一条，不需要用户手动重试。
        val allMirrors = (if (mirrors.isEmpty()) githubMirrors(url) else mirrors)
            .distinct().filter { it != url }
        addTask(t, TaskExtra(cookies, tree, userAgent ?: "", allMirrors))
        if (skipConfirm) {
            if (!quiet) Toasts.show(L("开始下载：%s").format(name))
            startService()
        } else {
            if (!quiet) Toasts.show(L("已添加下载任务：%s").format(name))
            confirming[id] = true
            enqueueConfirm(ConfirmRequest(id, url, userAgent, contentDisposition, mimeType, referer, tree.ifBlank { null }))
        }
        return id
    }

    private fun enqueueConfirm(req: ConfirmRequest) {
        if (_confirm.value == null) _confirm.value = req else confirmQueue.addLast(req)
    }

    private fun nextConfirm() {
        _confirm.value = confirmQueue.removeFirstOrNull()
    }

    /** 用户在确认框中点击了下载 */
    fun confirmDownload(req: ConfirmRequest, fileName: String, tree: String?) {
        if (_confirm.value?.id != req.id) return
        _confirm.value = null
        val treeUri = tree?.takeIf { it.isNotEmpty() } ?: App.settings.value.downloadDir
        synchronized(lock) {
            confirming.remove(req.id)
            if (task(req.id) == null) return
            val ck = cookieHeader(req.url)
            saveExtra(req.id, ck, treeUri)
            extras[req.id] = TaskExtra(ck, treeUri, req.userAgent ?: "", extras[req.id]?.mirrors ?: emptyList())
            dbExec.execute { try { TaskStore.setUserAgent(req.id, req.userAgent ?: "") } catch (_: Exception) { } }
            val finalName = freeName(Files.root(ctx), fileName, skipId = req.id)
            edit(req.id) { it.copy(fileName = finalName, mime = if (req.mimeType.isNullOrBlank()) mimeOf(finalName) else it.mime) }
        }
        startService()
        Toasts.show(L("开始下载：%s").format(fileName))
        nextConfirm()
    }

    /** 用户取消了确认框 */
    fun rejectDownload(id: Long) {
        if (_confirm.value?.id == id) {
            _confirm.value = null
            nextConfirm()
        } else {
            confirmQueue.removeAll { it.id == id }
        }
        removeTask(id)
    }

    /** 直接保存一张图片（不弹确认框），保存到默认目录 */
    fun saveImage(url: String, userAgent: String?, referer: String?, incognito: Boolean = false, quiet: Boolean = false): Long {
        val name = freeName(Files.root(ctx), guessFileName(url, null, "image/jpeg"))
        val mime = mimeOf(name)
        val cookies = cookieHeader(url)
        val tree = App.settings.value.downloadDir
        val source = if (incognito) DownloadTask.SOURCE_INCOGNITO else 1
        val id = TaskStore.insert(url, name, mime, referer ?: "", source, cookies, tree, DownloadTask.STATUS_WAITING)
        if (id <= 0) {
            Toasts.show(L("无法保存图片，请重试"))
            return -1
        }
        val now = System.currentTimeMillis()
        val t = DownloadTask(id, url, name, "", mime, 0, 0, DownloadTask.STATUS_WAITING, "", referer ?: "", now, 0, source)
        addTask(t, TaskExtra(cookies, tree, userAgent ?: ""))
        if (!quiet) Toasts.show(L("开始保存图片：%s").format(name))
        startService()
        return id
    }

    /** 登记一个已经写好的本地文件（MHTML/PDF 导出等），移动到默认下载目录 */
    fun saveLocalFile(file: File, displayName: String, mime: String): Long {
        val dir = Files.root(ctx)
        val target = File(dir, freeName(dir, displayName))
        var ok = false
        try {
            if (file.absolutePath == target.absolutePath) ok = true
            else if (file.parentFile?.absolutePath == dir.absolutePath) ok = file.renameTo(target)
            else {
                file.inputStream().use { ins -> FileOutputStream(target).use { ins.copyTo(it) } }
                file.delete()
                ok = true
            }
        } catch (e: Exception) {
            Log.w("Downloads", "saveLocalFile failed", e)
        }
        if (!ok) {
            Toasts.show(L("保存文件失败"))
            return -1
        }
        val len = target.length()
        val now = System.currentTimeMillis()
        val id = TaskStore.insert(target.toURI().toString(), target.name, mime, "", 2, "", "", DownloadTask.STATUS_DONE,
            filePath = target.absolutePath, total = len, received = len, finishTime = now)
        if (id <= 0) return -1
        addTask(DownloadTask(id, target.toURI().toString(), target.name, target.absolutePath, mime, len, len,
            DownloadTask.STATUS_DONE, "", "", now, now, 2), TaskExtra("", ""))
        return id
    }

    // ---------------------------------------------------------------- 控制

    internal fun startService() {
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
        } catch (e: Exception) {
            Log.w("Downloads", "start service failed", e)
            _tasks.value.filter { it.status == DownloadTask.STATUS_WAITING && !confirming.containsKey(it.id) }
                .map { it.id }.forEach { id -> edit(id) { it.copy(status = DownloadTask.STATUS_FAILED, error = L("无法启动下载服务")) } }
        }
    }

    fun pause(id: Long) {
        val t = task(id) ?: return
        if (!t.active) return
        canceller?.invoke(id)
        edit(id) { it.copy(status = DownloadTask.STATUS_PAUSED) }
    }

    fun resume(id: Long) {
        val t = task(id) ?: return
        if (t.status != DownloadTask.STATUS_PAUSED && t.status != DownloadTask.STATUS_FAILED) return
        val hasPart = File(Files.root(ctx), t.fileName + ".part").exists()
        edit(id) { it.copy(status = DownloadTask.STATUS_WAITING, error = "", receivedBytes = if (hasPart) it.receivedBytes else 0) }
        startService()
    }

    fun retry(id: Long) = resume(id)

    /** 取消任务：进行中的会删除分区文件；已完成的按 [deleteFile] 决定是否删除文件 */
    fun cancel(id: Long, deleteFile: Boolean) = deleteRecord(id, deleteFile)

    /** 删除记录；[deleteFile] 为 true 时同时删除文件 */
    fun deleteRecord(id: Long, deleteFile: Boolean) {
        val t = task(id) ?: return
        canceller?.invoke(id)
        val dir = Files.root(ctx)
        synchronized(lock) {
            if (deleteFile) File(dir, t.fileName).delete()
            File(dir, t.fileName + ".part").delete()
            if (_confirm.value?.id == id) _confirm.value = null
            removeTask(id)
        }
        for (k in 0..3) Notifications.cancel(ctx, (id * 4 + k).toInt())
    }

    /** 重命名；磁盘上的文件一并改名，重名时自动编号 */
    fun rename(id: Long, newName: String) {
        val t = task(id) ?: return
        val name = safeName(newName)
        val dir = Files.root(ctx)
        AppScope.launch(Dispatchers.IO) {
            val msg: String? = try {
                synchronized(lock) {
                    val finalName = freeName(dir, name, skipId = t.id)
                    if (finalName != t.fileName) {
                        val oldPart = File(dir, t.fileName + ".part")
                        val oldFile = File(dir, t.fileName)
                        if (oldPart.exists() && !oldPart.renameTo(File(dir, "$finalName.part"))) throw IOException("rename")
                        if (oldFile.exists() && !oldFile.renameTo(File(dir, finalName))) throw IOException("rename")
                        val newPath = if (t.filePath.isNotEmpty() && !isTree(t.filePath)) File(dir, finalName).absolutePath else t.filePath
                        edit(id) { it.copy(fileName = finalName, mime = mimeOf(finalName), filePath = newPath) }
                    }
                }
                null
            } catch (e: Exception) {
                L("重命名失败")
            }
            msg?.let { Toasts.show(it) }
        }
    }

    /** 退出无痕时调用：无痕下载的记录和文件全部删除，普通下载不受影响。 */
    fun deleteIncognito() {
        for (t in _tasks.value.filter { it.source == DownloadTask.SOURCE_INCOGNITO }) {
            deleteRecord(t.id, true)
        }
    }

    /** 删除全部已结束的记录，文件保留 */
    fun clearFinishedRecords() {
        for (t in _tasks.value.toList()) {
            if (t.active || confirming.containsKey(t.id)) continue
            synchronized(lock) { removeTask(t.id) }
            for (k in 0..3) Notifications.cancel(ctx, (t.id * 4 + k).toInt())
        }
    }

    // ---------------------------------------------------------------- 打开 / 分享 / 安装

    internal fun isTree(path: String): Boolean = path.startsWith(TREE_PREFIX)

    /** 任务对应的本地文件；文件保存在用户所选目录树时无法直接访问，返回 null */
    fun resolveFile(ctx: Context, task: DownloadTask): File? {
        val p = task.filePath
        if (p.isEmpty() || isTree(p)) return null
        val f = File(p)
        if (f.exists()) return f
        val alt = File(Files.root(ctx), task.fileName)
        return if (alt.exists()) alt else null
    }

    private fun findTreeDocument(ctx: Context, task: DownloadTask): Uri? {
        val tree = extra(task.id).tree
        val name = task.filePath.removePrefix(TREE_PREFIX)
        if (tree.isEmpty() || name.isEmpty()) return null
        return try {
            val treeUri = Uri.parse(tree)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            ctx.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null,
            )?.use { c ->
                var r: Uri? = null
                while (c.moveToNext()) {
                    if (c.getString(1) == name) {
                        r = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0))
                        break
                    }
                }
                r
            }
        } catch (_: Exception) {
            null
        }
    }

    /** 文件在 SAF 目录树中时，通过 ACTION_VIEW 交给其他应用打开 */
    fun openTreeDocument(ctx: Context, task: DownloadTask) {
        val uri = findTreeDocument(ctx, task)
        if (uri == null) {
            Toasts.show(L("文件不存在或已被移除"))
            return
        }
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, task.mime.ifBlank { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
        } catch (_: Exception) {
            Toasts.show(L("没有可打开此文件的应用"))
        }
    }

    /** 打开已下载的文件：可预览的进入预览页，其余交给系统 */
    fun openDownloadedFile(ctx: Context, id: Long) {
        val t = task(id) ?: run { missing(); return }
        if (isTree(t.filePath)) { openTreeDocument(ctx, t); return }
        val f = resolveFile(ctx, t) ?: run { missing(); return }
        if (isPreviewable(t.fileName)) Router.push("preview", mapOf("path" to f.absolutePath))
        else openFileWith(ctx, f, t.mime.ifBlank { mimeOf(t.fileName) })
    }

    private fun missing() {
        Toasts.show(L("文件不存在或已被移除"))
        Router.push("downloads")
    }

    /** 用其他应用打开：和“分享”不同，始终弹出系统选择器。 */
    fun openWithTask(ctx: Context, id: Long) {
        val t = task(id) ?: return
        if (isTree(t.filePath)) { openTreeDocument(ctx, t); return }
        val f = resolveFile(ctx, t) ?: run { Toasts.show(L("文件不存在或已被移除")); return }
        openFileWithChooser(ctx, f, t.mime.ifBlank { mimeOf(t.fileName) })
    }

    /** 重新下载：保留文件名，清空进度和旧文件，重新排队。 */
    fun restart(id: Long) {
        val t = task(id) ?: return
        canceller?.invoke(id)
        val dir = Files.root(ctx)
        File(dir, t.fileName + ".part").delete()
        if (t.done && File(dir, t.fileName).exists()) {
            // 已完成的任务重新下载时不要覆盖原文件，自动改成 name (2).ext。
            val newName = freeName(dir, t.fileName, skipId = id)
            if (newName != t.fileName) edit(id) { it.copy(fileName = newName, filePath = "", mime = mimeOf(newName)) }
        }
        edit(id) { it.copy(status = DownloadTask.STATUS_WAITING, filePath = "", receivedBytes = 0, totalBytes = 0, error = "", finishTime = 0) }
        Toasts.show(L("已重新加入下载：%s").format(t.fileName))
        startService()
    }

    fun clearFinishedEvent() { _finished.value = null }

    fun installApkFile(ctx: Context, id: Long) {
        val t = task(id) ?: return
        if (isTree(t.filePath)) { openTreeDocument(ctx, t); return }
        val f = resolveFile(ctx, t) ?: run { Toasts.show(L("文件不存在或已被移除")); return }
        installApkPath(f.absolutePath)
    }

    /** 发起 APK 安装：缺少“安装未知应用”权限时交给 [DownloadConfirmHost] 引导授权 */
    fun installApkPath(path: String) {
        if (canInstallApk(ctx)) {
            if (!installApk(ctx, File(path))) Toasts.show(L("无法启动安装，请稍后重试"))
        } else {
            _pendingInstall.value = path
        }
    }

    /** 授权流程结束后调用 */
    fun clearPendingInstall() {
        _pendingInstall.value = null
    }

    fun shareTask(ctx: Context, id: Long) {
        val t = task(id) ?: return
        val mime = t.mime.ifBlank { mimeOf(t.fileName) }
        if (isTree(t.filePath)) {
            val doc = findTreeDocument(ctx, t)
            if (doc == null) { Toasts.show(L("文件不存在或已被移除")); return }
            val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, doc)
                .putExtra(Intent.EXTRA_SUBJECT, t.fileName)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try {
                ctx.startActivity(Intent.createChooser(i, L("分享")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
            }
            return
        }
        val f = resolveFile(ctx, t)
        if (f == null) { Toasts.show(L("文件不存在或已被移除")); return }
        shareFile(ctx, f, mime)
    }

    // ---------------------------------------------------------------- 通知

    /** 前台服务的进度通知 */
    internal fun progressNotification(): android.app.Notification {
        val running = _tasks.value.filter { it.running }
        val waiting = _tasks.value.count { it.status == DownloadTask.STATUS_WAITING && !confirming.containsKey(it.id) }
        val n = running.size
        val b = Notifications.builder(ctx, Notifications.CH_DOWNLOAD)
            .setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true)
            .setContentIntent(Notifications.appIntent(ctx, ACTION_OPEN_DOWNLOADS, null, 7))
            .addAction(0, L("取消全部"), Notifications.appIntent(ctx, ACTION_CANCEL_ALL, null, 8))
        if (n == 0) {
            b.setContentTitle(L("正在准备下载"))
                .setContentText(if (waiting > 0) L("等待中 %d").format(waiting) else "")
        } else {
            val first = running[0]
            val pct = if (first.totalBytes > 0) (first.receivedBytes * 100 / first.totalBytes).toInt() else 0
            b.setContentTitle(if (n == 1) first.fileName else L("正在下载 %d 个文件").format(n))
                .setContentText(if (n == 1) "$pct%" else L("%s | %d%%").format(first.fileName, pct))
                .setProgress(100, pct, n != 1 || first.totalBytes <= 0)
        }
        return b.build()
    }

    internal fun notifyDone(t: DownloadTask) {
        val open = Notifications.appIntent(ctx, ACTION_OPEN_FILE, t.id.toString(), (t.id * 4 + 1).toInt())
        val b = Notifications.builder(ctx, Notifications.CH_DOWNLOAD)
            .setContentTitle(L("下载完成"))
            .setContentText(t.fileName)
            .setContentIntent(open)
        if (t.apk) {
            // 通知栏显示 APK 自己的 launcher 图标；损坏/没有图标时才退回默认小图标。
            try {
                resolveFile(ctx, t)?.absolutePath?.let { com.qingfeng.browser.features.preview.apkBitmap(it) }?.let { b.setLargeIcon(it) }
            } catch (_: Exception) { }
            b.addAction(0, L("立即安装"), Notifications.appIntent(ctx, ACTION_INSTALL_APK, t.id.toString(), (t.id * 4 + 2).toInt()))
        } else {
            b.addAction(0, L("打开"), open)
        }
        b.addAction(0, L("删除"), Notifications.appIntent(ctx, ACTION_DELETE, t.id.toString(), (t.id * 4 + 1).toInt()))
        Notifications.notify(ctx, (t.id * 4 + 3).toInt(), b.build())
        if (App.foreground.value) _finished.value = t.id
    }

    internal fun notifyFail(t: DownloadTask) {
        val b = Notifications.builder(ctx, Notifications.CH_DOWNLOAD)
            .setContentTitle(L("下载失败"))
            .setContentText(t.fileName)
            .setContentIntent(Notifications.appIntent(ctx, ACTION_OPEN_DOWNLOADS, null, (t.id * 4 + 2).toInt()))
        Notifications.notify(ctx, (t.id * 4 + 2).toInt(), b.build())
    }

    // ---------------------------------------------------------------- Intent

    /**
     * 处理通知点击带来的 Intent（extra "data" 为任务 id）；返回 true 表示已消费。
     * 文件已被删除时提示并打开下载管理。
     */
    fun handleIntent(intent: Intent?): Boolean {
        val data = intent?.getStringExtra("data")
        val id = data?.toLongOrNull()
        when (intent?.action) {
            ACTION_OPEN_FILE -> {
                if (id == null || task(id) == null) missing() else openDownloadedFile(ctx, id)
                return true
            }
            ACTION_INSTALL_APK -> {
                if (id != null) installApkFile(ctx, id)
                return true
            }
            ACTION_OPEN_DOWNLOADS -> {
                Router.push("downloads")
                return true
            }
            ACTION_DELETE -> {
                if (id != null) {
                    deleteRecord(id, deleteFile = true)
                    Toasts.show(L("已删除下载文件和记录"))
                }
                return true
            }
            ACTION_CANCEL_ALL -> {
                _tasks.value.filter { it.running || it.status == DownloadTask.STATUS_WAITING }
                    .forEach { cancel(it.id, deleteFile = true) }
                Toasts.show(L("已取消全部下载"))
                return true
            }
        }
        return false
    }
}
