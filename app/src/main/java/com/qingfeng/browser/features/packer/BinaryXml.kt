package com.qingfeng.browser.features.packer

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 一个只服务打包器的二进制 XML（AXML）写出器。
 *
 * Android 安装包里的 AndroidManifest.xml 不是文本，而是 AXML。端内没有 aapt2，
 * 所以这里直接按 AXML 结构生成清单；属性 resourceId 取自 android.R.attr，保证
 * 系统按 framework 属性解析，而不是按字符串名猜。
 */
internal object BinaryXml {

    const val TYPE_STRING = 0x03
    const val TYPE_REFERENCE = 0x01
    const val TYPE_INT_DEC = 0x10
    const val TYPE_INT_BOOLEAN = 0x12

    data class Attr(
        val name: String,
        val resourceId: Int,
        val type: Int,
        val string: String? = null,
        val int: Int = 0,
        val androidNamespace: Boolean = true,
    )

    data class Element(
        val name: String,
        val attrs: List<Attr> = emptyList(),
        val children: List<Element> = emptyList(),
    )

    fun string(name: String, resourceId: Int, value: String): Attr =
        Attr(name, resourceId, TYPE_STRING, string = value)

    fun int(name: String, resourceId: Int, value: Int): Attr =
        Attr(name, resourceId, TYPE_INT_DEC, int = value)

    fun bool(name: String, resourceId: Int, value: Boolean): Attr =
        Attr(name, resourceId, TYPE_INT_BOOLEAN, int = if (value) -1 else 0)

    fun ref(name: String, resourceId: Int, value: Int): Attr =
        Attr(name, resourceId, TYPE_REFERENCE, int = value)

    fun raw(name: String, value: String): Attr =
        Attr(name, 0, TYPE_STRING, string = value, androidNamespace = false)

    fun build(root: Element): ByteArray {
        val strings = LinkedHashMap<String, Int>()
        fun index(s: String): Int = strings.getOrPut(s) { strings.size }

        // 先收集所有字符串与属性 resourceId。resourceMap 是“按字符串池下标”的数组。
        val pendingElements = ArrayDeque<Element>()
        pendingElements.add(root)
        val resourceIds = HashMap<Int, Int>()
        while (pendingElements.isNotEmpty()) {
            val e = pendingElements.removeFirst()
            index(e.name)
            for (a in e.attrs) {
                val idx = index(a.name)
                if (a.resourceId != 0) resourceIds[idx] = a.resourceId
                a.string?.let { index(it) }
            }
            for (c in e.children) pendingElements.add(c)
        }
        index("android")
        index("http://schemas.android.com/apk/res/android")
        // 属性字符串必须在字符串池里，才能被 resourceMap 命中。

        val body = ByteArrayOutputStream()
        body.chunk(0x0100, 16, 24) // start namespace
        body.writeInt(0xFFFFFFFF.toInt()) // line
        body.writeInt(0xFFFFFFFF.toInt()) // comment
        body.writeInt(index("android"))
        body.writeInt(index("http://schemas.android.com/apk/res/android"))

        writeElement(body, root, ::index)

        body.chunk(0x0101, 16, 24) // end namespace
        body.writeInt(0xFFFFFFFF.toInt())
        body.writeInt(0xFFFFFFFF.toInt())
        body.writeInt(index("android"))
        body.writeInt(index("http://schemas.android.com/apk/res/android"))

        val stringPool = buildStringPool(strings)
        val resourceMap = buildResourceMap(strings.size, resourceIds)
        val total = 8 + stringPool.size + resourceMap.size + body.size()

        val out = ByteArrayOutputStream(total)
        out.chunk(0x0003, 8, total)
        out.write(stringPool)
        out.write(resourceMap)
        out.write(body.toByteArray())
        return out.toByteArray()
    }

    private fun writeElement(out: ByteArrayOutputStream, e: Element, index: (String) -> Int) {
        // aapt2 会按 framework 资源 ID 排序属性；PackageParser 对属性顺序也有隐式依赖。
        val attrs = e.attrs.sortedWith(compareBy<Attr> { if (it.resourceId == 0) Int.MAX_VALUE else it.resourceId })
        val attrStart = 20
        val attrSize = 20
        val size = 16 + attrStart + attrs.size * attrSize
        out.chunk(0x0102, 16, size)
        out.writeInt(0xFFFFFFFF.toInt()) // line
        out.writeInt(0xFFFFFFFF.toInt()) // comment
        out.writeInt(0xFFFFFFFF.toInt()) // ns
        out.writeInt(index(e.name))
        out.writeShort(attrStart)
        out.writeShort(attrSize)
        out.writeShort(attrs.size)
        out.writeShort(0) // idIndex
        out.writeShort(0) // classIndex
        out.writeShort(0) // styleIndex
        for (a in attrs) {
            out.writeInt(if (a.androidNamespace) index("http://schemas.android.com/apk/res/android") else 0xFFFFFFFF.toInt())
            out.writeInt(index(a.name))
            out.writeInt(if (a.type == TYPE_STRING && a.string != null) index(a.string) else 0xFFFFFFFF.toInt())
            out.writeShort(8) // Res_value size
            out.write(0)
            out.write(a.type)
            out.writeInt(
                when (a.type) {
                    TYPE_STRING -> index(a.string ?: "")
                    else -> a.int
                }
            )
        }
        for (c in e.children) writeElement(out, c, index)
        out.chunk(0x0103, 16, 24)
        out.writeInt(0xFFFFFFFF.toInt())
        out.writeInt(0xFFFFFFFF.toInt())
        out.writeInt(0xFFFFFFFF.toInt())
        out.writeInt(index(e.name))
    }

    private fun buildStringPool(strings: LinkedHashMap<String, Int>): ByteArray {
        val count = strings.size
        val data = ByteArrayOutputStream()
        val offsets = IntArray(count)
        for ((s, i) in strings) {
            offsets[i] = data.size()
            val units = s.length
            if (units > 0x7FFF) {
                data.writeShort((units ushr 16) or 0x8000)
            }
            data.writeShort(units and 0xFFFF)
            for (ch in s) {
                data.write(ch.code and 0xFF)
                data.write((ch.code ushr 8) and 0xFF)
            }
            data.writeShort(0)
        }
        while (data.size() % 4 != 0) data.write(0)
        val stringsStart = 28 + count * 4
        val size = stringsStart + data.size()
        val out = ByteArrayOutputStream(size)
        out.chunk(0x0001, 28, size)
        out.writeInt(count)
        out.writeInt(0) // styleCount
        out.writeInt(0) // flags: UTF-16
        out.writeInt(stringsStart)
        out.writeInt(0) // stylesStart
        for (o in offsets) out.writeInt(o)
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    private fun buildResourceMap(stringCount: Int, ids: Map<Int, Int>): ByteArray {
        val size = 8 + stringCount * 4
        val out = ByteArrayOutputStream(size)
        out.chunk(0x0180, 8, size)
        for (i in 0 until stringCount) out.writeInt(ids[i] ?: 0)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.chunk(type: Int, headerSize: Int, size: Int) {
        writeShort(type)
        writeShort(headerSize)
        writeInt(size)
    }

    private fun ByteArrayOutputStream.writeShort(v: Int) {
        write(v and 0xFF)
        write((v ushr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeInt(v: Int) {
        write(v and 0xFF)
        write((v ushr 8) and 0xFF)
        write((v ushr 16) and 0xFF)
        write((v ushr 24) and 0xFF)
    }
}
