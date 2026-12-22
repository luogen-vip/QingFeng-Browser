package com.qingfeng.browser.features.packer

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

object PackStore {

    private lateinit var ctx: Context
    private val _records = MutableStateFlow<List<PackRecord>>(emptyList())
    val records: StateFlow<List<PackRecord>> = _records

    private val serial = ListSerializer(PackRecord.serializer())
    private val json = PackJson

    private fun dir(): File = File(ctx.filesDir, "packer")
    private fun recordsFile(): File = File(dir(), "records.json")
    fun apkFile(id: String): File = File(dir(), "apks/$id.apk")
    fun iconFile(id: String): File = File(dir(), "icons/$id.png")
    fun splashFile(id: String): File = File(dir(), "icons/$id-splash.png")
    fun offlineDir(id: String): File = File(dir(), "offline/$id")
    fun workDir(): File = File(dir(), "work")

    fun init(context: Context) {
        ctx = context.applicationContext
        dir().mkdirs()
        File(dir(), "apks").mkdirs()
        File(dir(), "icons").mkdirs()
        File(dir(), "keys").mkdirs()
        workDir().mkdirs()
        _records.value = load()
        markInterrupted()
    }

    fun create(config: PackConfig): PackRecord {
        val now = System.currentTimeMillis()
        val r = PackRecord(
            id = UUID.randomUUID().toString(),
            createdAt = now,
            updatedAt = now,
            config = config,
            status = "draft",
        )
        _records.value = listOf(r) + _records.value
        save()
        return r
    }

    fun update(record: PackRecord, persist: Boolean = true) {
        record.updatedAt = System.currentTimeMillis()
        val old = _records.value
        _records.value = old.map { if (it.id == record.id) record else it }
        if (persist) save()
    }

    fun touch(record: PackRecord) = update(record)

    fun remove(id: String) {
        _records.value.firstOrNull { it.id == id }?.let { r ->
            runCatching { apkFile(id).delete() }
            runCatching { iconFile(id).delete() }
            runCatching { splashFile(id).delete() }
            runCatching { offlineDir(id).deleteRecursively() }
        }
        _records.value = _records.value.filterNot { it.id == id }
        save()
    }

    /** 只删 APK，保留记录与配置，方便再次编辑。 */
    fun deleteApk(id: String) {
        val r = _records.value.firstOrNull { it.id == id } ?: return
        runCatching { apkFile(id).delete() }
        r.apkPath = ""
        r.apkSize = 0
        r.sha256 = ""
        r.builtAt = 0
        r.status = "draft"
        r.error = ""
        update(r)
    }

    fun get(id: String): PackRecord? = _records.value.firstOrNull { it.id == id }

    fun markInterrupted() {
        var changed = false
        _records.value = _records.value.map {
            if (it.status == "building") {
                changed = true
                it.copy(status = "failed", error = "上次打包被中断，请重新打包")
            } else it
        }
        if (changed) save()
    }

    private fun load(): List<PackRecord> {
        val f = recordsFile()
        if (!f.exists()) return emptyList()
        return runCatching {
            json.decodeFromString(serial, f.readText(Charsets.UTF_8))
        }.getOrElse { emptyList() }
    }

    private fun save() {
        runCatching {
            dir().mkdirs()
            val tmp = File(dir(), "records.json.tmp")
            tmp.writeText(json.encodeToString(serial, _records.value), Charsets.UTF_8)
            if (recordsFile().exists()) recordsFile().delete()
            tmp.renameTo(recordsFile())
        }
    }
}
