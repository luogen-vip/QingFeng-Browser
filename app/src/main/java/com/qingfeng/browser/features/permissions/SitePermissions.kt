package com.qingfeng.browser.features.permissions

import android.content.ContentValues
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.str
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class SitePerms(
    val host: String,
    val location: String,
    val camera: String,
    val microphone: String,
    val notifications: String,
)

/** 网站权限（定位 / 相机 / 麦克风 / 通知），每站一行，值为 allow | deny | ask */
object SitePermissions {
    const val KIND_LOCATION = "location"
    const val KIND_CAMERA = "camera"
    const val KIND_MIC = "microphone"
    const val KIND_NOTIFICATIONS = "notifications"
    const val ALLOW = "allow"
    const val DENY = "deny"
    const val ASK = "ask"

    val KINDS = listOf(KIND_LOCATION, KIND_CAMERA, KIND_MIC, KIND_NOTIFICATIONS)

    private val _changed = MutableStateFlow(0L)
    val changed: StateFlow<Long> = _changed

    private fun bump() { _changed.value = _changed.value + 1 }

    fun get(host: String, kind: String): String {
        if (!KINDS.contains(kind)) return ASK
        return try {
            App.db.string("SELECT `$kind` FROM site_permissions WHERE host = ?", arrayOf(host.lowercase())) ?: ASK
        } catch (_: Exception) {
            ASK
        }
    }

    fun set(host: String, kind: String, value: String) {
        if (!KINDS.contains(kind)) return
        val v = if (value == ALLOW || value == DENY) value else ASK
        val h = host.lowercase()
        val db = App.db
        db.tx {
            val exists = db.long("SELECT count(*) FROM site_permissions WHERE host = ?", arrayOf(h)) > 0
            val cv = ContentValues().apply { put(kind, v) }
            if (exists) db.update("site_permissions", cv, "host = ?", arrayOf(h))
            else {
                cv.put("host", h)
                KINDS.forEach { if (it != kind) cv.put(it, ASK) }
                db.insert("site_permissions", cv)
            }
        }
        bump()
    }

    fun reset(host: String) {
        App.db.delete("site_permissions", "host = ?", arrayOf(host.lowercase()))
        bump()
    }

    fun resetAll() {
        App.db.delete("site_permissions", "1=1")
        bump()
    }

    fun all(): List<SitePerms> {
        val out = ArrayList<SitePerms>()
        try {
            App.db.q("SELECT host, location, camera, microphone, notifications FROM site_permissions ORDER BY host").use { c ->
                while (c.moveToNext()) {
                    out.add(
                        SitePerms(
                            c.str("host"), c.str("location"), c.str("camera"),
                            c.str("microphone"), c.str("notifications"),
                        ),
                    )
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun labelOf(value: String): String = when (value) {
        ALLOW -> com.qingfeng.browser.core.L("允许")
        DENY -> com.qingfeng.browser.core.L("拒绝")
        else -> com.qingfeng.browser.core.L("每次询问")
    }
}
