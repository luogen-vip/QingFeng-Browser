package com.qingfeng.browser.browser

import org.json.JSONArray
import org.json.JSONObject

/** 网页 WebSocket 检测与日志。只记录连接和消息，不改写消息内容。 */
object WebSocketMonitor {
    data class Entry(val type: String, val url: String, val data: String, val time: Long)

    fun js(block: Boolean): String = """
        (function(){
          window.__qfWsBlock=${if (block) "true" else "false"};
          if(window.__qfWsHook) return;
          var Native=window.WebSocket;
          if(!Native) return;
          window.__qfWsHook=1;
          window.__qfWsLogs=[];
          function add(type,url,data){
            try{
              var s=String(data==null?'':data);
              if(s.length>2000)s=s.slice(0,2000)+'…';
              window.__qfWsLogs.push({type:type,url:String(url||''),data:s,time:Date.now()});
              if(window.__qfWsLogs.length>60)window.__qfWsLogs.shift();
            }catch(e){}
          }
          function W(url,protocols){
            if(window.__qfWsBlock){ throw new Error('WebSocket blocked by QingFeng Browser'); }
            var ws=(protocols===undefined)?new Native(url):new Native(url,protocols);
            add('connect',url,'');
            try{
              ws.addEventListener('open',function(){add('open',url,'')});
              ws.addEventListener('message',function(e){add('message',url,typeof e.data==='string'?e.data:'[二进制数据]')});
              ws.addEventListener('close',function(e){add('close',url,'code='+e.code+' reason='+(e.reason||''))});
              ws.addEventListener('error',function(){add('error',url,'')});
            }catch(e){}
            return ws;
          }
          W.prototype=Native.prototype;
          W.CONNECTING=0;W.OPEN=1;W.CLOSING=2;W.CLOSED=3;
          try{window.WebSocket=W;}catch(e){}
        })()
    """.trimIndent()

    suspend fun logs(tabId: Int): List<Entry> {
        val raw = Tabs.evalJs(tabId, "JSON.stringify(window.__qfWsLogs||[])") ?: return emptyList()
        return parse(raw)
    }

    fun clear(tabId: Int) { Tabs.withWebView(tabId) { it.evaluateJavascript("window.__qfWsLogs=[]", null) } }

    private fun parse(raw: String): List<Entry> = try {
        var arr = try { JSONArray(raw) } catch (_: Exception) { null }
        if (arr == null) {
            val text = JSONObject("{\"v\":$raw}").optString("v")
            arr = JSONArray(text)
        }
        val out = ArrayList<Entry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += Entry(o.optString("type"), o.optString("url"), o.optString("data"), o.optLong("time"))
        }
        out
    } catch (_: Exception) { emptyList() }
}
