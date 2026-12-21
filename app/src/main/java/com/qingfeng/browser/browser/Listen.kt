package com.qingfeng.browser.browser

import android.webkit.WebView
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.json.JSONTokener

/**
 * “把网页视频当音频听”。
 *
 * 不下载、不转码，直接复用网页里的 <video>：保留原站的登录态、广告拦截和播放权限。
 * 原生层只负责显示封面/标题/进度并调用页面内的小段 JS，因此对绝大多数 H5 播放器都有效。
 */
object Listen {
    val active = MutableStateFlow(false)
    val title = MutableStateFlow("")
    val host = MutableStateFlow("")
    val position = MutableStateFlow(0f)
    val duration = MutableStateFlow(0f)
    val paused = MutableStateFlow(true)
    val rate = MutableStateFlow(1f)
    val index = MutableStateFlow(0)
    val count = MutableStateFlow(0)
    val cover = MutableStateFlow<String?>(null)
    val loading = MutableStateFlow(false)
    val pageUrl = MutableStateFlow("")
    /** 当前视频字幕（原生 textTracks 优先，其次页面里的字幕 DOM） */
    val caption = MutableStateFlow("")
    val muted = MutableStateFlow(false)

    private var webView: WebView? = null

    private const val SCRIPT = """(function(){
      if(window.__qfListen) return 'ok';
      var list=[];var cur=0;
      function all(){try{return Array.prototype.slice.call(document.querySelectorAll('video')).filter(function(v){return (v.currentSrc||v.src||v.querySelector('source'))&&isFinite(v.duration)&&v.duration>0;});}catch(e){return [];}}
      function info(){var v=list[cur];return {ok:!!v,index:cur,count:list.length,current:v?(v.currentTime||0):0,duration:v?(v.duration||0):0,paused:v?v.paused:true,rate:v?v.playbackRate:1,title:document.title||'',host:location.hostname||''};}
      window.__qfListenStart=function(){
        list=all();
        if(!list.length) return JSON.stringify({ok:false,count:0});
        cur=0;var v=list[cur];
        try{v.muted=false;v.volume=1;var p=v.play();if(p&&p.catch)p.catch(function(){});}catch(e){}
        return JSON.stringify(info());
      };
      window.__qfListenState=function(){return JSON.stringify(info());};
      window.__qfListenCaption=function(){
        var v=list[cur];if(!v)return '';
        try{
          var ts=v.textTracks;
          if(ts){for(var i=0;i<ts.length;i++){var tr=ts[i];try{tr.mode='hidden';}catch(e){}
            var cues=tr.cues;
            if(cues){for(var j=0;j<cues.length;j++){var c=cues[j];if(v.currentTime>=c.startTime&&v.currentTime<=c.endTime){var t=(c.text||'').replace(/<[^>]+>/g,' ').replace(/\s+/g,' ').trim();if(t)return t;}}}
          }}
        }catch(e){}
        try{
          var sels=['.caption','.captions','.subtitle','.subtitles','[class*="caption"]','[class*="subtitle"]'];
          for(var k=0;k<sels.length;k++){var el=document.querySelector(sels[k]);if(!el)continue;var st=getComputedStyle(el);if(st.display==='none'||st.visibility==='hidden')continue;var tx=(el.innerText||'').replace(/\s+/g,' ').trim();if(tx)return tx;}
        }catch(e){}
        return '';
      };
      window.__qfListenCmd=function(cmd,arg){
        var v=list[cur];if(!v)return JSON.stringify({ok:false});
        try{
          if(cmd==='toggle'){if(v.paused){var p=v.play();if(p&&p.catch)p.catch(function(){});}else v.pause();}
          else if(cmd==='pause'){v.pause();}
          else if(cmd==='mute'){v.muted=!!Number(arg);}
          else if(cmd==='seek'){v.currentTime=Number(arg)||0;}
          else if(cmd==='rate'){v.playbackRate=Number(arg)||1;}
          else if(cmd==='next'||cmd==='prev'){
            try{v.pause();}catch(e){}
            var n=list.length;
            cur=(cur+(cmd==='next'?1:n-1)+n)%n;
            v=list[cur];try{var p=v.play();if(p&&p.catch)p.catch(function(){});}catch(e){}
          }
          else if(cmd==='cover'){
            try{var c=document.createElement('canvas');c.width=360;c.height=200;c.getContext('2d').drawImage(v,0,0,360,200);return c.toDataURL('image/jpeg',0.72);}catch(e){return '';}
          }
        }catch(e){}
        return JSON.stringify(info());
      };
      window.__qfListen=1;return 'ok';
    })()"""

    fun start(tab: Tab) {
        val wv = tab.page.webView
        if (wv == null) { Toasts.show(L("当前页面没有可播放的视频")); return }
        loading.value = true
        wv.evaluateJavascript(SCRIPT) {
            wv.evaluateJavascript("window.__qfListenStart&&window.__qfListenStart()") { r ->
                val o = obj(r)
                if (o?.optBoolean("ok") == true) {
                    webView = wv
                    pageUrl.value = tab.page.url
                    apply(o)
                    active.value = true
                    loading.value = false
                    refresh()
                    captureCover()
                } else {
                    loading.value = false
                    Toasts.show(L("当前页面没有可播放的视频"))
                }
            }
        }
    }

    fun stop(pause: Boolean = true) {
        if (pause) webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('pause')", null)
        // 退出收听模式后恢复网页视频声音，避免下次直接播放时还是静音。
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('mute',0)", null)
        active.value = false
        cover.value = null
        caption.value = ""
        muted.value = false
        webView = null
    }

    fun command(cmd: String) {
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('$cmd')") { r ->
            obj(r)?.let { apply(it) }
            if (cmd == "next" || cmd == "prev") captureCover()
        }
    }

    private fun captureCover() {
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('cover')") { c ->
            val s = str(c)
            cover.value = if (s.startsWith("data:image")) s else null
        }
    }

    fun seek(seconds: Float) {
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('seek',${seconds})") { r -> obj(r)?.let { apply(it) } }
    }

    fun setRate(value: Float) {
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('rate',${value})") { r -> obj(r)?.let { apply(it) } }
        rate.value = value
    }

    /** 静音网页视频，只保留字幕朗读的声音。 */
    fun setMuted(on: Boolean) {
        muted.value = on
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('mute',${if (on) 1 else 0})", null)
    }

    fun refresh() {
        webView?.evaluateJavascript("window.__qfListenState&&window.__qfListenState()") { r ->
            obj(r)?.let { if (it.optBoolean("ok")) apply(it) }
        }
        webView?.evaluateJavascript("window.__qfListenCaption&&window.__qfListenCaption()") { c ->
            caption.value = str(c)
        }
    }

    private fun apply(o: JSONObject) {
        title.value = o.optString("title")
        host.value = o.optString("host")
        position.value = o.optDouble("current", 0.0).toFloat()
        duration.value = o.optDouble("duration", 0.0).toFloat()
        paused.value = o.optBoolean("paused", true)
        rate.value = o.optDouble("rate", 1.0).toFloat()
        index.value = o.optInt("index", 0)
        count.value = o.optInt("count", 0)
    }

    private fun str(result: String?): String {
        if (result.isNullOrBlank() || result == "null") return ""
        return try {
            (JSONTokener(result).nextValue() as? String) ?: ""
        } catch (_: Exception) { "" }
    }

    private fun obj(result: String?): JSONObject? {
        if (result.isNullOrBlank() || result == "null") return null
        return try {
            val v = JSONTokener(result).nextValue()
            when (v) {
                is JSONObject -> v
                is String -> JSONObject(v)
                else -> null
            }
        } catch (_: Exception) { null }
    }
}
