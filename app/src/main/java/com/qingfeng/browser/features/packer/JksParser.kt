package com.qingfeng.browser.features.packer

import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import javax.crypto.EncryptedPrivateKeyInfo

/**
 * Android 系统没有稳定的 JKS KeyStore Provider，而 Android Studio 默认又常导出 .jks。
 * 这里按 JKS 文件格式直接解析，避免为了一个签名功能引入一整套 BouncyCastle。
 */
internal object JksParser {

    data class Entry(
        val alias: String,
        val privateKey: PrivateKey?,
        val chain: List<X509Certificate>,
        val cert: X509Certificate?,
    )

    fun isJks(bytes: ByteArray): Boolean =
        bytes.size > 16 && bytes[0].toInt() == 0xFE.toInt() && bytes[1].toInt() == 0xED.toInt()
                && bytes[2].toInt() == 0xFE.toInt() && bytes[3].toInt() == 0xED.toInt()

    fun parse(bytes: ByteArray, storePassword: CharArray, keyPassword: CharArray? = null): List<Entry> {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(readInt(input) == 0xFEEDFEED.toInt()) { "不是 JKS 密钥库" }
            val version = readInt(input)
            require(version == 1 || version == 2) { "不支持 JKS 版本 $version" }
            val count = readInt(input)
            require(count in 0..10_000) { "JKS 条目数量异常" }
            val out = ArrayList<Entry>(count)
            repeat(count) {
                val tag = readInt(input)
                val alias = readUtf(input)
                val timestamp = input.readLong()
                if (tag == 1) {
                    val protectedKey = readBytes(input)
                    val chainCount = readInt(input)
                    val chain = ArrayList<X509Certificate>(chainCount)
                    repeat(chainCount) {
                        val type = if (version == 2) readUtf(input) else "X.509"
                        require(type.equals("X.509", true)) { "不支持的证书类型 $type" }
                        val certBytes = readBytes(input)
                        chain += cert(certBytes)
                    }
                    val pk = runCatching { decryptKey(protectedKey, keyPassword ?: storePassword) }.getOrNull()
                    out += Entry(alias, pk, chain, chain.firstOrNull())
                } else if (tag == 2) {
                    val type = if (version == 2) readUtf(input) else "X.509"
                    require(type.equals("X.509", true)) { "不支持的证书类型 $type" }
                    val certBytes = readBytes(input)
                    out += Entry(alias, null, emptyList(), cert(certBytes))
                } else {
                    // 未知条目类型：按格式无法安全跳过，直接结束
                    throw IllegalArgumentException("JKS 条目类型异常: $tag")
                }
            }
            return out
        }
    }

    private fun decryptKey(protectedBytes: ByteArray, password: CharArray): PrivateKey {
        // JKS 的 KeyProtector 输出是 [20 字节 salt][加密后的 PKCS#8][20 字节校验]，
        // 不是标准 PKCS#8 EncryptedPrivateKeyInfo。旧代码把它当 DER 解析，导致
        // Android Studio 导出的 JKS 全部报“私钥格式错误”。只有确实以 DER SEQUENCE
        // 开头的文件才走 EncryptedPrivateKeyInfo 兼容路径。
        val data = if (protectedBytes.size > 2 && (protectedBytes[0].toInt() and 0xFF) == 0x30) {
            runCatching { EncryptedPrivateKeyInfo(protectedBytes).encryptedData }.getOrDefault(protectedBytes)
        } else protectedBytes
        require(data.size > 40) { "JKS 私钥数据异常" }
        val salt = data.copyOfRange(0, 20)
        val encryptedKey = data.copyOfRange(20, data.size - 20)
        val check = data.copyOfRange(data.size - 20, data.size)
        val pass = passwordBytes(password)
        val digest = sha1(pass + salt)
        var xor = digest
        val plain = ByteArray(encryptedKey.size)
        var pos = 0
        while (pos < encryptedKey.size) {
            for (i in xor.indices) {
                if (pos >= plain.size) break
                plain[pos] = (encryptedKey[pos].toInt() xor xor[i].toInt()).toByte()
                pos++
            }
            xor = sha1(pass + xor)
        }
        require(MessageDigest.isEqual(check, sha1(pass + plain + salt))) { "密钥库密码错误" }
        val spec = PKCS8EncodedKeySpec(plain)
        for (alg in listOf("RSA", "EC", "DSA")) {
            runCatching { return KeyFactory.getInstance(alg).generatePrivate(spec) }
        }
        throw IllegalArgumentException("无法识别的私钥算法")
    }

    private fun passwordBytes(password: CharArray): ByteArray {
        val out = ByteArray(password.size * 2)
        for (i in password.indices) {
            out[i * 2] = (password[i].code ushr 8).toByte()
            out[i * 2 + 1] = password[i].code.toByte()
        }
        return out
    }

    private fun sha1(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(bytes)

    private fun cert(bytes: ByteArray): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate

    private fun readInt(input: DataInputStream): Int {
        val b = ByteArray(4)
        input.readFully(b)
        return ((b[0].toInt() and 0xFF) shl 24) or ((b[1].toInt() and 0xFF) shl 16) or
                ((b[2].toInt() and 0xFF) shl 8) or (b[3].toInt() and 0xFF)
    }

    private fun readUtf(input: DataInputStream): String {
        val len = input.readUnsignedShort()
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readBytes(input: DataInputStream): ByteArray {
        val len = input.readInt()
        require(len in 0..64 * 1024 * 1024) { "JKS 数据长度异常" }
        val bytes = ByteArray(len)
        input.readFully(bytes)
        return bytes
    }
}
