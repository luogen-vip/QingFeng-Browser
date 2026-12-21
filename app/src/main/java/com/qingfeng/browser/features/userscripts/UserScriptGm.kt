package com.qingfeng.browser.features.userscripts

import android.webkit.CookieManager
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.Notifications
import com.qingfeng.browser.core.WebMessages
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.evalJs
import com.qingfeng.browser.core.hostOf
import com.qingfeng.browser.core.jsString
import com.qingfeng.browser.features.permissions.SitePermissions
import com.qingfeng.browser.ui.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.concurrent.thread

/** 用户脚本注入与 GM_* 桥接 */
object UserScriptGm {
    private data class Grant(val script: Long, val pageUrl: String, val at: Long)
    private val grants = java.util.concurrent.ConcurrentHashMap<String, Grant>()
    private val random = java.security.SecureRandom()

    /** 每次注入生成不可枚举的一次性令牌；页面主上下文只能看到自己闭包里的令牌。 */
    private fun newGrant(script: Long, pageUrl: String): String {
        if (grants.size > 4096) {
            val oldest = grants.entries.minByOrNull { it.value.at }?.key
            if (oldest != null) grants.remove(oldest)
        }
        val bytes = ByteArray(18).also { random.nextBytes(it) }
        val token = android.util.Base64.encodeToString(bytes, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        grants[token] = Grant(script, pageUrl, System.currentTimeMillis())
        return token
    }

    private fun grantFor(token: String?, pageUrl: String): Grant? {
        if (token.isNullOrBlank()) return null
        val g = grants[token] ?: return null
        val a = pageUrl.substringBefore('#')
        val b = g.pageUrl.substringBefore('#')
        return if (a == b) g else null
    }

    /**
     * GM API 垫片。每个脚本调用 __qfGm(id, key) 得到自己的一组函数。
     */
    val SHIM_JS = """
(function(){
  if(window.__qfGm) return;
  var pending={},seq=0,menu={},lseq=0;
  function parseHeaders(s){
    var o={};
    if(!s) return o;
    String(s).split(/\r?\n/).forEach(function(line){
      var i=line.indexOf(':');
      if(i>0){ var k=line.substring(0,i).trim(); var v=line.substring(i+1).trim();
        if(o[k]){ if(typeof o[k]==='string') o[k]=[o[k]]; o[k].push(v); } else o[k]=v; }
    });
    return o;
  }
  window.__qfGm=function(token){
    var TOKEN=String(token||'');
    function send(type,data){ try{ (window.QF&&window.QF.postMessage||function(){ })(JSON.stringify({type:type,data:data,token:TOKEN})); }catch(e){} }
    var P='__qfGM_'+token.substring(0,Math.min(8,token.length))+'_';
    var listeners=[];
    function raw(k){ try{ return localStorage.getItem(P+k); }catch(e){ return null; } }
    function put(k,v){ try{ localStorage.setItem(P+k,v); }catch(e){} }
    function del(k){ try{ localStorage.removeItem(P+k); }catch(e){} }
    function get(k,d){ var v=raw(k); if(v==null) return d; try{ return JSON.parse(v).v; }catch(e){ return d; } }
    function set(k,v){
      var old=get(k); var s;
      try{ s=JSON.stringify({v:v}); }catch(e){ return; }
      put(k,s);
      var ls=listeners;
      for(var i=0;i<ls.length;i++){ if(ls[i].k===k){ try{ ls[i].cb(k,old,v,false); }catch(e){} } }
    }
    function list(){ var out=[]; try{ for(var i=0;i<localStorage.length;i++){ var k=localStorage.key(i); if(k&&k.indexOf(P)===0) out.push(k.substring(P.length)); } }catch(e){} return out; }
    function valOrDef(k,d){ var v=get(k,undefined); return v===undefined?d:v; }
    var api={
      GM_setValue:set,
      GM_getValue:function(k,d){ return valOrDef(k,d); },
      GM_deleteValue:function(k){ del(k); },
      GM_listValues:list,
      GM_addStyle:function(css){ try{ var s=document.createElement('style'); s.textContent=String(css||''); (document.head||document.documentElement).appendChild(s); return s; }catch(e){ return null; } },
      GM_openInTab:function(url,opt){ send('gmOpen',{url:String(url||'')},id); return {closed:false,close:function(){}}; },
      GM_setClipboard:function(text){ send('gmClipboard',{text:String(text==null?'':text)},id); },
      GM_notification:function(text,title,image,onclick){
        var o=(text&&typeof text==='object')?text:{text:text,title:title,image:image,onclick:onclick};
        var p=send('gmNotify',{title:String(o.title||''),text:String(o.text||''),url:String(o.url||location.href)},id);
        if(o.onclick){ var id='n'+(++seq); pending[id]=o.onclick; }
      },
      GM_addValueChangeListener:function(k,cb){ var lid=++lseq; listeners.push({id:lid,k:String(k),cb:cb}); return lid; },
      GM_removeValueChangeListener:function(i){ for(var j=0;j<listeners.length;j++){ if(listeners[j].id===i){ listeners.splice(j,1); break; } } },
      GM_registerMenuCommand:function(name,cb){ menu[name]=cb; return name; },
      GM_unregisterMenuCommand:function(name){ delete menu[name]; },
      GM_xmlhttpRequest:function(d){
        d=d||{}; var rid=++seq;
        var headers={};
        try{ if(d.headers){ for(var h in d.headers){ if(String(h).toLowerCase()==='cookie') continue; headers[h]=String(d.headers[h]); } } }catch(e){}
        var body=null;
        if(typeof d.data==='string') body=d.data;
        else if(d.data&&typeof d.data==='object'){ try{ body=JSON.stringify(d.data); }catch(e){ body=null; } }
        var ctl={abort:function(){ delete pending[rid]; send('gmAbort',{id:rid},id); }};
        pending[rid]=d;
        send('gmRequest',{id:rid,url:String(d.url||''),method:String(d.method||'GET').toUpperCase(),headers:headers,body:body,timeout:(d.timeout||30000)},id);
        return ctl;
      }
    };
    return api;
  };
  window.__qfGmCallback=function(rid,s){
    var r; try{ r=(typeof s==='string')?JSON.parse(s):s; }catch(e){ r=null; }
    var d=pending[rid]; delete pending[rid];
    if(!d||!r) return;
    var res={
      status:r.status||0, statusText:r.statusText||'', responseText:r.responseText||'', response:r.responseText||'',
      responseHeaders:r.responseHeaders||'', responseHeadersObj:parseHeaders(r.responseHeaders), finalUrl:r.finalUrl||d.url||'',
      readyState:4, responseXML:null
    };
    Object.defineProperty(res,'responseHeadersParsed',{value:res.responseHeadersObj});
    try{
      if(r.error==='timeout'){ if(d.ontimeout) d.ontimeout(res); else if(d.onerror) d.onerror(res); return; }
      if(r.error){ if(d.onerror) d.onerror(res); return; }
      if(d.onload) d.onload(res); else if(d.onloadend) d.onloadend(res);
    }catch(e){ console.error('[用户脚本] xmlhttpRequest 回调出错',e); }
  };
})();
""".trimIndent()

    /** 为某个页面生成注入脚本（runAt = start | end） */
    fun injectionFor(url: String, runAt: String): String? {
        val list = Userscripts.scriptsFor(url).filter { it.runAt == runAt }
        if (list.isEmpty()) return null
        val sb = StringBuilder(SHIM_JS).append('\n')
        for (s in list) {
            val token = newGrant(s.id, url)
            sb.append("(function(){\n")
            sb.append("var GM=window.__qfGm(").append(jsString(token)).append(");\n")
            val names = listOf(
                "GM_setValue", "GM_getValue", "GM_deleteValue", "GM_listValues", "GM_addStyle", "GM_openInTab",
                "GM_setClipboard", "GM_notification", "GM_addValueChangeListener", "GM_removeValueChangeListener",
                "GM_registerMenuCommand", "GM_xmlhttpRequest",
            )
            for (g in names) sb.append("var ").append(g).append("=GM.").append(g).append(";\n")
            sb.append("var GM_info={script:{name:").append(jsString(s.name)).append(",namespace:").append(jsString(s.namespace))
                .append(",version:").append(jsString(s.version)).append(",description:").append(jsString(s.description))
                .append(",runAt:").append(jsString(if (s.runAt == "start") "document-start" else "document-end"))
                .append("},scriptHandler:'QingFeng Browser',version:'1.0'};\n")
            sb.append("var unsafeWindow=window;\ntry{\n")
            for (u in s.requires) {
                val code = Userscripts.requireCache[u]
                if (code != null) sb.append(code).append("\n;\n")
            }
            sb.append(Userscripts.body(s.source)).append('\n')
            sb.append("}catch(e){console.error('[用户脚本] ").append(escapeForJsString(s.name)).append(": '+e)}\n})();\n")
        }
        return sb.toString()
    }

    private fun escapeForJsString(s: String): String =
        s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ").replace("\r", " ")

    fun init() {
        Icons.extra["script_add"] = "M12 3v12m0-12l-4 4m4-4l4 4M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4"
        Icons.extra["code2"] = "M8 7l-5 5 5 5M16 7l5 5-5 5M13 4l-2 16"
        AppScope.launch {
            WebMessages.flow.collect { msg -> handle(msg) }
        }
    }

    private fun handle(msg: com.qingfeng.browser.core.WebMsg) {
        if (msg.incognito) return
        val grant = grantFor(msg.token, msg.url) ?: return
        if (!Userscripts.scriptAllowed(grant.script, msg.url)) return
        val allowed = msg.type in setOf("gmClipboard", "gmNotify", "gmOpen", "gmRequest", "gmAbort")
        if (!allowed) return
        val data = try {
            JSONObject(msg.data)
        } catch (_: Exception) {
            return
        }
        when (msg.type) {
            "gmClipboard" -> copyToClipboard(App.ctx, data.optString("text"))
            "gmNotify" -> notify(msg.tabId, msg.url, data.optString("title"), data.optString("text"), data.optString("url").ifBlank { msg.url })
            "gmOpen" -> {
                val url = data.optString("url")
                if (url.startsWith("http://") || url.startsWith("https://")) Tabs.openUrl(url, newTab = true)
            }
            "gmRequest" -> request(msg.tabId, data, grant.script, grant.pageUrl)
            "gmAbort" -> {
                val rid = data.optInt("id", -1)
                if (rid >= 0) active.remove(rid)?.cancel()
            }
        }
    }

    private fun notify(tabId: Int, pageUrl: String, title: String, text: String, url: String) {
        // 用户脚本不能绕过站点通知权限：站点没有明确允许通知时不弹。
        val host = hostOf(pageUrl)
        if (SitePermissions.get(host, SitePermissions.KIND_NOTIFICATIONS) != "allow") return
        val ctx = App.ctx
        val tap = if (url.startsWith("http")) Notifications.appIntent(ctx, "open", url, 2000 + (tabId % 1000)) else Notifications.appIntent(ctx)
        val n = Notifications.builder(ctx, Notifications.CH_WEB)
            .setContentTitle(title.ifBlank { L0("用户脚本通知") })
            .setContentText(text)
            .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .build()
        Notifications.notify(ctx, 3000 + (url.hashCode() and 0x3FF), n)
    }

    private fun L0(zh: String) = com.qingfeng.browser.core.L(zh)

    private val active = java.util.concurrent.ConcurrentHashMap<Int, okhttp3.Call>()

    private fun request(tabId: Int, d: JSONObject, scriptId: Long, pageUrl: String) {
        val rid = d.optInt("id", -1)
        val url = d.optString("url")
        if (rid < 0 || !(url.startsWith("http://") || url.startsWith("https://"))) return
        if (!Userscripts.connectAllowed(scriptId, url, pageUrl)) {
            val refused = JSONObject().put("error", "network").put("message", "目标域名未在 @connect 中授权")
            deliver(tabId, rid, refused)
            return
        }
        thread(name = "gm-request") {
            val result = JSONObject()
            try {
                val method = d.optString("method", "GET")
                val builder = Request.Builder().url(url).header("User-Agent", Http.ua())
                val headers = d.optJSONObject("headers")
                if (headers != null) for (k in headers.keys()) {
                    val lower = k.lowercase()
                    if (lower == "cookie" || lower == "host" || lower == "content-length") continue
                    builder.header(k, headers.optString(k))
                }
                // 跨域请求默认不带浏览器 Cookie，避免用户脚本读取已登录站点的私有数据。
                if (hostOf(url) == hostOf(pageUrl)) {
                    val cookie = CookieManager.getInstance().getCookie(url)
                    if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)
                }
                val body = if (d.isNull("body")) null else d.optString("body")
                val req = when (method) {
                    "GET" -> builder.get().build()
                    "HEAD" -> builder.head().build()
                    else -> builder.method(method, (body ?: "").toRequestBody(null)).build()
                }
                val timeout = d.optInt("timeout", 30000).coerceIn(1000, 120000)
                val client = Http.client.newBuilder().callTimeout(timeout.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS).build()
                val call = client.newCall(req)
                active[rid] = call
                try {
                    call.execute().use { resp ->
                        val finalUrl = resp.request.url.toString()
                        if (!Userscripts.connectAllowed(scriptId, finalUrl, pageUrl)) throw java.io.IOException("redirect not allowed")
                        // 不把响应 Set-Cookie 写回浏览器 CookieJar，防止脚本跨域污染登录态。
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        val text = String(if (bytes.size > 5_000_000) bytes.copyOf(5_000_000) else bytes, Charsets.UTF_8)
                        result.put("status", resp.code).put("statusText", resp.message)
                            .put("responseHeaders", resp.headers.joinToString("\r\n") { "${it.first}: ${it.second}" })
                            .put("finalUrl", finalUrl).put("responseText", text)
                    }
                } finally {
                    active.remove(rid)
                }
            } catch (e: Exception) {
                val msg = e.message ?: ""
                result.put("error", if (e is java.net.SocketTimeoutException) "timeout" else "network").put("message", msg)
            }
            deliver(tabId, rid, result)
        }
    }

    private fun deliver(tabId: Int, rid: Int, result: JSONObject) {
        AppScope.launch {
            withContext(Dispatchers.Main) {
                Tabs.withWebView(tabId) { w -> w.evalJs("window.__qfGmCallback && window.__qfGmCallback($rid, ${jsString(result.toString())})") }
            }
        }
    }

    /** 脚本编辑用的示例模板 */
    const val TEMPLATE = """// ==UserScript==
// @name         示例脚本
// @namespace    qingfeng
// @version      1.0
// @description  在页面上显示一行文字
// @match        https://example.com/*
// @grant        GM_addStyle
// @run-at       document-end
// ==/UserScript==
(function () {
  'use strict';
  GM_addStyle('body { outline: 2px solid #2f6bff; }');
})();
"""
}
