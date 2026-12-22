package com.qingfeng.browser.features.packer

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate

data class SigningKey(
    val alias: String,
    val privateKey: PrivateKey,
    val chain: List<X509Certificate>,
    val certSha256: String,
    val label: String,
    val isDebug: Boolean,
)

data class KeyDescriptor(
    val alias: String,
    val certSha256: String,
    val subject: String,
    val isDebug: Boolean,
    val hasPrivateKey: Boolean,
)

object PackerKeystore {

    const val DEFAULT_ALIAS = "qf-default"
    const val DEFAULT_PASS = "qf-default-2026"
    const val DEBUG_ALIAS = "qf-debug"
    const val DEBUG_PASS = "qf-debug-2026"

    fun default(ctx: Context, debug: Boolean): SigningKey {
        val asset = if (debug) "packer/keys/debug.p12" else "packer/keys/default.p12"
        val pass = if (debug) DEBUG_PASS else DEFAULT_PASS
        val alias = if (debug) DEBUG_ALIAS else DEFAULT_ALIAS
        val bytes = ctx.assets.open(asset).use { it.readBytes() }
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(ByteArrayInputStream(bytes), pass.toCharArray())
        val key = ks.getKey(alias, pass.toCharArray()) as? PrivateKey
            ?: throw IllegalArgumentException("默认签名密钥读取失败")
        val chain = ks.getCertificateChain(alias).map { it as X509Certificate }
        return SigningKey(alias, key, chain, sha256(chain.first().encoded), "青枫默认签名", debug)
    }

    fun inspect(file: File, storePassword: String, keyPassword: String): List<KeyDescriptor> {
        val bytes = file.readBytes()
        return if (JksParser.isJks(bytes)) {
            JksParser.parse(bytes, storePassword.toCharArray(), (keyPassword.ifBlank { storePassword }).toCharArray())
                .filter { it.cert != null }
                .map {
                    val c = it.cert!!
                    KeyDescriptor(it.alias, sha256(c.encoded), subject(c), isDebug(c, it.alias), it.privateKey != null)
                }
        } else {
            val ks = loadKeyStore(bytes, storePassword)
            ks.aliases().toList().mapNotNull { alias ->
                val cert = runCatching { ks.getCertificate(alias) as? X509Certificate }.getOrNull() ?: return@mapNotNull null
                KeyDescriptor(
                    alias,
                    sha256(cert.encoded),
                    subject(cert),
                    isDebug(cert, alias),
                    runCatching { ks.isKeyEntry(alias) }.getOrDefault(false),
                )
            }
        }
    }

    fun load(
        file: File,
        storePassword: String,
        alias: String,
        keyPassword: String,
    ): SigningKey {
        val bytes = file.readBytes()
        if (JksParser.isJks(bytes)) {
            val entries = JksParser.parse(
                bytes,
                storePassword.toCharArray(),
                (keyPassword.ifBlank { storePassword }).toCharArray(),
            ).filter { it.privateKey != null && it.chain.isNotEmpty() }
            if (entries.isEmpty()) throw IllegalArgumentException("没有可用的私钥，可能密码不正确")
            val pick = entries.firstOrNull { it.alias == alias }
                ?: if (entries.size == 1 && alias.isBlank()) entries.first()
                else throw IllegalArgumentException("密钥库里有多个私钥，请选择别名")
            val c = pick.chain.first()
            return SigningKey(
                pick.alias,
                pick.privateKey!!,
                pick.chain,
                sha256(c.encoded),
                subject(c),
                isDebug(c, pick.alias),
            )
        }
        val ks = loadKeyStore(bytes, storePassword)
        val aliases = ks.aliases().toList().filter { ks.isKeyEntry(it) }
        if (aliases.isEmpty()) throw IllegalArgumentException("密钥库里没有私钥")
        val pick = aliases.firstOrNull { it == alias }
            ?: if (aliases.size == 1 && alias.isBlank()) aliases.first()
            else throw IllegalArgumentException("密钥库里有多个私钥，请选择别名")
        val key = ks.getKey(pick, (keyPassword.ifBlank { storePassword }).toCharArray()) as? PrivateKey
            ?: throw IllegalArgumentException("私钥读取失败，可能密钥密码不正确")
        val chain = ks.getCertificateChain(pick).map { it as X509Certificate }
        val c = chain.first()
        return SigningKey(pick, key, chain, sha256(c.encoded), subject(c), isDebug(c, pick))
    }

    private fun loadKeyStore(bytes: ByteArray, password: String): KeyStore {
        val types = listOf("PKCS12", "JKS", "BKS")
        var last: Throwable? = null
        for (type in types) {
            try {
                val ks = KeyStore.getInstance(type)
                ks.load(ByteArrayInputStream(bytes), password.toCharArray())
                return ks
            } catch (t: Throwable) {
                last = t
            }
        }
        throw IllegalArgumentException("无法读取密钥库：${last?.message ?: "格式不支持或密码错误"}")
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun subject(cert: X509Certificate): String = cert.subjectX500Principal.name

    fun isDebug(cert: X509Certificate, alias: String): Boolean {
        val dn = cert.subjectX500Principal.name.lowercase()
        val issuer = cert.issuerX500Principal.name.lowercase()
        return dn.contains("cn=android debug") ||
                dn.contains("o=android") && dn.contains("c=us") ||
                issuer.contains("cn=android debug") ||
                alias.lowercase().contains("debug")
    }

    fun label(cert: X509Certificate): String {
        val cn = Regex("CN=([^,]+)", RegexOption.IGNORE_CASE).find(cert.subjectX500Principal.name)?.groupValues?.get(1)
        return cn?.trim().takeUnless { it.isNullOrBlank() } ?: cert.subjectX500Principal.name
    }

    fun copyInto(ctx: Context, file: File): File {
        val dir = File(ctx.filesDir, "packer/keys").apply { mkdirs() }
        val bytes = file.readBytes()
        val out = File(dir, "custom-${sha256(bytes).take(16)}.p12")
        out.writeBytes(bytes)
        return out
    }
}
