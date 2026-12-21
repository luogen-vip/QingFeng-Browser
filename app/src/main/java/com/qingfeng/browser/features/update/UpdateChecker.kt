package com.qingfeng.browser.features.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.features.downloads.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

data class UpdateInfo(
    val tag: String,
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val publishedAt: String,
)

/**
 * 通过 GitHub Releases 检查更新。手动检查始终发起一次新的网络请求（带防缓存参数），
 * 所以仓库刚发布的版本可以立即被检测到。
 */
object UpdateChecker {
    private val _latest = MutableStateFlow<UpdateInfo?>(null)
    val latest: StateFlow<UpdateInfo?> = _latest
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _error = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _error

    /** 需要弹窗提醒用户的新版本（自动检查发现） */
    val pendingPrompt = MutableStateFlow<UpdateInfo?>(null)

    fun versionCodeOf(v: String): Long {
        val nums = Regex("\\d+").findAll(v).map { it.value.toLong() }.toList()
        var r = 0L
        for (i in 0 until 4) r = r * 1000 + (nums.getOrNull(i) ?: 0L)
        return r
    }

    fun currentVersion(): String = try {
        App.ctx.packageManager.getPackageInfo(App.ctx.packageName, 0).versionName ?: "1.0.0"
    } catch (_: Exception) { "1.0.0" }

    suspend fun check(force: Boolean): UpdateInfo? {
        if (_busy.value) return _latest.value
        _busy.value = true
        _error.value = null
        try {
            val repo = App.settings.value.updateRepo.trim().trimStart('/')
            val url = "https://api.github.com/repos/$repo/releases/latest?_=$cacheBuster"
            val info = withContext(Dispatchers.IO) {
                val req = okhttp3.Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "QingFengBrowser/" + currentVersion())
                    .build()
                Http.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) {
                        _error.value = if (r.code == 404) L("仓库暂无发行版本") else "HTTP ${r.code}"
                        return@withContext null
                    }
                    val body = r.body?.string() ?: return@withContext null
                    val o = JSONObject(body)
                    val assets = o.optJSONArray("assets")
                    var apk: JSONObject? = null
                    if (assets != null) for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", true)) { apk = a; break }
                    }
                    if (apk == null) {
                        _error.value = L("最新发行版本中没有 APK 文件")
                        return@withContext null
                    }
                    val tag = o.optString("tag_name", "")
                    val assetName = apk.optString("name", "")
                    UpdateInfo(
                        tag = tag,
                        // 标题要显示干净的版本号，而不是 qingfeng-browser-1.0.4-release。
                        versionName = cleanVersionName(tag, assetName),
                        notes = o.optString("body", ""),
                        apkUrl = apk.optString("browser_download_url", ""),
                        sizeBytes = apk.optLong("size", 0L),
                        publishedAt = o.optString("published_at", ""),
                    )
                }
            }
            _latest.value = info
            if (info != null) {
                SettingsStore.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
                val newer = versionCodeOf(info.tag) > versionCodeOf(currentVersion())
                if (newer && info.tag != App.settings.value.ignoredUpdate) pendingPrompt.value = info
            }
            return info
        } catch (e: Exception) {
            _error.value = L("检查更新失败，请检查网络")
            return null
        } finally {
            _busy.value = false
        }
    }

    private val cacheBuster: String get() = System.currentTimeMillis().toString() + (0..999).random()

    private fun cleanVersionName(tag: String, asset: String): String {
        val fromTag = Regex("v?\\d+(?:\\.\\d+){1,3}", RegexOption.IGNORE_CASE).find(tag)?.value?.removePrefix("v")
        if (!fromTag.isNullOrBlank()) return fromTag
        val fromAsset = Regex("\\d+(?:\\.\\d+){1,3}").find(asset)?.value
        return fromAsset ?: tag.ifBlank { asset.removeSuffix(".apk") }
    }

    /** 把 GitHub Release Markdown 变成适合弹窗阅读的纯文本，避免把 ## / - 原样显示。 */
    fun plainNotes(md: String): String {
        if (md.isBlank()) return ""
        return md.lines().joinToString("\n") { line ->
            when {
                line.matches(Regex("^\\s*#{1,6}\\s+.*")) -> line.replaceFirst(Regex("^\\s*#{1,6}\\s+"), "")
                line.matches(Regex("^\\s*[-*+]\\s+.*")) -> "• " + line.replaceFirst(Regex("^\\s*[-*+]\\s+"), "")
                line.matches(Regex("^\\s*\\d+\\.\\s+.*")) -> line.trimStart()
                else -> line
            }
        }.replace(Regex("[`*_>]"), "").trim()
    }

    /** 是否有比当前更新的版本 */
    fun isNewer(info: UpdateInfo): Boolean = versionCodeOf(info.tag) > versionCodeOf(currentVersion())

    /** 后台下载更新包，完成后由下载通知直接安装。 */
    fun download(ctx: Context, info: UpdateInfo) {
        if (info.apkUrl.isBlank()) {
            com.qingfeng.browser.core.Toasts.show(L("下载地址无效"))
            return
        }
        com.qingfeng.browser.core.AppScope.launch {
            com.qingfeng.browser.core.Toasts.show(L("正在选择最快的下载线路…"))
            val candidates = downloadCandidates(info.apkUrl)
            val id = Downloads.submit(
                candidates.first(), Http.DESKTOP_UA, null, "application/vnd.android.package-archive",
                "https://github.com/${App.settings.value.updateRepo}", suggestedName = "qingfeng-${info.tag}.apk",
                skipConfirm = true, mirrors = candidates.drop(1),
            )
            if (id > 0) com.qingfeng.browser.core.Toasts.show(L("正在后台下载更新，完成后点击通知即可安装"))
            else com.qingfeng.browser.core.Toasts.show(L("无法开始下载"))
        }
    }

    /**
     * 国内网络优先选择可用的 GitHub 加速线路；海外用户直连快时保持直连。
     * 这里会并发探测几条线路，取第一个真正能返回数据的地址，避免用户手动点几次都失败。
     */
    private suspend fun downloadCandidates(direct: String): List<String> {
        if (!direct.contains("github.com/")) return listOf(direct)
        val country = Locale.getDefault().country.uppercase(Locale.ROOT)
        val chinese = country == "CN" || country == "HK" || country == "MO" || country == "TW"
        // 海外网络直连通常最快，不强行走镜像；国内并发探测，按可用线路延迟排序。
        if (!chinese) return listOf(direct)
        val candidates = listOf(
            direct,
            "https://ghproxy.net/$direct",
            "https://gh-proxy.com/$direct",
            "https://ghfast.top/$direct",
            "https://mirror.ghproxy.com/$direct",
        ).distinct()
        val results = withContext(Dispatchers.IO) {
            coroutineScope {
                candidates.map { url ->
                    async {
                        val started = System.currentTimeMillis()
                        val ok = try {
                            val req = okhttp3.Request.Builder().url(url)
                                .header("Range", "bytes=0-0")
                                .header("User-Agent", Http.DESKTOP_UA)
                                .build()
                            Http.client.newCall(req).execute().use { r -> r.isSuccessful || r.code == 206 }
                        } catch (_: Exception) { false }
                        Triple(url, ok, System.currentTimeMillis() - started)
                    }
                }.awaitAll()
            }
        }
        val ordered = results.filter { it.second }.sortedBy { it.third }.map { it.first }
        // 即使探测全部失败也把直连放第一位，下载阶段仍会继续尝试备用镜像。
        return if (ordered.isEmpty()) listOf(direct) else ordered
    }

    /** 应用启动 / 回到前台 / 前台轮询时的自动检查（每 10 分钟最多一次）。 */
    fun autoCheck() {
        val s = App.settings.value
        if (!s.autoCheckUpdate) return
        if (System.currentTimeMillis() - s.lastUpdateCheck < 10 * 60_000L) return
        com.qingfeng.browser.core.AppScope.launch { check(false) }
    }

    fun later(info: UpdateInfo) {
        SettingsStore.update { it.copy(ignoredUpdate = info.tag) }
        pendingPrompt.value = null
    }

    fun openReleasePage(info: UpdateInfo) {
        val repo = App.settings.value.updateRepo
        com.qingfeng.browser.browser.Tabs.openUrl("https://github.com/$repo/releases/tag/" + URLEncoder.encode(info.tag, "UTF-8"))
    }
}

private val handler = Handler(Looper.getMainLooper())
