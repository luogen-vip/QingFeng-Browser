package com.qingfeng.browser.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

@Serializable
data class LanguagePack(
    val id: String,
    val name: String,
    /** 目标语言标签，例如 ja / ko / fr；用于天气地名和站点标题基语言 */
    val language: String = "",
    /** 用户上传时的原始键值，导出“原始语言包”时原样保留 */
    val originalEntries: Map<String, String> = emptyMap(),
    /** 已规范化到界面源文字后的译文，实际生效用这一份 */
    val entries: Map<String, String> = emptyMap(),
    val updatedAt: Long = System.currentTimeMillis(),
)

data class LanguagePackPreview(
    val rawEntries: Map<String, String>,
    val entries: Map<String, String>,
    val language: String,
    val name: String,
    val covered: Int,
    val total: Int,
    val missing: List<String>,
)

/**
 * 用户自定义语言包。
 * 每套单独一个 JSON 文件，支持多套并存、随时切换、重命名、删除和导出。
 */
object LanguagePackStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val metadata = setOf(
        "app", "name", "language", "locale", "version", "author", "description",
        "entries", "strings", "translations", "messages", "values", "data", "source", "target", "id",
    )

    private fun dir(): File {
        val d = File(App.ctx.filesDir, "language_packs")
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun fileOf(id: String) = File(dir(), id.replace(Regex("[^a-zA-Z0-9_-]"), "_") + ".json")

    fun list(): List<LanguagePack> {
        val files = dir().listFiles { f -> f.isFile && f.extension.equals("json", true) } ?: return emptyList()
        return files.mapNotNull { f ->
            runCatching { json.decodeFromString<LanguagePack>(f.readText()) }.getOrNull()
                ?.takeIf { it.id.isNotBlank() }
        }.sortedByDescending { it.updatedAt }
    }

    fun pack(id: String): LanguagePack? = runCatching {
        val f = fileOf(id)
        if (!f.exists()) null else json.decodeFromString<LanguagePack>(f.readText())
    }.getOrNull()

    fun entries(id: String): Map<String, String> = pack(id)?.entries.orEmpty()

    fun targetTag(id: String): String = pack(id)?.language?.takeIf { it.isNotBlank() } ?: "en"

    fun save(p: LanguagePack) {
        val f = fileOf(p.id)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(json.encodeToString(p.copy(updatedAt = System.currentTimeMillis())))
        if (f.exists()) f.delete()
        tmp.renameTo(f)
    }

    fun rename(id: String, name: String): LanguagePack? {
        val p = pack(id) ?: return null
        val n = p.copy(name = name.trim().ifBlank { p.name })
        save(n)
        return n
    }

    fun updateLanguage(id: String, tag: String): LanguagePack? {
        val p = pack(id) ?: return null
        val n = p.copy(language = tag.trim())
        save(n)
        return n
    }

    fun updateEntry(id: String, source: String, target: String): LanguagePack? {
        val p = pack(id) ?: return null
        if (!Strings.catalog.containsKey(source)) return null
        val n = p.copy(entries = p.entries + (source to target))
        save(n)
        return n
    }

    fun delete(id: String) {
        fileOf(id).delete()
    }

    /**
     * 解析上传文件字节。中文 JSON 经常是 GBK/GB18030，个别工具导出 Big5 或 UTF-16；
     * 这里逐个编码尝试，按能匹配到的界面源文字数量选最优结果。
     */
    fun parse(bytes: ByteArray, fallbackName: String, languageHint: String = ""): LanguagePackPreview {
        val candidates = decodeCandidates(bytes)
        var firstError: Exception? = null
        var best: LanguagePackPreview? = null
        for (text in candidates) {
            val p = runCatching { parse(text, fallbackName, languageHint) }
                .onFailure { if (firstError == null) firstError = it as? Exception ?: Exception(it) }
                .getOrNull() ?: continue
            if (p.covered > (best?.covered ?: -1)) best = p
        }
        return best ?: throw (firstError ?: IllegalArgumentException("不是有效的 JSON 文件"))
    }

    private fun decodeCandidates(bytes: ByteArray): List<String> {
        val out = ArrayList<String>(5)
        when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                out += String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                out += String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                out += String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
        }
        // UTF-8 严格解码，避免把乱码当成合法 JSON。
        runCatching {
            val dec = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            out += dec.decode(ByteBuffer.wrap(bytes)).toString()
        }
        for (cs in listOf("GB18030", "Big5", "UTF-16LE", "UTF-16BE")) {
            runCatching { out += String(bytes, Charset.forName(cs)) }
        }
        return out.distinct()
    }

    /** 解析上传文件；格式只要包含“源文字→译文”的对象即可。 */
    fun parse(raw: String, fallbackName: String, languageHint: String = ""): LanguagePackPreview {
        if (raw.length > 8_000_000) throw IllegalArgumentException("文件过大（超过 8 MB）")
        val text = raw.removePrefix("\uFEFF").trim()
        if (text.isBlank()) throw IllegalArgumentException("文件为空")
        val root = runCatching { Json.parseToJsonElement(text) }.getOrElse {
            throw IllegalArgumentException("不是有效的 JSON 文件")
        }
        val name = when (root) {
            is JsonObject -> (root["name"] as? JsonPrimitive)?.content.orEmpty()
            else -> ""
        }.ifBlank { fallbackName }
        val language = languageHint.ifBlank {
            (root as? JsonObject)?.let { (it["language"] as? JsonPrimitive)?.content ?: (it["locale"] as? JsonPrimitive)?.content }.orEmpty()
        }
        val rawEntries = extract(root)
        if (rawEntries.isEmpty()) throw IllegalArgumentException("没有找到任何“原文: 译文”条目")
        val normalized = LinkedHashMap<String, String>()
        rawEntries.forEach { (k, v) ->
            if (v.length > 3000) return@forEach
            if (v.contains('\u0000')) return@forEach
            Strings.normalizeKey(k)?.let { src -> normalized[src] = v }
        }
        if (normalized.isEmpty()) throw IllegalArgumentException("语言包里没有与本应用界面文字匹配的条目，请检查原文列是否使用中文或英文界面文字")
        val (covered, missing) = Strings.coverage(normalized)
        return LanguagePackPreview(rawEntries, normalized, language, name, covered, Strings.catalog.size, missing)
    }

    private fun extract(root: JsonElement): Map<String, String> {
        if (root is JsonArray) return extractArray(root)
        if (root !is JsonObject) return emptyMap()
        // 常见结构：entries / strings / translations / messages / values / data / locale / pack。
        // 也兼容 {"zh": {"设置":"Settings"}} 与 {"translations":[{"source":...}]} 等变体。
        for (key in listOf("entries", "strings", "translations", "messages", "values", "data", "pack", "locale", "locales", "lang", "languages")) {
            val child = root[key] ?: continue
            if (child is JsonObject) {
                if (key == "locales" || key == "languages") {
                    val m = LinkedHashMap<String, String>()
                    child.values.forEach { v -> if (v is JsonObject) m.putAll(stringMap(v)) }
                    if (m.isNotEmpty()) return m
                }
                val m = stringMap(child)
                if (m.isNotEmpty()) return m
                // 包装层再套一层
                extract(child).takeIf { it.isNotEmpty() }?.let { return it }
            }
            if (child is JsonArray) {
                val m = extractArray(child)
                if (m.isNotEmpty()) return m
            }
        }
        return stringMap(root)
    }

    private fun stringMap(obj: JsonObject): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        obj.forEach { (k, v) ->
            if (k in metadata) return@forEach
            if (v is JsonPrimitive && v.isString) out[k] = v.content
        }
        return out
    }

    private fun extractArray(arr: JsonArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        arr.forEach { e ->
            if (e !is JsonObject) return@forEach
            val src = (e["source"] ?: e["key"] ?: e["from"] ?: e["original"] ?: e["src"] ?: e["原文"] ?: e["源文"])?.jsonPrimitiveOrNull()?.contentOrNull()
            val dst = (e["target"] ?: e["value"] ?: e["to"] ?: e["translation"] ?: e["translated"] ?: e["dst"] ?: e["译文"] ?: e["翻译"])?.jsonPrimitiveOrNull()?.contentOrNull()
            if (!src.isNullOrBlank() && dst != null) out[src] = dst
        }
        return out
    }

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive
    private fun JsonPrimitive.contentOrNull(): String? = if (isString) content else null

    fun create(preview: LanguagePackPreview, name: String = preview.name): LanguagePack {
        val id = "pack_" + System.currentTimeMillis().toString(36) + "_" + (100..999).random()
        val pack = LanguagePack(
            id = id,
            name = name.trim().ifBlank { "Language pack" },
            language = preview.language,
            originalEntries = preview.rawEntries,
            entries = preview.entries,
        )
        save(pack)
        return pack
    }

    fun export(p: LanguagePack, edited: Boolean): String {
        val entries = if (edited) p.entries else p.originalEntries
        return buildJsonObject {
            put("app", JsonPrimitive("qingfeng-browser-language-pack"))
            put("name", JsonPrimitive(p.name))
            put("language", JsonPrimitive(p.language))
            put("entries", JsonObject(entries.mapValues { JsonPrimitive(it.value) }))
        }.toString()
    }

    /** 建议的文件名，不含路径。 */
    fun fileName(p: LanguagePack): String {
        val n = p.name.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().ifBlank { "language-pack" }
        return "$n.json"
    }
}
