package com.qingfeng.browser.browser

import org.json.JSONArray

/** 一条嗅探结果：页面脚本找到的地址 + 网络层抓到的真实媒体请求。 */
data class MediaItem(
    val url: String,
    val referer: String = "",
    val kind: String = "",
    val name: String = "",
    val cover: String = "",
)

/**
 * 视频/音频地址嗅探。
 *
 * 页面脚本负责 video/audio/source、OG/Twitter 元信息、preload 链接和 performance 资源；
 * 网络层由 [MediaSniffer] 记录 iframe、XHR、HLS/DASH 清单等页面脚本看不到的请求。
 * 两边合并去重后再展示，尽量避免“普通网页视频也提示没有嗅探到”的情况。
 */
object VideoSniffer {
    /**
     * 页面内扫描：不只看 <video>，还看 audio、source、meta、preload、data-* 和 performance。
     * 对 blob 流只返回 blob 地址，不尝试读取内容；DRM 视频不绕过加密。
     */
    val SCAN_JS: String = """
(function(){
  try{
    var out=[],seen={};
    function norm(u){
      if(!u)return '';
      u=String(u).trim();
      if(!u)return '';
      if(u.indexOf('blob:')===0||u.indexOf('data:')===0)return u;
      try{return new URL(u,location.href).href}catch(e){return u}
    }
    function add(u){
      u=norm(u); if(!u||seen[u])return; seen[u]=1; out.push(u);
    }
    function mediaLike(u){
      if(!u)return false;
      u=String(u).toLowerCase();
      if(u.indexOf('blob:')===0)return true;
      return /\.(mp4|m4v|webm|mov|mkv|flv|f4v|avi|wmv|ts|m2ts|m3u8|mpd|m4s|ism|ogv|mp3|m4a|aac|flac|wav|ogg|oga|opus|wma|aiff|mid|midi)([?#]|$)/.test(u);
    }
    var all=Array.prototype.slice.call(document.querySelectorAll('video,audio'));
    all.forEach(function(v){
      add(v.currentSrc||v.src||'');
      var ss=v.querySelectorAll('source');
      for(var i=0;i<ss.length;i++)add(ss[i].src||ss[i].getAttribute('src')||'');
    });
    // OG / Twitter 里常见的视频、音频直链
    var metas=Array.prototype.slice.call(document.querySelectorAll('meta'));
    metas.forEach(function(m){
      var p=(m.getAttribute('property')||m.getAttribute('name')||'').toLowerCase();
      if(p==='og:video'||p==='og:video:url'||p==='og:video:secure_url'||p==='og:audio'||p==='og:audio:url'||p==='twitter:player:stream'||p==='twitter:player'){
        add(m.getAttribute('content')||'');
      }
    });
    // <link rel=preload as=video/audio>
    var links=Array.prototype.slice.call(document.querySelectorAll('link'));
    links.forEach(function(l){
      var rel=(l.getAttribute('rel')||'').toLowerCase();
      var as=(l.getAttribute('as')||'').toLowerCase();
      if(rel.indexOf('preload')>=0&&(as==='video'||as==='audio'||mediaLike(l.getAttribute('href')||'')))add(l.getAttribute('href')||'');
    });
    // data-video / data-src / data-url：只收看起来是媒体地址的值
    var nodes=Array.prototype.slice.call(document.querySelectorAll('[data-video],[data-src],[data-url],[data-media]'));
    nodes.forEach(function(n){
      ['data-video','data-src','data-url','data-media'].forEach(function(a){
        var u=n.getAttribute(a); if(mediaLike(u))add(u);
      });
    });
    // performance 资源：能覆盖已经播放过、但 DOM 里没有 video 标签的页面
    try{
      var entries=performance.getEntriesByType('resource')||[];
      entries.forEach(function(e){ if(mediaLike(e.name))add(e.name); });
    }catch(e){}
    // iframe 的地址本身不是媒体时不加；真正的 iframe 媒体请求由网络层记录。
    return JSON.stringify(out.slice(0,80));
  }catch(e){return '[]'}
})()
""".trimIndent()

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

    /**
     * 合并页面脚本结果和网络层结果。页面结果优先（带当前页 Referer），
     * 网络层结果补 iframe / HLS / 无扩展名接口地址。
     */
    fun merge(jsUrls: List<String>, page: PageState?): List<MediaItem> {
        val out = LinkedHashMap<String, MediaItem>()
        jsUrls.forEach { raw ->
            val url = raw.trim()
            if (url.isBlank() || out.containsKey(url)) return@forEach
            out[url] = MediaItem(url, page?.url.orEmpty(), kindOf(url))
        }
        page?.let { p ->
            MediaSniffer.list(p).forEach { m ->
                if (m.url.isBlank() || out.containsKey(m.url)) return@forEach
                out[m.url] = MediaItem(m.url, m.referer.ifBlank { p.url }, m.kind)
            }
        }
        return out.values.toList()
    }

    fun kindOf(url: String): String {
        val u = url.lowercase()
        return when {
            u.startsWith("blob:") -> "blob"
            u.startsWith("data:") -> "data"
            u.contains(".m3u8") -> "hls"
            u.contains(".mpd") -> "dash"
            u.contains(".m4s") || u.contains(".ts") -> "segment"
            u.contains(".mp3") || u.contains(".m4a") || u.contains(".aac") ||
                u.contains(".flac") || u.contains(".wav") || u.contains(".ogg") ||
                u.contains(".opus") || u.contains(".wma") -> "audio"
            u.contains(".mp4") || u.contains(".m4v") || u.contains(".webm") ||
                u.contains(".mov") || u.contains(".mkv") || u.contains(".flv") -> "video"
            else -> "media"
        }
    }

    fun label(url: String): String {
        return when {
            url.startsWith("blob:", true) -> "blob 流（仅可复制）"
            url.startsWith("data:", true) -> "data 内嵌资源"
            url.contains(".m3u8", true) -> "HLS 播放列表（m3u8）"
            url.contains(".mpd", true) -> "DASH 清单（mpd）"
            url.contains(".mp4", true) || url.contains(".m4v", true) -> "MP4 视频"
            url.contains(".webm", true) -> "WebM 视频"
            url.contains(".mp3", true) || url.contains(".m4a", true) || url.contains(".aac", true) -> "音频"
            else -> url.substringAfterLast('/').take(36).ifBlank { url.take(48) }
        }
    }

    fun label(item: MediaItem): String = label(item.url)
}
