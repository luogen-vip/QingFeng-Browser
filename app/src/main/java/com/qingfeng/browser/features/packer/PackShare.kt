package com.qingfeng.browser.features.packer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object PackShare {

    fun share(ctx: Context, record: PackRecord): String? {
        val src = File(record.apkPath)
        if (!src.exists()) return "安装包不存在，请重新打包"
        val name = (record.apkName.ifBlank { PackEngine.safeFileName(record.config) })
            .let { if (it.endsWith(".apk", true)) it else "$it.apk" }
        val dir = File(ctx.filesDir, "packer/share").apply { mkdirs() }
        val dst = File(dir, name.replace(Regex("[\\\\/:*?\"<>|\n\r]"), "_"))
        runCatching { src.copyTo(dst, overwrite = true) }.onFailure { return "无法准备分享文件：${it.message}" }
        return runCatching {
            val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", dst)
            val i = Intent(Intent.ACTION_SEND)
            i.type = "application/vnd.android.package-archive"
            i.putExtra(Intent.EXTRA_STREAM, uri)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(Intent.createChooser(i, "分享安装包").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            null
        }.getOrElse { "无法分享：${it.message ?: "没有可用的分享应用"}" }
    }

    fun rename(record: PackRecord, newName: String): String? {
        val n = newName.trim()
        if (n.isBlank()) return "名称不能为空"
        record.apkName = if (n.endsWith(".apk", true)) n else "$n.apk"
        return null
    }
}
