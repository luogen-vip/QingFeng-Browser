package com.qingfeng.browser.browser

import android.webkit.WebResourceRequest

/**
 * 网络层媒体嗅探。很多站点用 iframe、XHR、HLS/DASH 清单或没有扩展名的接口地址加载视频，
 * 只靠页面里的 <video> 标签会漏掉；这里在 WebView 每个资源请求上记录真正的媒体 URL，
 * 再由“视频/音频嗅探”菜单和页面脚本结果合并展示。
 *
 * 只记录地址、Referer 和粗分类，不读取响应体，不绕过 DRM，也不改页面行为。
 */
data class SniffedMedia(
    val url: String,
    val referer: String = "",
    val kind: String = "",
)

object MediaSniffer {
    private const val MAX_PER_PAGE = 120

    private val videoExt = listOf(
        ".mp4", ".m4v", ".webm", ".mov", ".mkv", ".flv", ".f4v", ".avi", ".wmv",
        ".ts", ".m2ts", ".m3u8", ".mpd", ".m4s", ".ism", ".ogv",
    )
    private val audioExt = listOf(
        ".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".oga", ".opus", ".wma", ".aiff", ".mid", ".midi",
    )

    /** 在 shouldInterceptRequest 中调用。主文档是媒体直链时也会记录，方便直接下载。 */
    fun capture(page: PageState, request: WebResourceRequest) {
        val url = request.url.toString()
        val headers = request.requestHeaders
        if (!isMedia(url, headers)) return
        val referer = header(headers, "Referer")
            ?: header(headers, "referer")
            ?: page.url
        add(page, SniffedMedia(url, referer, kindOf(url, headers)))
    }

    fun add(page: PageState, item: SniffedMedia) {
        if (item.url.isBlank()) return
        if (item.url.startsWith("blob:", true) || item.url.startsWith("data:", true)) return
        if (page.mediaUrls.any { it.url == item.url }) return
        if (page.mediaUrls.size >= MAX_PER_PAGE) page.mediaUrls.removeFirst()
        page.mediaUrls.addLast(item)
    }

    fun list(page: PageState): List<SniffedMedia> {
        val all = page.mediaUrls.toList()
        // HLS/DASH 页面会同时请求大量 .ts/.m4s 分片，分片本身不是可播放地址；
        // 已经拿到清单时把分片隐藏，列表只留下清单和独立视频，避免被几百个分片淹没。
        val hasPlaylist = all.any { it.kind == "hls" || it.kind == "dash" }
        val visible = if (hasPlaylist) all.filter { it.kind != "segment" } else all
        return visible.takeLast(MAX_PER_PAGE)
    }

    fun clear(page: PageState) {
        page.mediaUrls.clear()
    }

    fun isMedia(url: String, headers: Map<String, String> = emptyMap()): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        if (videoExt.any { path.endsWith(it) } || audioExt.any { path.endsWith(it) }) return true
        if (url.startsWith("data:video/", true) || url.startsWith("data:audio/", true)) return true
        // 没有扩展名的 CDN 接口地址：看请求声明的资源类型。
        val accept = header(headers, "Accept").orEmpty().lowercase()
        if (accept.startsWith("video/") || accept.startsWith("audio/")) return true
        val dest = header(headers, "Sec-Fetch-Dest").orEmpty().lowercase()
        if (dest == "video" || dest == "audio") return true
        // 少数站点把类型放在查询参数里，例如 ?mime=video%2Fmp4、?format=mp4。
        val query = url.substringAfter('?', "").lowercase()
        if (query.contains("mime=video") || query.contains("mime=audio") ||
            query.contains("format=m3u8") || query.contains("format=mp4") ||
            query.contains("type=video") || query.contains("type=audio")
        ) return true
        return false
    }

    fun kindOf(url: String, headers: Map<String, String> = emptyMap()): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") -> "hls"
            path.endsWith(".mpd") -> "dash"
            path.endsWith(".m4s") || path.endsWith(".ts") -> "segment"
            videoExt.any { path.endsWith(it) } -> "video"
            audioExt.any { path.endsWith(it) } -> "audio"
            header(headers, "Accept").orEmpty().startsWith("audio") -> "audio"
            else -> "media"
        }
    }

    private fun header(headers: Map<String, String>, name: String): String? {
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }
}
