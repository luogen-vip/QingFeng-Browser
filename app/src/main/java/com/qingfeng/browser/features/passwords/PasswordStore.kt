package com.qingfeng.browser.features.passwords

import android.content.ContentValues
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.long
import com.qingfeng.browser.core.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 一条已解密的登录信息 */
data class SavedLogin(
    val id: Long,
    val host: String,
    val username: String,
    val password: String,
    val note: String,
    val time: Long,
)

/**
 * 密码存储。密码用 Android Keystore 中的 AES-256-GCM 密钥加密，密文格式 base64(iv) + ":" + base64(data)。
 * 所有函数为阻塞调用（Keystore 较慢），请放在 IO 线程使用；[findFor] 可在主线程调用（使用内存缓存）。
 */
object PasswordStore {
    private const val ALIAS = "qf_pw"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORM = "AES/GCM/NoPadding"
    private const val IV_LEN = 12

    private val _changed = MutableStateFlow(0L)
    /** 每次增删改后自增 */
    val changed: StateFlow<Long> = _changed

    private class Row(val id: Long, val host: String, val username: String, val secret: String, val note: String, val time: Long)

    @Volatile
    private var cache: MutableList<SavedLogin>? = null
    private val lock = Any()

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String): ByteArray? = try { Base64.decode(s, Base64.NO_WRAP) } catch (_: Exception) { null }

    fun encryptSecret(plain: String): String {
        val iv = ByteArray(IV_LEN).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return b64(iv) + ":" + b64(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    fun decryptSecret(encrypted: String): String {
        if (encrypted.isEmpty()) return ""
        return try {
            val idx = encrypted.indexOf(':')
            if (idx <= 0) return ""
            val iv = unb64(encrypted.substring(0, idx)) ?: return ""
            val data = unb64(encrypted.substring(idx + 1)) ?: return ""
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    /** 保存；同一 host + username 已存在时覆盖 */
    fun save(host: String, username: String, password: String, note: String = "") {
        withContextBlocking {
            val db = App.db
            val h = host.trim().lowercase()
            db.tx {
                db.delete("passwords", "host = ? AND username = ?", arrayOf(h, username))
                val cv = ContentValues().apply {
                    put("host", h)
                    put("username", username)
                    put("secret", encryptSecret(password))
                    put("note", note)
                    put("time", System.currentTimeMillis())
                }
                db.insert("passwords", cv)
            }
        }
    }

    fun update(id: Long, username: String, password: String, note: String) {
        withContextBlocking {
            val cv = ContentValues().apply {
                put("username", username)
                put("secret", encryptSecret(password))
                put("note", note)
            }
            App.db.update("passwords", cv, "id = ?", arrayOf(id.toString()))
        }
    }

    fun delete(id: Long) {
        withContextBlocking { App.db.delete("passwords", "id = ?", arrayOf(id.toString())) }
    }

    fun deleteAll() {
        withContextBlocking { App.db.delete("passwords", "1=1") }
    }

    /** 全部登录信息（按站点分组排序） */
    fun list(): List<SavedLogin> {
        val c = cache
        if (c != null) return c.toList()
        synchronized(lock) {
            cache?.let { return it.toList() }
            return reload().toList()
        }
    }

    /** 与站点匹配的登录信息：完全相同或任意父域名匹配 */
    fun findFor(host: String): List<SavedLogin> {
        val h = host.trim().lowercase().removePrefix("www.")
        if (h.isEmpty()) return emptyList()
        val cur = list()
        val parts = h.split('.')
        val out = ArrayList<SavedLogin>()
        for (i in 0 until parts.size - 1) {
            val dom = parts.drop(i).joinToString(".")
            for (l in cur) if (l.host == dom) out.add(l)
        }
        return out.sortedByDescending { it.time }
    }

    /** 初始化：在 IO 线程加载缓存 */
    fun warmUp() {
        com.qingfeng.browser.core.AppScope.launch(Dispatchers.IO) { try { reload() } catch (_: Exception) { } }
    }

    private fun withContextBlocking(block: () -> Unit) {
        synchronized(lock) {
            block()
        }
        _changed.value = _changed.value + 1
        try { reload() } catch (_: Exception) { cache = null }
    }

    private fun reload(): MutableList<SavedLogin> {
        val rows = ArrayList<SavedLogin>()
        App.db.q("SELECT id, host, username, secret, note, time FROM passwords ORDER BY host, time DESC").use { c ->
            while (c.moveToNext()) {
                rows.add(
                    SavedLogin(
                        c.long("id"), c.str("host"), c.str("username"),
                        decryptSecret(c.str("secret")), c.str("note"), c.long("time"),
                    ),
                )
            }
        }
        cache = rows
        return rows
    }

    /** 删除某时间之后保存的密码（清除浏览数据用） */
    fun deleteSince(timeMs: Long) {
        withContextBlocking { App.db.delete("passwords", "time >= ?", arrayOf(timeMs.toString())) }
    }

    /** 清空缓存中的明文（内存） */
    fun clearMemoryCache() {
        synchronized(lock) { cache = null }
    }
}
