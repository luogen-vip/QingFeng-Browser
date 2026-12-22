package com.qingfeng.browser.browser

import org.json.JSONArray

/** 页面视频地址嗅探：只读当前页面里 video/source 的地址，不碰 DRM 或 blob 内容。 */
object VideoSniffer {
    const val SCAN_JS = "try{(function(){var out=[];var seen={};" +
        "function add(u){if(!u)return;u=String(u);if(seen[u])return;seen[u]=1;out.push(u)}" +
        "var vs=Array.prototype.slice.call(document.querySelectorAll('video'));" +
        "vs.forEach(function(v){add(v.currentSrc||v.src);" +
        "var ss=v.querySelectorAll('source');for(var i=0;i<ss.length;i++)add(ss[i].src||ss[i].getAttribute('src'));});" +
        "return JSON.stringify(out.slice(0,20))}catch(e){return '[]'}})()"

    fun parse(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val value = org.json.JSONTokener(raw).nextValue()
            val arr = when (value) {
                is JSONArray -> value
                is String -> JSONArray(value)
                else -> return emptyList()
            }
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun label(url: String): String {
        return when {
            url.startsWith("blob:", true) -> "blob 流（仅可复制）"
            url.startsWith("data:", true) -> "data 内嵌资源"
            url.contains(".m3u8", true) -> "HLS 播放列表（m3u8）"
            url.contains(".mp4", true) -> "MP4 视频"
            else -> url.substringAfterLast('/').take(36).ifBlank { url.take(48) }
        }
    }
}
