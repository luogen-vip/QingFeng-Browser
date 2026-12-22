package com.qingfeng.browser.features.packer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

data class InstallState(
    val installed: Boolean = false,
    val versionCode: Long = 0,
    val versionName: String = "",
    val certSha256: String = "",
    val signatureConflict: Boolean = false,
    val downgrade: Boolean = false,
) {
    val summary: String
        get() = when {
            !installed -> "未安装"
            signatureConflict -> "已安装，但签名不同，无法覆盖"
            downgrade -> "已安装 v$versionName，重新打包的版本更低"
            else -> "已安装 v$versionName"
        }
}

object PackInstalled {

    fun inspect(ctx: Context, record: PackRecord): InstallState {
        val pkg = record.builtPackage.ifBlank { record.config.packageName }
        if (pkg.isBlank()) return InstallState()
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = runCatching { pm.getPackageInfo(pkg, flags) }.getOrNull() ?: return InstallState()
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val certs = runCatching {
            if (Build.VERSION.SDK_INT >= 28) {
                info.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                info.signatures
            }
        }.getOrNull().orEmpty()
        val sha = certs.firstOrNull()?.let {
            runCatching {
                val c = java.security.cert.CertificateFactory.getInstance("X.509")
                    .generateCertificate(java.io.ByteArrayInputStream(it.toByteArray()))
                sha256(c.encoded)
            }.getOrNull()
        } ?: ""
        val conflict = record.signingCertSha256.isNotBlank() && sha.isNotBlank() && sha != record.signingCertSha256
        val downgrade = record.builtVersionCode > 0 && code > record.builtVersionCode
        return InstallState(
            installed = true,
            versionCode = code,
            versionName = info.versionName ?: "",
            certSha256 = sha,
            signatureConflict = conflict,
            downgrade = downgrade,
        )
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
