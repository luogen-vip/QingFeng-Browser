package com.qingfeng.browser.features.packer

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import org.bouncycastle.jce.provider.BouncyCastleProvider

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
        // 内置密钥用 keytool 17 生成，使用 PBES2 + AES-256 + SHA-256。
        // Android 7/8 的系统 BC 版本较旧，可能直接抛出“Wrong version of key store”；
        // 先走系统 Provider，失败后自动用随包的现代 BC 解析同一份 PKCS12。
        val ks = loadKeyStore(bytes, pass)
        val key = runCatching { ks.getKey(alias, pass.toCharArray()) as? PrivateKey }.getOrNull()
            ?: throw IllegalArgumentException("默认签名密钥读取失败：找不到私钥 $alias")
        val chain = runCatching { ks.getCertificateChain(alias)?.map { it as X509Certificate } }.getOrNull()
            ?: throw IllegalArgumentException("默认签名证书链读取失败")
        if (chain.isEmpty()) throw IllegalArgumentException("默认签名证书链为空")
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

    private val bcProvider: BouncyCastleProvider by lazy { BouncyCastleProvider() }

    /**
     * 依次尝试系统 Provider 和随包的 BouncyCastle。
     * JKS 已在上面用手写解析器处理；这里重点是 PKCS12 与 BKS。
     */
    private fun loadKeyStore(bytes: ByteArray, password: String): KeyStore {
        val types = listOf("PKCS12", "BKS", "JKS")
        val errors = mutableListOf<String>()
        for (type in types) {
            // 1) 系统自带的 Provider。Android 不同版本对 PBES2/AES-256 支持差异很大。
            try {
                val ks = KeyStore.getInstance(type)
                ks.load(ByteArrayInputStream(bytes), password.toCharArray())
                return ks
            } catch (t: Throwable) {
                errors += "$type: ${t.message ?: t.javaClass.simpleName}"
            }
            // 2) 随包 BC。用 getInstance(type, provider) 而不是全局注册，避免替换系统 BC 影响 TLS/WebView。
            try {
                val ks = KeyStore.getInstance(type, bcProvider)
                ks.load(ByteArrayInputStream(bytes), password.toCharArray())
                return ks
            } catch (t: Throwable) {
                errors += "BC-$type: ${t.message ?: t.javaClass.simpleName}"
            }
        }
        throw IllegalArgumentException(
            "无法读取密钥库：格式不支持或密码错误" +
                errors.distinct().take(3).joinToString("；", prefix = "（", postfix = "）"),
        )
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
