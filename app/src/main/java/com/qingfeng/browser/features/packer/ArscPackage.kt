package com.qingfeng.browser.features.packer

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * resources.arsc 里带一份资源表包名（不是 manifest 的 package）。
 *
 * 壳模板是固定包名，生成新包后如果只改 AndroidManifest.xml，资源表包名会与
 * manifest 不一致。aapt2 还能读，但部分 OEM 安装器会直接判“安装包解析失败”，
 * 资源型图标/名称也可能解析不到。这里只改 ResTable_package 的 name 字段，
 * 不碰资源内容，最大程度保持模板资源可用。
 */
internal object ArscPackage {

    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_TABLE_PACKAGE_TYPE = 0x0200
    private const val PACKAGE_NAME_BYTES = 128 * 2

    fun patch(bytes: ByteArray, packageName: String): ByteArray {
        if (packageName.isBlank()) return bytes
        val out = bytes.copyOf()
        val buffer = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buffer.getShort(2).toInt() and 0xFFFF
        var offset = if (headerSize in 8..out.size) headerSize else 12
        while (offset + 8 <= out.size) {
            val type = buffer.getShort(offset).toInt() and 0xFFFF
            val size = buffer.getInt(offset + 4)
            if (size < 8) break
            if (type == RES_TABLE_PACKAGE_TYPE && offset + 12 + PACKAGE_NAME_BYTES <= out.size) {
                writeName(out, offset + 12, packageName)
            }
            // 只处理顶层 chunk；resources.arsc 的 package chunk 是 headerSize 之后的第一层。
            if (offset + size > out.size || type == RES_TABLE_TYPE) break
            offset += size
        }
        return out
    }

    private fun writeName(dst: ByteArray, offset: Int, packageName: String) {
        val chars = packageName.take(127)
        for (i in 0 until 128) {
            val ch = if (i < chars.length) chars[i] else '\u0000'
            dst[offset + i * 2] = ch.code.toByte()
            dst[offset + i * 2 + 1] = (ch.code ushr 8).toByte()
        }
    }
}
