package com.qingfeng.browser.features.passwords

import android.content.Context
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.PageScripts
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.WebMessages
import com.qingfeng.browser.core.hostOf
import com.qingfeng.browser.core.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class SavePrompt(val tabId: Int, val host: String, var username: String, val password: String)

data class FillPrompt(val tabId: Int, val host: String, val logins: List<Pair<Long, String>>, val key: String)

data class FormFillPrompt(val tabId: Int, val host: String, val fields: Map<String, String>, val key: String)

/**
 * 登录保存提示与自动填充的状态机。页面脚本发来 loginSubmitted / formSubmitted / pageLoaded，
 * 这里据此生成各类提示卡片的数据。
 */
object PasswordAutofill {
    private const val SP_NAME = "qf_passwords"
    private const val CANDIDATE_TTL = 5 * 60 * 1000L

    private class Candidate(val username: String, val password: String, val time: Long)

    private val _savePrompt = MutableStateFlow<SavePrompt?>(null)
    val savePrompt: StateFlow<SavePrompt?> = _savePrompt

    private val _fillPrompt = MutableStateFlow<FillPrompt?>(null)
    val fillPrompt: StateFlow<FillPrompt?> = _fillPrompt

    private val _formFillPrompt = MutableStateFlow<FormFillPrompt?>(null)
    val formFillPrompt: StateFlow<FormFillPrompt?> = _formFillPrompt

    private val candidates = ConcurrentHashMap<String, Candidate>()
    private val dismissedFill = HashSet<String>()
    private val dismissedFormFill = HashSet<String>()
    private val dismissedSave = HashSet<String>()
    private var loadSeq = 0L

    private fun sp() = App.ctx.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    /** “永不”保存的站点 */
    fun isNeverHost(host: String): Boolean = sp().getBoolean(host, false)

    fun neverForHost() {
        val p = _savePrompt.value ?: return
        sp().edit().putBoolean(p.host, true).apply()
        candidates.remove(p.host)
        _savePrompt.value = null
        Toasts.show(L("已设置为不保存该网站的密码"))
    }

    fun init() {
        PageScripts.start.add { url -> if (url.startsWith("http")) PasswordScripts.startScript() else null }
        PageScripts.end.add { url -> if (url.startsWith("http")) PasswordScripts.endScript() else null }
        AppScope.launch {
            WebMessages.flow.collect { onMessage(it) }
        }
    }

    private fun onMessage(msg: com.qingfeng.browser.core.WebMsg) {
        if (msg.incognito) return
        val s = App.settings.value
        try {
            val data = JSONObject(msg.data ?: "{}")
            when (msg.type) {
                "loginSubmitted" -> if (s.autoFillPasswords) {
                    val pageHost = normalizeHost(hostOf(msg.url))
                    val claimed = normalizeHost(data.optString("host"))
                    if (pageHost.isBlank() || (claimed.isNotBlank() && claimed != pageHost)) return
                    val host = pageHost
                    val u = data.optString("username")
                    val p = data.optString("password")
                    if (host.isNotBlank() && p.isNotEmpty() && !isNeverHost(host)) {
                        candidates[host] = Candidate(u, p, System.currentTimeMillis())
                    }
                }
                "formSubmitted" -> if (s.autoFillForms) {
                    val pageHost = normalizeHost(hostOf(msg.url))
                    val claimed = normalizeHost(data.optString("host"))
                    if (pageHost.isBlank() || (claimed.isNotBlank() && claimed != pageHost)) return
                    val host = pageHost
                    val fields = data.optJSONObject("fields") ?: return
                    val map = LinkedHashMap<String, String>()
                    fields.keys().forEach { k -> val v = fields.optString(k); if (v.isNotBlank()) map[k] = v }
                    if (host.isNotBlank() && map.isNotEmpty()) saveFormData(host, map)
                }
                "pageLoaded" -> onPageLoaded(msg.tabId, normalizeHost(hostOf(msg.url)), data.optBoolean("hasPasswordField"), data.optJSONArray("keys"))
            }
        } catch (_: Exception) {
        }
    }

    private fun normalizeHost(raw: String): String = raw.trim().lowercase().removePrefix("www.")

    private fun onPageLoaded(tabId: Int, host: String, hasPwd: Boolean, keys: org.json.JSONArray?) {
        if (host.isBlank()) return
        val s = App.settings.value
        val key = "$tabId|$host|${System.currentTimeMillis()}|${loadSeq++}"
        val now = System.currentTimeMillis()
        candidates.entries.removeAll { now - it.value.time > CANDIDATE_TTL }

        // 1. 保存密码提示
        val cand = candidates[host]
        if (cand != null && s.autoFillPasswords && !isNeverHost(host)) {
            val mark = "$host|${cand.password.hashCode()}"
            val differs = try { PasswordStore.findFor(host).none { it.password == cand.password } } catch (_: Exception) { true }
            if ((!hasPwd || differs) && !dismissedSave.contains(mark)) {
                candidates.remove(host)
                _savePrompt.value = SavePrompt(tabId, host, cand.username, cand.password)
                return
            }
            candidates.remove(host)
        }

        // 2. 自动填充账号
        if (hasPwd && s.autoFillPasswords) {
            val logins = try { PasswordStore.findFor(host) } catch (_: Exception) { emptyList() }
            if (logins.isNotEmpty() && !dismissedFill.contains(key)) {
                _fillPrompt.value = FillPrompt(tabId, host, logins.map { it.id to it.username }, key)
                return
            }
        }

        // 3. 表单信息填充
        if (s.autoFillForms && keys != null && keys.length() > 0) {
            val saved = try { FormData.entriesFor(host) } catch (_: Exception) { emptyMap() }
            val matched = matchFields(keys, saved)
            if (matched.isNotEmpty() && !dismissedFormFill.contains(key)) {
                _formFillPrompt.value = FormFillPrompt(tabId, host, matched, key)
            }
        }
    }

    private fun matchFields(keys: org.json.JSONArray, saved: Map<String, String>): Map<String, String> {
        val pageKeys = (0 until keys.length()).map { norm(keys.optString(it)) }.filter { it.isNotEmpty() }
        val out = LinkedHashMap<String, String>()
        for ((name, value) in saved) {
            val n = norm(name)
            if (n.length < 3) continue
            if (pageKeys.any { k -> (k.contains(n) || n.contains(k)) && k.length >= 3 }) out[name] = value
        }
        return out
    }

    private fun norm(s: String): String = s.lowercase().replace(Regex("[^a-z0-9一-龥]"), "")

    private fun mark(set: HashSet<String>, key: String) {
        set.add(key)
        if (set.size > 512) {
            val it = set.iterator()
            while (set.size > 384 && it.hasNext()) { it.next(); it.remove() }
        }
    }

    private fun saveFormData(host: String, fields: Map<String, String>) {
        AppScope.launch(Dispatchers.IO) {
            try { FormData.save(host, fields) } catch (_: Exception) { }
        }
    }

    fun dismissSave() {
        val p = _savePrompt.value ?: return
        mark(dismissedSave, "${p.host}|${p.password.hashCode()}")
        candidates.remove(p.host)
        _savePrompt.value = null
    }

    fun editSaveUsername(username: String) {
        _savePrompt.value = _savePrompt.value?.also { it.username = username }
    }

    fun save() {
        val p = _savePrompt.value ?: return
        _savePrompt.value = null
        candidates.remove(p.host)
        AppScope.launch(Dispatchers.IO) {
            try {
                PasswordStore.save(p.host, p.username, p.password)
                Toasts.show(L("密码已保存"))
            } catch (_: Exception) {
                Toasts.show(L("保存失败"))
            }
        }
    }

    fun dismissFill(key: String) {
        mark(dismissedFill, key)
        if (_fillPrompt.value?.key == key) _fillPrompt.value = null
    }

    fun fill(tabId: Int, loginId: Long) {
        val prompt = _fillPrompt.value ?: return
        val login = try { PasswordStore.findFor(prompt.host).firstOrNull { it.id == loginId } } catch (_: Exception) { null } ?: return
        mark(dismissedFill, prompt.key)
        _fillPrompt.value = null
        AppScope.launch(Dispatchers.Main) {
            try {
                Tabs.evalJs(tabId, PasswordScripts.fillLoginJs(login.username, login.password))
                Toasts.show(L("已填入账号密码"))
            } catch (_: Exception) {
                Toasts.show(L("填入失败"))
            }
        }
    }

    fun dismissFormFill(key: String) {
        mark(dismissedFormFill, key)
        if (_formFillPrompt.value?.key == key) _formFillPrompt.value = null
    }

    fun fillForm(tabId: Int) {
        val prompt = _formFillPrompt.value ?: return
        mark(dismissedFormFill, prompt.key)
        _formFillPrompt.value = null
        AppScope.launch(Dispatchers.Main) {
            try {
                Tabs.evalJs(tabId, PasswordScripts.fillFormJs(prompt.fields))
                Toasts.show(L("已填入表单信息"))
            } catch (_: Exception) {
                Toasts.show(L("填入失败"))
            }
        }
    }

    /** 标签页关闭/切换时清理不属于当前标签的提示 */
    fun dropTab(tabId: Int) {
        if (_savePrompt.value?.tabId == tabId) { candidates.remove(_savePrompt.value?.host ?: ""); _savePrompt.value = null }
        _fillPrompt.value = _fillPrompt.value?.takeIf { it.tabId != tabId }
        _formFillPrompt.value = _formFillPrompt.value?.takeIf { it.tabId != tabId }
    }
}

/** 表单数据（地址、邮箱、电话等）存取 */
object FormData {
    private const val MAX_PER_HOST = 200

    fun save(host: String, fields: Map<String, String>) {
        val db = App.db
        val now = System.currentTimeMillis()
        db.tx {
            for ((k, v) in fields) {
                val updated = db.update(
                    "form_data", android.content.ContentValues().apply { put("value", v); put("time", now) },
                    "host = ? AND name = ?", arrayOf(host, k),
                )
                if (updated == 0) {
                    db.insert(
                        "form_data", android.content.ContentValues().apply {
                            put("host", host); put("name", k); put("value", v); put("time", now)
                        },
                    )
                }
            }
            db.exec(
                "DELETE FROM form_data WHERE host = ? AND id NOT IN (SELECT id FROM form_data WHERE host = ? ORDER BY time DESC LIMIT ?)",
                arrayOf(host, host, MAX_PER_HOST),
            )
        }
    }

    /** 某站点的全部表单数据（name -> value，取最新） */
    fun entriesFor(host: String): Map<String, String> {
        val h = host.removePrefix("www.")
        val out = LinkedHashMap<String, String>()
        val parts = h.split('.')
        for (i in 0 until parts.size - 1) {
            val dom = parts.drop(i).joinToString(".")
            App.db.q("SELECT name, value FROM form_data WHERE host = ? ORDER BY time DESC", arrayOf(dom)).use { c ->
                while (c.moveToNext()) {
                    val n = c.str("name")
                    if (!out.containsKey(n)) out[n] = c.str("value")
                }
            }
        }
        return out
    }

    fun deleteSince(since: Long) {
        App.db.delete("form_data", "time >= ?", arrayOf(since.toString()))
    }

    fun deleteAll() {
        App.db.delete("form_data", "1=1")
    }

    /** 表单字段的显示名 */
    fun labelOf(name: String): String = when (name) {
        "name" -> L("姓名")
        "phone" -> L("电话")
        "email" -> L("邮箱")
        "address" -> L("地址")
        "city" -> L("城市")
        "zip" -> L("邮编")
        "company" -> L("公司")
        "province" -> L("省份")
        "country" -> L("国家")
        else -> name
    }
}
