package com.qingfeng.browser.browser

import com.qingfeng.browser.core.L
import org.json.JSONObject

/** 网页元信息：标题、作者、发布时间、关键词、描述、分享图等。只读页面 DOM，不联网。 */
object PageMeta {
    data class Info(
        val title: String = "",
        val description: String = "",
        val keywords: String = "",
        val author: String = "",
        val published: String = "",
        val site: String = "",
        val canonical: String = "",
        val image: String = "",
        val charset: String = "",
        val url: String = "",
    ) {
        fun rows(): List<Pair<String, String>> = buildList {
            if (title.isNotBlank()) add(L("标题") to title)
            if (site.isNotBlank()) add(L("站点") to site)
            if (author.isNotBlank()) add(L("作者") to author)
            if (published.isNotBlank()) add(L("发布时间") to published)
            if (description.isNotBlank()) add(L("描述") to description)
            if (keywords.isNotBlank()) add(L("关键词") to keywords)
            if (canonical.isNotBlank()) add(L("规范链接") to canonical)
            if (image.isNotBlank()) add(L("分享图") to image)
            if (charset.isNotBlank()) add(L("编码") to charset)
            add(L("当前地址") to url)
        }
    }

    private val EXTRACT_JS = """
        (function(){
          function meta(k){
            var e=document.querySelector('meta[property="'+k+'"]')||document.querySelector('meta[name="'+k+'"]');
            return e?(e.content||'').trim():'';
          }
          function abs(u){
            try{return u?new URL(u,location.href).href:''}catch(e){return u||''}
          }
          var canonical=document.querySelector('link[rel="canonical"]');
          var charset=document.characterSet||'';
          return JSON.stringify({
            title:document.title||'',
            description:meta('description')||meta('og:description')||'',
            keywords:meta('keywords')||'',
            author:meta('author')||meta('article:author')||'',
            published:meta('article:published_time')||meta('publishdate')||meta('date')||'',
            site:meta('og:site_name')||'',
            canonical:canonical?(canonical.href||''):'',
            image:abs(meta('og:image')||meta('twitter:image')||''),
            charset:charset,
            url:location.href
          });
        })()
    """.trimIndent()

    suspend fun load(tabId: Int): Info? {
        val raw = Tabs.evalJs(tabId, EXTRACT_JS) ?: return null
        return try {
            var obj = try { JSONObject(raw) } catch (_: Exception) { null }
            if (obj == null) {
                val text = JSONObject("{\"v\":$raw}").optString("v")
                obj = JSONObject(text)
            }
            Info(
                title = obj.optString("title").trim(),
                description = obj.optString("description").trim(),
                keywords = obj.optString("keywords").trim(),
                author = obj.optString("author").trim(),
                published = obj.optString("published").trim(),
                site = obj.optString("site").trim(),
                canonical = obj.optString("canonical").trim(),
                image = obj.optString("image").trim(),
                charset = obj.optString("charset").trim(),
                url = obj.optString("url").trim(),
            )
        } catch (_: Exception) { null }
    }
}
