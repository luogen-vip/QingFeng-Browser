package com.qingfeng.browser.browser

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import com.qingfeng.browser.core.L

/**
 * 页面资源提取：只读取当前页面 DOM 里的图片、链接、视频、音频和正文文字，
 * 不联网、不执行页面脚本之外的任何操作。
 */
object PageResources {
    data class Item(
        val url: String,
        val text: String = "",
        val extra: String = "",
        /** 便于列表显示的文件名/标题；没有时 UI 用 [text] 或短地址兜底。 */
        val name: String = "",
        /** 图片自身或视频/音频海报；没有时显示默认图标，不伪造封面。 */
        val cover: String = "",
    )

    data class Data(
        val title: String = "",
        val url: String = "",
        val text: String = "",
        val images: List<Item> = emptyList(),
        val links: List<Item> = emptyList(),
        val videos: List<Item> = emptyList(),
        val audios: List<Item> = emptyList(),
    )

    val SCAN_JS: String = """
        (function(){
          try{
            var base=location.href;
            function abs(u){try{return u?new URL(String(u),base).href:''}catch(e){return String(u||'')}}
            function clean(s){return String(s||'').replace(/\s+/g,' ').trim()}
            function fileName(u){
              try{
                var p=new URL(u,base);
                var n=decodeURIComponent((p.pathname.split('/').filter(Boolean).pop()||''));
                return n.length>90?n.slice(0,90):n;
              }catch(e){return ''}
            }
            function nameOf(u,fallback){
              var f=clean(fallback||'');
              if(f&&f.length<120)return f;
              var n=fileName(u);
              if(n)return n;
              try{return new URL(u,base).hostname}catch(e){return ''}
            }
            function push(out,seen,item){
              if(!item.url||seen[item.url])return;
              seen[item.url]=1;out.push(item);
            }
            function dims(w,h){return (w||0)+'×'+(h||0)}
            function contextOf(el){
              try{
                var q=el;
                for(var i=0;i<5&&q;i++){
                  var h=q.querySelector&&q.querySelector('h1,h2,h3,h4,.title,[class*="title"]');
                  if(h){var t=clean(h.innerText||h.textContent||'');if(t&&t.length<160)return t}
                  var t2=clean(q.innerText||'');
                  if(t2&&t2.length<160)return t2;
                  q=q.parentElement;
                }
              }catch(e){}
              return '';
            }
            function coverOf(el){
              try{
                var p=el.poster||el.getAttribute('data-poster')||el.getAttribute('data-cover')||'';
                if(p)return abs(p);
                var q=el.parentElement;
                for(var i=0;i<4&&q;i++){
                  var im=q.querySelector('img');
                  if(im&&(im.currentSrc||im.src))return abs(im.currentSrc||im.src);
                  q=q.parentElement;
                }
                var m=document.querySelector('meta[property="og:image"],meta[name="twitter:image"]');
                if(m&&m.content)return abs(m.content);
              }catch(e){}
              return '';
            }
            function srcFrom(el){
              return el.getAttribute('data-src')||el.getAttribute('data-original')||
                el.getAttribute('data-lazy-src')||el.currentSrc||el.src||el.getAttribute('src')||'';
            }
            // 开放 Shadow DOM 里的图片/视频也要扫；跨域 iframe 无法读取，交给网络嗅探。
            function deepAll(selector){
              var out=[];
              function walk(root){
                try{
                  Array.prototype.forEach.call(root.querySelectorAll(selector),function(e){out.push(e)});
                  Array.prototype.forEach.call(root.querySelectorAll('*'),function(e){
                    if(e.shadowRoot)walk(e.shadowRoot);
                  });
                }catch(e){}
              }
              walk(document);
              return out;
            }
            var images=[],links=[],videos=[],audios=[];
            var seenI={},seenL={},seenV={},seenA={};
            function addImage(u,alt,w,h){
              u=abs(u);if(!u)return;
              push(images,seenI,{url:u,text:clean(alt||''),name:nameOf(u,alt),
                extra:dims(w,h),cover:u});
            }
            Array.prototype.forEach.call(deepAll('img'),function(im){
              addImage(srcFrom(im),im.alt||im.title||'',im.naturalWidth||im.width,im.naturalHeight||im.height);
              var ss=im.getAttribute('srcset')||im.getAttribute('data-srcset')||'';
              if(ss){
                var parts=ss.split(',');
                for(var p=0;p<Math.min(2,parts.length);p++){
                  var u=parts[p].trim().split(/\s+/)[0];
                  if(u)addImage(u,im.alt||im.title||'',im.width,im.height);
                }
              }
            });
            // <picture><source srcset> 的图不在 document.images 里，单独补。
            Array.prototype.forEach.call(deepAll('picture source'),function(s){
              var ss=s.getAttribute('srcset')||'';
              ss.split(',').slice(0,2).forEach(function(part){
                var u=part.trim().split(/\s+/)[0];if(u)addImage(u,'',0,0);
              });
            });
            Array.prototype.forEach.call(deepAll('[style*="background-image"]'),function(el){
              var m=(el.getAttribute('style')||'').match(/url\(['"]?([^'")]+)['"]?\)/i);
              if(m&&m[1])addImage(m[1],el.getAttribute('aria-label')||'',el.clientWidth,el.clientHeight);
            });
            Array.prototype.forEach.call(deepAll('a[href]'),function(a){
              var u=abs(a.getAttribute('href'));
              if(!u||/^(javascript|tel|sms|mailto|data):/i.test(u))return;
              if(u.length>4096)return;
              push(links,seenL,{url:u,text:clean(a.innerText||a.title||'').slice(0,200),
                name:nameOf(u,clean(a.innerText||a.title||'')),cover:''});
            });
            function media(sel,nodeSel,out,seen,kind){
              Array.prototype.forEach.call(deepAll(sel),function(m){
                var u=srcFrom(m);
                var title=clean(m.title||m.getAttribute('aria-label')||m.getAttribute('data-title')||contextOf(m)||'');
                if(u)push(out,seen,{url:abs(u),text:title,name:nameOf(u,title),
                  extra:kind,cover:coverOf(m)});
                Array.prototype.forEach.call(m.querySelectorAll(nodeSel),function(s){
                  var su=s.src||s.getAttribute('src')||s.getAttribute('data-src')||'';
                  if(su)push(out,seen,{url:abs(su),text:title,name:nameOf(su,title),
                    extra:kind,cover:coverOf(m)});
                });
              });
            }
            media('video','source',videos,seenV,'视频');
            media('audio','source',audios,seenA,'音频');
            // 已经加载过的网络资源：能补齐 CSS 背景、懒加载后插入的图片、
            // 以及没有 <video> 标签但用 fetch/XHR 拉取的媒体直链。
            try{
              var es=performance.getEntriesByType('resource')||[];
              for(var i=0;i<es.length;i++){
                var e=es[i],n=e.name||'',it=e.initiatorType||'';
                if(!n||!/^http/i.test(n))continue;
                if(it==='img'||/^image\//i.test(e.contentType||'')||/\.(png|jpg|jpeg|webp|gif|avif|svg|ico)(\?|#|$)/i.test(n)){
                  addImage(n,'',e.width||0,e.height||0);
                }else if(it==='video'||/^video\//i.test(e.contentType||'')){
                  push(videos,seenV,{url:n,text:'',name:nameOf(n,''),extra:'视频',cover:''});
                }else if(it==='audio'||/^audio\//i.test(e.contentType||'')){
                  push(audios,seenA,{url:n,text:'',name:nameOf(n,''),extra:'音频',cover:''});
                }
              }
            }catch(e){}
            var text='';
            try{text=(document.body?document.body.innerText:'').slice(0,200000);}catch(e){}
            return JSON.stringify({
              title:document.title||'',
              url:base,
              text:text,
              images:images.slice(0,800),
              links:links.slice(0,800),
              videos:videos.slice(0,200),
              audios:audios.slice(0,200)
            });
          }catch(e){return '{"title":"","url":"","text":"","images":[],"links":[],"videos":[],"audios":[]}'}
        })()
    """.trimIndent()

    suspend fun load(tabId: Int): Data? = parse(Tabs.evalJs(tabId, SCAN_JS))

    fun parse(raw: String?): Data? {
        val obj = objectOf(raw) ?: return null
        return try {
            Data(
                title = obj.optString("title").trim(),
                url = obj.optString("url").trim(),
                text = obj.optString("text"),
                images = items(obj.optJSONArray("images")),
                links = items(obj.optJSONArray("links")),
                videos = items(obj.optJSONArray("videos")),
                audios = items(obj.optJSONArray("audios")),
            )
        } catch (_: Exception) { null }
    }

    private fun objectOf(raw: String?): JSONObject? {
        if (raw.isNullOrBlank()) return null
        return try {
            when (val value = JSONTokener(raw).nextValue()) {
                is JSONObject -> value
                is String -> JSONObject(value)
                else -> null
            }
        } catch (_: Exception) { null }
    }

    private fun items(arr: JSONArray?): List<Item> {
        if (arr == null) return emptyList()
        val out = ArrayList<Item>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isBlank()) continue
            out += Item(
                url,
                o.optString("text").trim(),
                o.optString("extra").trim(),
                o.optString("name").trim().ifBlank { o.optString("text").trim() },
                o.optString("cover").trim(),
            )
        }
        return out
    }

    fun shortUrl(url: String): String {
        return try {
            val host = android.net.Uri.parse(url).host.orEmpty()
            if (host.isNotBlank()) host else url.take(60)
        } catch (_: Exception) { url.take(60) }
    }

    fun downloadable(url: String): Boolean =
        url.startsWith("http://", true) || url.startsWith("https://", true)

    fun mediaLabel(item: Item): String {
        val u = item.url
        return when {
            u.startsWith("blob:", true) -> L("blob 流（仅可复制）")
            u.startsWith("data:", true) -> L("data 内嵌资源")
            u.contains(".m3u8", true) -> L("HLS 播放列表")
            u.contains(".mp4", true) -> "MP4"
            u.contains(".webm", true) -> "WebM"
            u.contains(".mp3", true) -> "MP3"
            u.contains(".m4a", true) -> "M4A"
            else -> (item.extra.ifBlank { L("媒体文件") }) + " · " + shortUrl(u)
        }
    }
}
