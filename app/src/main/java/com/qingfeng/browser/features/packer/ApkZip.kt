package com.qingfeng.browser.features.packer

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipFile

/** 端内重打 APK：保留模板 DEX/资源，替换清单、图标、配置，并做 4 字节对齐。 */
internal object ApkZip {

    private const val STORED = 0
    private const val DEFLATED = 8

    fun repack(
        template: File,
        output: File,
        replacements: Map<String, ByteArray>,
        additions: Map<String, ByteArray>,
    ) {
        output.parentFile?.mkdirs()
        val written = HashSet<String>()
        val out = ByteArrayOutputStream((template.length() + 6L * 1024 * 1024).toInt().coerceAtLeast(1024))
        val central = ByteArrayOutputStream()

        ZipFile(template).use { zip ->
            val entries = zip.entries().toList().sortedBy { it.name }
            for (e in entries) {
                if (e.isDirectory) continue
                val name = e.name
                if (isOldSignature(name)) continue
                if (name == "AndroidManifest.xml") continue
                if (written.contains(name)) continue
                val replacement = replacements[name]
                val data = replacement ?: zip.getInputStream(e).use { it.readBytes() }
                val method = if (name == "resources.arsc" || name == "AndroidManifest.xml") STORED
                else if (replacement != null) DEFLATED
                else e.method
                addEntry(out, central, name, data, method)
                written += name
            }
        }

        // 清单必须最后补，避免模板自带的旧清单混进去。
        val manifest = replacements["AndroidManifest.xml"]
            ?: throw IllegalArgumentException("缺少 AndroidManifest.xml")
        addEntry(out, central, "AndroidManifest.xml", manifest, STORED)
        written += "AndroidManifest.xml"

        for ((name, data) in replacements) {
            if (written.contains(name)) continue
            addEntry(out, central, name, data, DEFLATED)
            written += name
        }
        for ((name, data) in additions) {
            if (written.contains(name)) continue
            addEntry(out, central, name, data, DEFLATED)
            written += name
        }

        val centralOffset = out.size()
        out.write(central.toByteArray())
        val centralSize = out.size() - centralOffset
        // EOCD
        writeInt(out, 0x06054b50)
        writeShort(out, 0)
        writeShort(out, 0)
        writeShort(out, written.size)
        writeShort(out, written.size)
        writeInt(out, centralSize)
        writeInt(out, centralOffset)
        writeShort(out, 0)
        output.writeBytes(out.toByteArray())
    }

    private fun addEntry(
        out: ByteArrayOutputStream,
        central: ByteArrayOutputStream,
        name: String,
        data: ByteArray,
        method: Int,
    ) {
        val offset = out.size()
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val stored = method == STORED
        val crc = CRC32().apply { update(data) }.value
        val payload = if (stored) data else deflate(data)
        val extra = alignmentExtra(offset, nameBytes.size, stored)
        val flags = 0x0800 // UTF-8
        val date = 0x0021
        val time = 0

        writeInt(out, 0x04034b50)
        writeShort(out, 20)
        writeShort(out, flags)
        writeShort(out, method)
        writeShort(out, time)
        writeShort(out, date)
        writeInt(out, crc.toInt())
        writeInt(out, payload.size)
        writeInt(out, data.size)
        writeShort(out, nameBytes.size)
        writeShort(out, extra.size)
        out.write(nameBytes)
        out.write(extra)
        out.write(payload)

        writeInt(central, 0x02014b50)
        writeShort(central, 20)
        writeShort(central, 20)
        writeShort(central, flags)
        writeShort(central, method)
        writeShort(central, time)
        writeShort(central, date)
        writeInt(central, crc.toInt())
        writeInt(central, payload.size)
        writeInt(central, data.size)
        writeShort(central, nameBytes.size)
        writeShort(central, extra.size)
        writeShort(central, 0)
        writeShort(central, 0)
        writeShort(central, 0)
        writeInt(central, 0)
        writeInt(central, offset)
        central.write(nameBytes)
        central.write(extra)
    }

    private fun alignmentExtra(offset: Int, nameLen: Int, stored: Boolean): ByteArray {
        if (!stored) return ByteArray(0)
        // extra 字段本身固定占 4 字节头，所以要从 base+4 开始算 4 字节对齐。
        val base = offset + 30 + nameLen + 4
        val pad = (4 - (base % 4)) % 4
        // 额外字段本身也要是合法 TLV：头 4 字节 + 数据。
        val payload = pad
        val size = 4 + payload
        val e = ByteArray(size)
        e[0] = 0x99.toByte()
        e[1] = 0x99.toByte()
        e[2] = payload.toByte()
        e[3] = 0
        return e
    }

    private fun deflate(data: ByteArray): ByteArray {
        val d = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        d.setInput(data)
        d.finish()
        val out = ByteArrayOutputStream(data.size.coerceAtLeast(64))
        val buf = ByteArray(8192)
        while (!d.finished()) {
            val n = d.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        d.end()
        return out.toByteArray()
    }

    private fun isOldSignature(name: String): Boolean {
        val n = name.uppercase()
        if (!n.startsWith("META-INF/")) return false
        return n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".DSA") ||
                n.endsWith(".EC") || n.endsWith("MANIFEST.MF")
    }

    private fun writeShort(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeInt(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }
}
