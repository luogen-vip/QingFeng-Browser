package com.qingfeng.browser.features.packer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File

object PackInstall {

    /** 返回 null 表示安装器已打开；否则返回需要提示的文本。 */
    fun install(ctx: Context, record: PackRecord): String? {
        val f = File(record.apkPath)
        if (!f.exists()) return "安装包已经被删除，请重新打包"
        val builtPkg = record.builtPackage.ifBlank { record.config.packageName }
        val info = runCatching {
            ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)
        }.getOrNull()
        if (info == null) return "安装包无法解析，请重新打包；如果仍然失败，请把这个 APK 发给我排查"
        if (info.packageName != builtPkg) return "安装包包名不一致，请重新打包"
        val state = PackInstalled.inspect(ctx, record)
        if (state.signatureConflict) {
            return "已安装的「${state.versionName}」与当前安装包签名不同，安装器会报“解析失败”。请先在系统设置卸载旧版，再安装。"
        }
        if (state.downgrade) {
            return "已安装的「${state.versionName}」版本更高，安装器可能拒绝覆盖。请先卸载旧版，或把版本号改高。"
        }
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            runCatching {
                val i = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                i.data = Uri.parse("package:${ctx.packageName}")
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
            }
            return "已打开「安装未知应用」设置，允许青枫浏览器后回来再点安装"
        }
        return runCatching {
            val uri: Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, "application/vnd.android.package-archive")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            null
        }.getOrElse { "无法打开安装器：${it.message ?: "未知错误"}" }
    }
}
