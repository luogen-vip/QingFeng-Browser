package com.qingfeng.browser.browser

import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebView
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream

/**
 * “把网页视频当音频听”。
 *
 * 直接复用网页里的 &lt;video&gt;：保留原站登录态、广告拦截和播放权限。
 * 列表页会枚举所有可播放视频，上一曲/下一曲会暂停并释放上一个视频的缓冲。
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
    val caption = MutableStateFlow("")
    val muted = MutableStateFlow(false)

    private var webView: WebView? = null
    private var coverJob: Job? = null
    private var lastCoverUrl = ""
    private var seekHoldUntil = 0L
    private var rateHoldUntil = 0L
    private var oldGesture = true

    private const val SCRIPT = """(function(){
      if(window.__qfListen) return 'ok';
      var list=[];var cur=0;
      function resolve(u){try{return new URL(u,location.href).href}catch(e){return u||''}}
      function all(){
        try{
          var a=Array.prototype.slice.call(document.querySelectorAll('video'));
          return a.filter(function(v){
            try{
              var src=v.currentSrc||v.src||v.getAttribute('src')||v.__qfSrc||(v.querySelector('source')&&v.querySelector('source').src)||'';
              if(!src) return false;
              if(v.__qfDead) return false;
              if(v.error) return false;
              var r=v.getBoundingClientRect();
              if(r.width<36||r.height<20) return false;
              return true;
            }catch(e){return false;}
          });
        }catch(e){return [];}
      }
      function posterOf(v){
        try{
          var p=v.poster||v.getAttribute('data-poster')||v.getAttribute('data-cover')||'';
          if(p) return resolve(p);
          var p0=v.parentElement;
          for(var i=0;i<4&&p0;i++){
            var im=p0.querySelector('img');
            if(im&&(im.currentSrc||im.src)) return resolve(im.currentSrc||im.src);
            p0=p0.parentElement;
          }
          var m=document.querySelector('meta[property="og:image"],meta[name="twitter:image"]');
          if(m&&m.content) return resolve(m.content);
        }catch(e){}
        return '';
      }
      function titleOf(v){
        try{
          var t=v.getAttribute('data-title')||v.title||v.getAttribute('aria-label')||'';
          if(t&&t.length>1) return t;
          var p0=v.parentElement;
          for(var i=0;i<5&&p0;i++){
            var es=p0.querySelectorAll('h1,h2,h3,[class*="title"],[class*="Title"]');
            for(var j=0;j<es.length;j++){
              var x=(es[j].innerText||es[j].textContent||'').replace(/\s+/g,' ').trim();
              if(x&&x.length>1&&x.length<120) return x;
            }
            p0=p0.parentElement;
          }
          var first=(v.parentElement&&v.parentElement.innerText||'').split('\n')[0].trim();
          if(first&&first.length<120) return first;
        }catch(e){}
        return document.title||'';
      }
      function info(){
        var v=list[cur];
        return {ok:!!v,index:cur,count:list.length,current:v?(v.currentTime||0):0,
          duration:v?(isFinite(v.duration)?v.duration:0):0,paused:v?v.paused:true,
          rate:v?v.playbackRate:1,title:v?titleOf(v):(document.title||''),host:location.hostname||'',
          poster:v?posterOf(v):''};
      }
      function wake(v){
        try{
          if(v.__qfSrc){v.src=v.__qfSrc;v.load();}
          v.__qfDead=false;
        }catch(e){}
      }
      function sleep(v){
        try{
          if(!v.__qfSrc) v.__qfSrc=v.currentSrc||v.src||v.getAttribute('src')||'';
          v.pause();v.removeAttribute('src');v.load();
        }catch(e){}
      }
      function play(v){
        try{v.muted=false;v.volume=1;var p=v.play();if(p&&p.catch)p.catch(function(){});}catch(e){}
      }
      window.__qfListenStart=function(startAt){
        list=all();
        if(!list.length) return JSON.stringify({ok:false,count:0});
        cur=Math.max(0,Math.min(list.length-1,Number(startAt)||0));
        wake(list[cur]);play(list[cur]);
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
          if(cmd==='toggle'){if(v.paused)play(v);else v.pause();}
          else if(cmd==='pause'){v.pause();}
          else if(cmd==='mute'){v.muted=!!Number(arg);}
          else if(cmd==='seek'){v.currentTime=Number(arg)||0;}
          else if(cmd==='rate'){v.playbackRate=Number(arg)||1;}
          else if(cmd==='next'||cmd==='prev'){
            sleep(v);
            var n=list.length;
            cur=(cur+(cmd==='next'?1:n-1)+n)%n;
            v=list[cur];wake(v);play(v);
          }
          else if(cmd==='select'){
            sleep(v);cur=Number(arg)||0;v=list[cur];wake(v);play(v);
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
        try {
            oldGesture = wv.settings.mediaPlaybackRequiresUserGesture
            wv.settings.mediaPlaybackRequiresUserGesture = false
        } catch (_: Exception) { }
        wv.evaluateJavascript(SCRIPT) {
            wv.evaluateJavascript("window.__qfListenStart&&window.__qfListenStart(0)") { r ->
                val o = obj(r)
                if (o?.optBoolean("ok") == true) {
                    webView = wv
                    pageUrl.value = tab.page.url
                    apply(o, force = true)
                    active.value = true
                    loading.value = false
                    refresh()
                } else {
                    loading.value = false
                    restoreGesture()
                    Toasts.show(L("当前页面没有可播放的视频"))
                }
            }
        }
    }

    fun stop(pause: Boolean = true) {
        if (pause) webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('pause')", null)
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('mute',0)", null)
        restoreGesture()
        active.value = false
        cover.value = null
        caption.value = ""
        muted.value = false
        webView = null
    }

    private fun restoreGesture() {
        try { webView?.settings?.mediaPlaybackRequiresUserGesture = oldGesture } catch (_: Exception) { }
    }

    fun command(cmd: String, arg: Int = 0) {
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('$cmd',$arg)") { r ->
            obj(r)?.let { apply(it, force = true) }
        }
    }

    fun seek(seconds: Float) {
        position.value = seconds.coerceAtLeast(0f)
        seekHoldUntil = System.currentTimeMillis() + 1800
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('seek',${seconds})") { r ->
            obj(r)?.let { apply(it) }
        }
    }

    fun setRate(value: Float) {
        rate.value = value
        rateHoldUntil = System.currentTimeMillis() + 2200
        webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('rate',${value})") { r ->
            obj(r)?.let { apply(it) }
        }
    }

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

    private fun apply(o: JSONObject, force: Boolean = false) {
        title.value = o.optString("title")
        host.value = o.optString("host")
        val now = System.currentTimeMillis()
        val oldIndex = index.value
        val newIndex = o.optInt("index", 0)
        if (force || newIndex != oldIndex) {
            position.value = o.optDouble("current", 0.0).toFloat()
            seekHoldUntil = 0
        } else if (now >= seekHoldUntil) {
            position.value = o.optDouble("current", 0.0).toFloat()
        }
        duration.value = o.optDouble("duration", 0.0).toFloat()
        paused.value = o.optBoolean("paused", true)
        if (force || now >= rateHoldUntil) rate.value = o.optDouble("rate", 1.0).toFloat()
        index.value = newIndex
        count.value = o.optInt("count", 0)
        val p = o.optString("poster", "")
        if (p.isNotBlank() && p != lastCoverUrl) loadCover(p)
        if (p.isBlank()) { lastCoverUrl = ""; cover.value = null }
    }

    /** 封面优先用视频 poster/列表卡片图片；下载时带上页面 Cookie/Referer，避免 CDN 403。 */
    private fun loadCover(url: String) {
        lastCoverUrl = url
        coverJob?.cancel()
        if (url.startsWith("data:image")) {
            cover.value = url
            return
        }
        coverJob = AppScope.launch {
            val data = withContext(Dispatchers.IO) {
                try {
                    val referer = pageUrl.value
                    val builder = Request.Builder().url(url)
                        .header("User-Agent", Http.ua())
                        .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    if (referer.isNotBlank()) builder.header("Referer", referer)
                    try {
                        CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { builder.header("Cookie", it) }
                    } catch (_: Exception) { }
                    Http.client.newCall(builder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val bytes = resp.body?.bytes() ?: return@use null
                        if (bytes.size > 8 * 1024 * 1024) return@use null
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
                        val w = 720
                        val h = (bmp.height.toFloat() / bmp.width * w).toInt().coerceAtLeast(1)
                        val scaled = android.graphics.Bitmap.createScaledBitmap(bmp, w, h, true)
                        val out = ByteArrayOutputStream()
                        scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                        "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    }
                } catch (_: Exception) { null }
            }
            if (data != null && lastCoverUrl == url) cover.value = data
            else if (lastCoverUrl == url) cover.value = null
        }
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
