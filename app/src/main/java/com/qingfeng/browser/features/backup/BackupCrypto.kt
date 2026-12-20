package com.qingfeng.browser.features.backup

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** 口令加密：PBKDF2-HMAC-SHA256 派生 256 位密钥，AES/GCM 加密。输出 base64 字段 {salt, iv, ct}。 */
object BackupCrypto {
    const val ITERATIONS = 120000
    private const val MAGIC = "QFBK1"

    class WrongPassphraseException : Exception("bad passphrase")

    private fun pbkdf2Sha256(passphrase: String, salt: ByteArray, iterations: Int, len: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(passphrase.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val hLen = mac.macLength
        val blocks = (len + hLen - 1) / hLen
        val out = ByteArray(len)
        for (b in 1..blocks) {
            mac.update(salt)
            mac.update(byteArrayOf((b ushr 24).toByte(), (b ushr 16).toByte(), (b ushr 8).toByte(), b.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            repeat(iterations - 1) {
                u = mac.doFinal(u)
                for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
            }
            System.arraycopy(t, 0, out, (b - 1) * hLen, minOf(hLen, len - (b - 1) * hLen))
        }
        return out
    }

    private fun key(passphrase: String, salt: ByteArray): SecretKeySpec =
        SecretKeySpec(pbkdf2Sha256(passphrase, salt, ITERATIONS, 32), "AES")

    class Encrypted(val salt: String, val iv: String, val ct: String)

    fun encrypt(plain: String, passphrase: String): Encrypted {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(passphrase, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC.toByteArray())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Encrypted(b64(salt), b64(iv), b64(ct))
    }

    /** 口令不正确或内容被改动时抛出 [WrongPassphraseException] */
    fun decrypt(salt: String, iv: String, ct: String, passphrase: String): String {
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(passphrase, unb64(salt)), GCMParameterSpec(128, unb64(iv)))
            cipher.updateAAD(MAGIC.toByteArray())
            String(cipher.doFinal(unb64(ct)), Charsets.UTF_8)
        } catch (e: Exception) {
            throw WrongPassphraseException()
        }
    }

    private fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)
}
