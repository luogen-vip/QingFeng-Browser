package com.qingfeng.browser.features.downloads

import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Files
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.mimeOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong

private val client: OkHttpClient by lazy {
    Http.client.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS).build()
}

/**
 * 执行一个任务的下载（含断点续传）。分区文件为 `<dir>/<fileName>.part`。
 * 正常返回表示任务已结束（完成/失败/被暂停或取消）。
 */
internal suspend fun runDownload(id: Long, active: ActiveDownload, onBytes: (Long) -> Unit) {
    val name = Downloads.task(id)?.fileName ?: return
    val dir = Files.root(App.ctx)
    val part = File(dir, "$name.part")
    try {
        dir.mkdirs()
        var complete = false
        // 单线程也要允许网络短暂抖动后从 .part 已下载长度继续，而不是整包重来。
        var attempts = 0
        while (!complete && attempts < 4) {
            attempts++
            val t = Downloads.task(id) ?: return
            if (!t.running) return
            var n = part.length()
            if (attempts == 1 && n == 0L && multiDownload(id, active, part, onBytes)) {
                complete = true
                break
            }
            if (n != t.receivedBytes) {
                Downloads.edit(id, progressOnly = true) { it.copy(receivedBytes = n) }
                onBytes(n)
            }
            val extra = Downloads.extra(id)
            val b = Request.Builder().url(t.url)
                .header("User-Agent", extra.ua.ifBlank { Http.ua() })
                .header("Accept", "*/*")
            if (t.referer.isNotEmpty()) b.header("Referer", t.referer)
            if (extra.cookies.isNotEmpty()) b.header("Cookie", extra.cookies)
            if (n > 0) b.header("Range", "bytes=$n-")

            val call = client.newCall(b.build())
            active.attach(call)
            var restart = false
            try {
                call.execute().use { resp ->
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    when {
                        resp.code == 206 -> {
                            val rangeTotal = resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                            val total = when {
                                rangeTotal != null && rangeTotal > 0 -> rangeTotal
                                len >= 0 -> n + len
                                else -> 0L
                            }
                            setTotal(id, total)
                            copyBody(resp, part, n, true, id, onBytes)
                            complete = true
                        }
                        resp.code == 200 -> {
                            // 服务器不支持续传：丢弃已下载内容，重新开始
                            FileOutputStream(part, false).use { }
                            n = 0
                            Downloads.edit(id, progressOnly = true) { it.copy(receivedBytes = 0L) }
                            onBytes(0)
                            setTotal(id, if (len >= 0) len else 0L)
                            copyBody(resp, part, 0, false, id, onBytes)
                            complete = true
                        }
                        resp.code == 416 -> {
                            // 分区文件可能已经完整：与已知总长一致则直接完成，否则删除重来
                            val want = resp.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                            val matches = n > 0 && ((want != null && want == n) || (t.totalBytes > 0 && t.totalBytes == n))
                            if (matches) {
                                complete = true
                            } else {
                                part.delete()
                                restart = true
                            }
                        }
                        else -> throw IOException("HTTP ${resp.code}")
                    }
                }
            } catch (e: IOException) {
                if (attempts < 4) {
                    Log.w("Downloads", "single attempt $attempts interrupted, resume from ${part.length()}", e)
                    kotlinx.coroutines.delay(500L * attempts)
                    continue
                }
                throw e
            } finally {
                active.detach(call)
            }
            if (restart) continue
        }
        if (!complete) throw IOException(L("无法续传"))
        finishDownload(id, part)
    } catch (e: Exception) {
        val t = Downloads.task(id)
        if (t == null || !t.running) return
        currentCoroutineContext().ensureActive()
        // 更新包的 GitHub 直连/镜像可能随时被限速或断开；自动换下一条线路重试，而不是直接失败。
        if (e is IOException && Downloads.useNextMirror(id)) {
            try { part.delete() } catch (_: Exception) { }
            Log.w("Downloads", "download $id failed, retry mirror", e)
            runDownload(id, active, onBytes)
            return
        }
        Log.w("Downloads", "download $id failed", e)
        val reason = when (e) {
            is IOException -> e.message?.takeIf { it.isNotBlank() } ?: L("网络错误")
            else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        }
        val failed = t.copy(status = DownloadTask.STATUS_FAILED, error = L("下载失败：%s").format(reason))
        Downloads.edit(id) { failed }
        Downloads.notifyFail(failed)
    }
}

/**
 * 多线程分段下载：先探测 Range 支持，再把每个分段写到独立的 `.segN` 文件，全部成功后按顺序合并。
 * 关键点：
 * - 不预分配 `.part`，进程被杀后不会把“占位长度”误判成已下载完成；
 * - 每个分段独立重试，服务器限速或单条连接断开不会让整包直接失败；
 * - 分段文件全部删除后再回退单线程，避免留下半截数据被续传逻辑当成完整文件。
 */
private suspend fun multiDownload(id: Long, active: ActiveDownload, part: File, onBytes: (Long) -> Unit): Boolean {
    val t = Downloads.task(id) ?: return false
    if (!t.running) return false
    val extra = Downloads.extra(id)
    fun req(): Request.Builder {
        val b = Request.Builder().url(t.url)
            .header("User-Agent", extra.ua.ifBlank { Http.ua() })
            .header("Accept", "*/*")
        if (t.referer.isNotEmpty()) b.header("Referer", t.referer)
        if (extra.cookies.isNotEmpty()) b.header("Cookie", extra.cookies)
        return b
    }
    var probeCall: okhttp3.Call? = null
    val total = try {
        probeCall = client.newCall(req().header("Range", "bytes=0-0").build())
        active.attach(probeCall!!)
        probeCall!!.execute().use { r ->
            val cr = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            if (r.code == 206 && cr != null && cr > 0) cr else 0L
        }
    } catch (_: Exception) {
        return false
    } finally {
        active.detach(probeCall)
    }
    // 太小或服务端不支持 Range 时单线程更稳，避免开多连接反而被站点限速。
    if (total < 6L * 1024 * 1024 || !t.running) return false
    // 探测到总大小后立刻写入任务，不能等到全部合并成功才 setTotal：
    // 否则整个下载期间 UI 的分母是 0，进度条永远不动，总大小也不显示。
    setTotal(id, total)
    val threads = ((total + 5_999_999) / 6_000_000).coerceIn(2, 6)
    val chunk = (total + threads - 1) / threads
    val received = AtomicLong(0)
    var lastReport = 0L
    val segs = ArrayList<File>()
    fun report(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastReport < 300) return
        lastReport = now
        onBytes(received.get())
    }
    part.delete()
    Log.i("Downloads", "multi-thread $threads segments for $id, $total bytes")
    return try {
        coroutineScope {
            (0 until threads).map { i ->
                async(Dispatchers.IO) {
                    val start = i.toLong() * chunk
                    if (start >= total) return@async
                    val end = minOf(total - 1, start + chunk - 1)
                    val seg = File(part.parentFile, part.name + ".seg$i")
                    synchronized(segs) { segs.add(seg) }
                    seg.delete()
                    try {
                        downloadSegment(::req, start, end, seg, active, id) { delta ->
                            received.addAndGet(delta)
                            report()
                        }
                    } catch (e: Exception) {
                        try { seg.delete() } catch (_: Exception) { }
                        throw e
                    }
                }
            }.forEach { it.await() }
            // 所有分段成功后再合并；任何一段失败都不会留下完整长度的半成品 part。
            FileOutputStream(part, false).use { out ->
                for (i in 0 until threads) {
                    val seg = File(part.parentFile, part.name + ".seg$i")
                    if (!seg.exists()) continue
                    seg.inputStream().use { it.copyTo(out, 64 * 1024) }
                }
                out.flush()
            }
            if (part.length() != total) throw IOException("segments incomplete")
            report(true)
            setTotal(id, total)
            true
        }
    } catch (e: Exception) {
        Log.w("Downloads", "multi-thread failed, fallback single", e)
        // 一段失败后其他分段可能还卡在 execute()，主动取消，别让“连接中”继续转。
        active.cancel()
        try { part.delete() } catch (_: Exception) { }
        Downloads.edit(id, progressOnly = true) { it.copy(receivedBytes = 0L) }
        onBytes(0)
        false
    } finally {
        segs.forEach { runCatching { it.delete() } }
    }
}

/** 下载单个分段；断线时只重试这一段，并从已写入的字节继续。 */
private suspend fun downloadSegment(
    req: () -> Request.Builder,
    start: Long,
    end: Long,
    file: File,
    active: ActiveDownload,
    id: Long,
    onDelta: (Long) -> Unit,
) {
    val want = end - start + 1
    var got = if (file.exists()) file.length() else 0L
    if (got > want) { file.delete(); got = 0L }
    var attempt = 0
    while (got < want) {
        if (attempt >= 4) throw IOException("segment retry exhausted")
        attempt++
        val from = start + got
        val call = client.newCall(req().header("Range", "bytes=$from-$end").build())
        active.attach(call)
        try {
            call.execute().use { r ->
                if (r.code != 206) throw IOException("range ${r.code}")
                val body = r.body?.byteStream() ?: throw IOException("empty")
                FileOutputStream(file, got > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = body.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        onDelta(n.toLong())
                        val cur = Downloads.task(id)
                        if (cur == null || !cur.running) throw IOException(L("已暂停"))
                        currentCoroutineContext().ensureActive()
                    }
                    out.flush()
                }
                if (got < want) throw IOException("segment incomplete")
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (attempt >= 4) throw e
            kotlinx.coroutines.delay(400L * attempt)
        } finally {
            active.detach(call)
        }
    }
}

private fun setTotal(id: Long, total: Long) {
    if (total <= 0) return
    val t = Downloads.task(id) ?: return
    if (t.totalBytes != total) Downloads.edit(id) { it.copy(totalBytes = total) }
}

private suspend fun copyBody(resp: Response, part: File, start: Long, append: Boolean, id: Long, onBytes: (Long) -> Unit) {
    val src: InputStream = resp.body?.byteStream() ?: throw IOException("empty body")
    var received = start
    var lastReport = 0L
    FileOutputStream(part, append).use { out ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val r = src.read(buf)
            if (r < 0) break
            out.write(buf, 0, r)
            received += r
            val now = System.currentTimeMillis()
            if (now - lastReport > 250) {
                out.flush()
                lastReport = now
                onBytes(received)
            }
            currentCoroutineContext().ensureActive()
        }
        out.flush()
    }
    onBytes(received)
    val t = Downloads.task(id)
    // 已知总长但内容不足：视为不完整，下次续传
    if (t != null && t.totalBytes > 0 && received < t.totalBytes) throw IOException(L("连接中断"))
}

/** 下载完成：改名、按设置导出到所选目录、通知 */
internal fun finishDownload(id: Long, part: File) {
    val t = Downloads.task(id) ?: return
    val dir = part.parentFile ?: Files.root(App.ctx)
    val len = part.length()
    var name = t.fileName
    if (File(dir, name).exists()) {
        name = Downloads.freeName(dir, name, skipId = id)
    }
    if (name != t.fileName) {
        Downloads.edit(id) { it.copy(fileName = name, mime = mimeOf(name)) }
    }
    val file = File(dir, name)
    if (!part.renameTo(file)) {
        throw IOException("rename")
    }
    val t2 = Downloads.task(id) ?: return
    var path = file.absolutePath
    val tree = Downloads.extra(id).tree
    if (tree.isNotEmpty()) {
        val copied = copyToTree(t2.copy(fileName = name), file)
        if (copied != null) {
            file.delete()
            path = copied
        } else {
            Toasts.show(L("无法保存到所选目录，文件已保存在默认目录"))
        }
    }
    val total = if (t2.totalBytes > 0 && t2.totalBytes >= len) t2.totalBytes else len
    Downloads.edit(id) { it.copy(status = DownloadTask.STATUS_DONE, filePath = path, finishTime = System.currentTimeMillis(), receivedBytes = len, totalBytes = total, error = "") }
    Downloads.notifyDone(Downloads.task(id) ?: return)
}

/** 把文件复制到用户选择的目录树；成功返回 "tree:<显示名>"，失败返回 null */
private fun copyToTree(t: DownloadTask, file: File): String? {
    val ctx = App.ctx
    val tree = Downloads.extra(t.id).tree
    return try {
        val treeUri = Uri.parse(tree)
        val mime = t.mime.ifBlank { mimeOf(t.fileName) }
        val doc = DocumentsContract.createDocument(ctx.contentResolver, treeUri, mime, t.fileName)
            ?: throw IOException("createDocument")
        try {
            ctx.contentResolver.openOutputStream(doc, "w")?.use { out ->
                file.inputStream().use { ins -> ins.copyTo(out, 64 * 1024) }
            } ?: throw IOException("openOutputStream")
            val display = ctx.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: t.fileName
            "tree:$display"
        } catch (e: Exception) {
            try {
                DocumentsContract.deleteDocument(ctx.contentResolver, doc)
            } catch (_: Exception) {
            }
            Log.w("Downloads", "copy to tree failed", e)
            null
        }
    } catch (e: Exception) {
        Log.w("Downloads", "copy to tree failed", e)
        null
    }
}
