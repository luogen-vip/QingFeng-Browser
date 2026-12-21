package com.qingfeng.browser.core

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 多语言。界面文字一律写成 L("中文")，英文等译文在 [Strings.parts] 中登记，
 * 缺少译文时回退到中文原文。
 *
 * [revision] 是可被 Compose 观察的版本号：切换语言或启用/修改语言包后递增，
 * 所有读过 L() 的界面会立即重组，不依赖重启或清理后台。
 */
object Strings {
    val lang = MutableStateFlow(readBaseLang())
    /** 当前语言目标标签，例如 zh / en / ja；语言包用它决定天气等地名语言。 */
    @Volatile var targetTag: String = readTargetTag()
        private set
    @Volatile var activePackId: String? = null
        private set
    @Volatile private var packEntries: Map<String, String>? = null
    private val revisionState = mutableStateOf(0)
    val revision: Int get() = revisionState.value

    private val dict = ConcurrentHashMap<String, String>()
    /** 所有可翻译的界面源文字（中文原文）；语言包覆盖率以它为基准。 */
    val catalog = ConcurrentHashMap<String, Boolean>()
    /** 英文译文 → 中文原文，导入以英文原文为键的语言包时也能匹配。 */
    private val enToZh = ConcurrentHashMap<String, String>()

    fun init() {
        val setting = try { SettingsStore.settings.value.language } catch (_: Exception) { "zh" }
        activePackId = if (setting.startsWith("pack:")) setting.removePrefix("pack:").ifBlank { null } else null
        packEntries = activePackId?.let { runCatching { LanguagePackStore.entries(it) }.getOrNull() }
        val base = readBaseLang(setting)
        targetTag = when {
            setting.startsWith("pack:") -> activePackId?.let { runCatching { LanguagePackStore.targetTag(it) }.getOrNull() } ?: "en"
            setting == "system" -> if (Locale.getDefault().language == "zh") "zh" else Locale.getDefault().language
            else -> base
        }
        lang.value = base
        revisionState.value++
    }

    private fun readBaseLang(setting: String = try { SettingsStore.settings.value.language } catch (_: Exception) { "zh" }): String {
        if (setting.startsWith("pack:")) {
            val tag = activePackId?.let { runCatching { LanguagePackStore.targetTag(it) }.getOrNull() }.orEmpty()
            return if (tag.startsWith("zh")) "zh" else "en"
        }
        if (setting == "system") return if (Locale.getDefault().language == "zh") "zh" else "en"
        return if (setting == "zh") "zh" else "en"
    }

    private fun readTargetTag(): String {
        val setting = try { SettingsStore.settings.value.language } catch (_: Exception) { "zh" }
        if (setting.startsWith("pack:")) {
            return runCatching { LanguagePackStore.targetTag(setting.removePrefix("pack:")) }.getOrNull() ?: "en"
        }
        if (setting == "system") return Locale.getDefault().toLanguageTag()
        return setting
    }

    fun register(part: Map<String, String>) {
        dict.putAll(part)
        part.forEach { (zh, en) ->
            catalog[zh] = true
            if (en.isNotBlank() && en != zh) enToZh.putIfAbsent(en, zh)
        }
    }

    fun t(zh: String): String {
        revisionState.value // 让使用 L() 的 Compose 作用域订阅语言版本
        // 自定义语言包优先于内置语言；目标语言是中文时也必须先查语言包。
        packEntries?.get(zh)?.takeIf { it.isNotBlank() }?.let { return it }
        if (lang.value == "zh") return zh
        return dict[zh] ?: zh
    }

    /** 当前是否处于某套自定义语言包。 */
    fun usingPack(): Boolean = activePackId != null

    fun activePackName(): String? = activePackId?.let { runCatching { LanguagePackStore.pack(it)?.name }.getOrNull() }

    /** 将任意键（中文原文或英文译文）规范成界面源文字。 */
    fun normalizeKey(key: String): String? {
        val k = key.trim()
        if (k.isBlank()) return null
        if (catalog.containsKey(k)) return k
        enToZh[k]?.let { return it }
        // 兼容 AI/表格生成的语言包：原文可能多一个称呼、省略号或标点。
        val loose = looseText(k)
        if (loose.isBlank()) return null
        catalog.keys.firstOrNull { looseText(it) == loose }?.let { return it }
        // 仅做保守的包含匹配，且至少 3 个有效字符，避免把短词误配到长句。
        var best: String? = null
        catalog.keys.forEach { src ->
            val s = looseText(src)
            if (s.length >= 3 && loose.contains(s) && (best == null || s.length > looseText(best!!).length)) best = src
        }
        if (best != null) return best
        catalog.keys.forEach { src ->
            val s = looseText(src)
            if (s.length >= 3 && s.contains(loose) && loose.length >= 3) {
                if (best == null || s.length < looseText(best!!).length) best = src
            }
        }
        return best
    }

    private fun looseText(s: String): String =
        s.filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT)

    /** 语言包改动后立即应用，无需重启。 */
    fun reloadPack() {
        packEntries = activePackId?.let { runCatching { LanguagePackStore.entries(it) }.getOrNull() }
        revisionState.value++
    }

    /** 启用某套语言包（id=null 表示停用）。 */
    fun activatePack(id: String?) {
        if (id == null) {
            val restore = SettingsStore.settings.value.languageBeforePack
                .takeIf { it == "zh" || it == "en" || it == "system" } ?: "zh"
            SettingsStore.update { it.copy(language = restore) }
            activePackId = null
        } else {
            val current = SettingsStore.settings.value.language
            val before = if (current.startsWith("pack:")) SettingsStore.settings.value.languageBeforePack else current
            SettingsStore.update { it.copy(language = "pack:$id", languageBeforePack = before) }
            activePackId = id
        }
        init()
    }

    fun coverage(entries: Map<String, String>): Pair<Int, List<String>> {
        val total = catalog.keys
        val covered = total.filter { entries.containsKey(it) }
        return covered.size to (total - covered.toSet()).sorted()
    }
}

/** 取界面文字 */
fun L(zh: String): String = Strings.t(zh)
