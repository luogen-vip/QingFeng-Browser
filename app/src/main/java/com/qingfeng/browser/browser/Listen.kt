package com.qingfeng.browser.browser

import android.graphics.BitmapFactory
import android.util.Base64
import android.webkit.CookieManager
import android.webkit.WebView
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.asImageBitmap
import com.qingfeng.browser.features.listen.ListenService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import okhttp3.Request
import org.json.JSONArray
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
    /** 播放页是否展示；返回键只把它收起，音频继续后台播放。 */
    val panelVisible = MutableStateFlow(false)
    /** 当前承载 <video> 的标签页，用于关闭/回收标签前停止收听。 */
    val hostTabId = MutableStateFlow(-1)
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
    data class QueueItem(val url: String, val title: String, val cover: String, val audio: Boolean, val duration: Double = 0.0)
    /** 页面上的视频队列；DOM 只暴露一个 <video> 时用页面资源/嗅探结果补齐。 */
    val items = MutableStateFlow<List<QueueItem>>(emptyList())
    val queueIndex = MutableStateFlow(0)
    /** 队列缩略图：url -> data:image/jpeg;base64；加载后 Compose 直接取用，列表不再只显示图标。 */
    val thumbs = mutableStateMapOf<String, String>()
    /** 队列缩略图已解码好的小图，Compose 直接绘制，避免打开收听模式时在主线程批量 base64 解码。 */
    val thumbImages = mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap>()

    private var webView: WebView? = null
    private var queueMode = false
    private var frameCapturedIndex = -1
    private var coverJob: Job? = null
    private val thumbSlots = Semaphore(3)
    private var lastCoverUrl = ""
    private var seekHoldUntil = 0L
    private var rateHoldUntil = 0L
    /** 用户点选过倍速后，轮询结果不能把选中态改回 1x。 */
    private var rateChosen = false
    private var oldGesture = true
    private val coverCache = HashMap<Int, String>()
    private var lastCaptureAt = 0L
    private var lastCaptionAt = 0L
    /** 连续读不到当前视频的次数；页面切换/视频被销毁后自动收起，避免按钮卡死。 */
    private var missCount = 0

    private const val SCRIPT = """(function(){
      if(window.__qfListen) return 'ok';
      var list=[];var cur=0;var wantPlay=true;var rate=1;
      function resolve(u){try{return new URL(u,location.href).href}catch(e){return u||''}}
      function all(){
        try{
          var a=Array.prototype.slice.call(document.querySelectorAll('video,audio'));
          return a.filter(function(v){
            try{
              var src=v.currentSrc||v.src||v.getAttribute('src')||v.__qfSrc||(v.querySelector('source')&&v.querySelector('source').src)||'';
              if(!src) return false;
              if(v.__qfDead) return false;
              if(v.error) return false;
              // 不再要求当前视口内有尺寸：视频列表里很多卡片是懒加载/在滚动容器中，
              // 只按可见矩形过滤会永远只得到正在播放的那一个。
              if(src.length<6) return false;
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
          // og:image 往往是站点广告/分享图，不是视频封面；宁可不显示，也不拿它冒充。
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
        var v=ensure();
        // 用户在网页里点了另一个视频时，让收听列表跟随真正在播放的那个，
        // 而不是一直显示旧视频的标题/封面。
        try{
          var active=-1;
          if(v&&!v.paused&&!v.__qfDead) active=cur;
          else{
            for(var i=0;i<list.length;i++){
              try{var x=list[i];if(x&&!x.paused&&x.currentTime>0.1&&!x.__qfDead){active=i;break}}catch(e){}
            }
          }
          if(active>=0&&active!==cur){cur=active;v=list[cur];wantPlay=true;}
        }catch(e){}
        return {ok:!!v,index:cur,count:list.length,current:v?(v.currentTime||0):0,
          duration:v?(isFinite(v.duration)?v.duration:0):0,paused:v?v.paused:true,
          rate:v?v.playbackRate:1,title:v?titleOf(v):(document.title||''),host:location.hostname||'',
          url:v?(v.__qfSrc||v.currentSrc||v.src||''):'',poster:v?posterOf(v):''};
      }
      function wake(v){
        try{
          if(v.__qfSrc){
            var t=Number(v.__qfTime)||0;
            v.src=v.__qfSrc;v.load();
            if(t>0){
              var restore=function(){try{v.currentTime=t}catch(e){};v.removeEventListener('loadedmetadata',restore);};
              v.addEventListener('loadedmetadata',restore);
            }
          }
          v.__qfDead=false;v.playbackRate=rate;
        }catch(e){}
      }
      function sleep(v){
        try{
          v.__qfTime=v.currentTime||0;
          if(!v.__qfSrc) v.__qfSrc=v.currentSrc||v.src||v.getAttribute('src')||'';
          v.pause();v.removeAttribute('src');v.load();
        }catch(e){}
      }
      function pauseOthers(keep){
        try{
          var vs=document.querySelectorAll('video,audio');
          for(var i=0;i<vs.length;i++){var x=vs[i];if(x!==keep){try{x.pause()}catch(e){}}}
        }catch(e){}
      }
      function play(v){
        try{
          pauseOthers(v);
          wantPlay=true;v.playbackRate=rate;v.muted=false;v.volume=1;
          // 收听模式自己发起的 play 不能被“用户点了网页视频”的事件误判。
          window.__qfListenInternalSource=v;
          setTimeout(function(){if(window.__qfListenInternalSource===v)window.__qfListenInternalSource=null;},1000);
          var p=v.play();if(p&&p.catch)p.catch(function(){});
        }catch(e){}
      }
      function ensure(){
        try{
          var v=list[cur];
          if(!v||!v.isConnected||v.__qfDead){list=all();if(!list.length)return null;cur=Math.max(0,Math.min(list.length-1,cur));v=list[cur];wake(v);}
          return v;
        }catch(e){return null;}
      }
      window.__qfListenStart=function(startAt){
        list=all();
        if(!list.length) return JSON.stringify({ok:false,count:0});
        var at=Number(startAt);
        if(startAt===undefined||at<0){
          at=0;
          try{
            for(var i=0;i<list.length;i++){if(!list[i].paused&&list[i].currentTime>0.1){at=i;break}}
          }catch(e){}
        }
        cur=Math.max(0,Math.min(list.length-1,at));
        rate=Number(window.__qfListenRate)||Number(list[cur].playbackRate)||1;
        window.__qfListenRate=rate;
        wantPlay=true;
        wake(list[cur]);play(list[cur]);
        return JSON.stringify(info());
      };
      window.__qfListenState=function(){return JSON.stringify(info());};
      // 只把当前页面真实存在的视频/音频交给原生建队列；不再让页面资源嗅探把广告图/广告视频混进来。
      window.__qfListenItems=function(){
        try{
          var v=ensure(); if(!v) return '[]';
          var out=[];
          for(var i=0;i<list.length;i++){
            var x=list[i]; if(!x||x.__qfDead) continue;
            var u=x.__qfSrc||x.currentSrc||x.src||'';
            if(!u){try{u=(x.querySelector('source')&&x.querySelector('source').src)||''}catch(e){}}
            if(!u) continue;
            out.push({url:u,title:titleOf(x),cover:posterOf(x),audio:(x.tagName==='AUDIO'),dur:(isFinite(x.duration)?x.duration:0)});
          }
          return JSON.stringify(out);
        }catch(e){return '[]'}
      };
      window.__qfListenReload=function(){
        var old=list[cur];
        var oldSrc=old?(old.currentSrc||old.src||old.__qfSrc||''):'';
        list=all();
        if(!list.length) return JSON.stringify({ok:false,count:0});
        var at=0;
        if(oldSrc){
          for(var i=0;i<list.length;i++){
            var su=list[i].currentSrc||list[i].src||list[i].__qfSrc||'';
            if(su===oldSrc){at=i;break}
          }
        }
        cur=Math.max(0,Math.min(list.length-1,at));
        var v=list[cur];
        // 重新读取必须真的回到开头，而不是从上次缓冲位置继续。
        try{v.__qfTime=0;v.currentTime=0;}catch(e){}
        wake(v);
        try{v.currentTime=0;}catch(e){}
        play(v);
        return JSON.stringify(info());
      };
      // 页面没有 <video>（视频在 iframe / Shadow DOM / 已被站点移除）时，
      // 用嗅探到的真实媒体地址建一个隐藏的 video/audio，让收听模式继续可用。
      window.__qfListenStartUrl=function(u,kind,title,cover){
        try{
          if(!u)return JSON.stringify({ok:false,count:0});
          // 切到下一首之前，页面上所有原生 <video>/<audio> 都要停，否则会和隐藏播放器双重出声。
          try{
            var old=document.querySelectorAll('video,audio');
            for(var oi=0;oi<old.length;oi++){try{old[oi].pause()}catch(e){}}
          }catch(e){}
          try{
            if(window.__qfListenHidden){
              window.__qfListenHidden.pause();window.__qfListenHidden.removeAttribute('src');
              window.__qfListenHidden.load();window.__qfListenHidden.remove();
            }
          }catch(e){}
          var a=document.createElement(kind==='audio'?'audio':'video');
          window.__qfListenHidden=a;
          a.src=u;a.preload='auto';a.playsInline=true;a.__qfSrc=u;
          a.setAttribute('data-title',title||'');
          a.setAttribute('data-cover',cover||'');
          a.style.cssText='position:fixed;left:-9999px;top:-9999px;width:1px;height:1px;opacity:0;pointer-events:none;';
          (document.body||document.documentElement).appendChild(a);
          list=[a];cur=0;wantPlay=true;rate=Number(window.__qfListenRate)||1;
          wake(a);play(a);
          return JSON.stringify(info());
        }catch(e){return JSON.stringify({ok:false,count:0})}
      };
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
        var v=ensure();if(!v)return JSON.stringify({ok:false});
        try{
          if(cmd==='toggle'){if(v.paused)play(v);else{v.pause();wantPlay=false;}}
          else if(cmd==='pause'){v.pause();wantPlay=false;}
          else if(cmd==='mute'){v.muted=!!Number(arg);}
          else if(cmd==='seek'){v.currentTime=Number(arg)||0;}
          else if(cmd==='rate'){rate=Number(arg)||1;window.__qfListenRate=rate;v.playbackRate=rate;}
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
      window.__qfListenResume=function(){
        var v=ensure();if(!v)return JSON.stringify({ok:false});
        if(wantPlay)play(v);else v.pause();
        return JSON.stringify(info());
      };
      function frameOf(v){
        try{
          var c=document.createElement('canvas');
          var w=Math.min(720,v.videoWidth||720);
          var h=Math.round(w*(v.videoHeight||w)/(v.videoWidth||w))||w;
          c.width=w;c.height=h;
          c.getContext('2d').drawImage(v,0,0,w,h);
          return c.toDataURL('image/jpeg',0.82);
        }catch(e){return '';}
      }
      window.__qfListenFrame=function(){var v=ensure();return v?frameOf(v):'';};
      // 用户主动点网页里的视频时，通知原生退出收听模式；自动播放/无用户手势不触发。
      var __qfLastGesture=0;
      ['pointerdown','touchstart','click'].forEach(function(t){
        document.addEventListener(t,function(){__qfLastGesture=Date.now();},true);
      });
      document.addEventListener('play',function(e){
        try{
          var t=e.target;
          if(!t||(t.tagName!=='VIDEO'&&t.tagName!=='AUDIO'))return;
          if(t===window.__qfListenHidden||t===window.__qfListenInternalSource)return;
          if(Date.now()-__qfLastGesture>1600)return;
          if(window.QF&&QF.postMessage)QF.postMessage(JSON.stringify({type:'listenVideoPlay'}));
        }catch(x){}
      },true);
      window.__qfListen=1;return 'ok';
    })()"""

    fun start(tab: Tab) {
        val wv = tab.page.webView
        if (wv == null) { Toasts.show(L("当前页面没有可播放的视频")); return }
        loading.value = true
        missCount = 0
        coverCache.clear()
        thumbs.clear()
        thumbImages.clear()
        lastCoverUrl = ""
        lastCaptureAt = 0L
        rateChosen = false
        items.value = emptyList()
        queueMode = false
        queueIndex.value = 0
        frameCapturedIndex = -1
        try {
            oldGesture = wv.settings.mediaPlaybackRequiresUserGesture
            wv.settings.mediaPlaybackRequiresUserGesture = false
        } catch (_: Exception) { }
        wv.evaluateJavascript(SCRIPT) {
            wv.evaluateJavascript("window.__qfListenStart&&window.__qfListenStart(-1)") { r ->
                val o = obj(r)
                if (o?.optBoolean("ok") == true) {
                    webView = wv
                    pageUrl.value = tab.page.url
                    hostTabId.value = tab.id
                    apply(o, force = true)
                    active.value = true
                    panelVisible.value = true
                    loading.value = false
                    refresh()
                    buildQueue(tab, wv, o)
                    ListenService.start(App.ctx)
                } else {
                    // DOM 里没有 video 不等于页面没有视频：很多站点把视频放在 iframe、
                    // Shadow DOM 或用脚本创建后立即移除。再用网络嗅探/页面资源地址兜底。
                    fallbackStart(tab, wv)
                }
            }
        }
    }

    /** 页面没有可枚举的 <video> 时，用嗅探到的直链在页面里建一个隐藏播放器。 */
    private fun fallbackStart(tab: Tab, wv: WebView) {
        AppScope.launch {
            val url = try {
                val res = PageResources.load(tab.id)
                (res?.videos?.firstOrNull()?.url
                    ?: res?.audios?.firstOrNull()?.url
                    ?: VideoSniffer.merge(emptyList(), tab.page)
                        .firstOrNull { it.kind == "video" || it.kind == "audio" || it.kind == "media" }?.url)
            } catch (_: Exception) { null }
            if (url.isNullOrBlank() || url.startsWith("blob:", true) || url.startsWith("data:", true)) {
                loading.value = false
                restoreGesture()
                Toasts.show(L("当前页面没有可直接播放的视频；视频可能受 DRM 加密或只有 blob 流"))
                return@launch
            }
            val kind = if (VideoSniffer.kindOf(url) == "audio") "audio" else "video"
            wv.evaluateJavascript("window.__qfListenStartUrl&&window.__qfListenStartUrl(" +
                com.qingfeng.browser.core.jsString(url) + "," +
                com.qingfeng.browser.core.jsString(kind) + "," +
                com.qingfeng.browser.core.jsString(tab.page.title) + "," +
                com.qingfeng.browser.core.jsString("") + ")") { r ->
                val o = obj(r)
                if (o?.optBoolean("ok") == true) {
                    webView = wv
                    pageUrl.value = tab.page.url
                    hostTabId.value = tab.id
                    apply(o, force = true)
                    active.value = true
                    panelVisible.value = true
                    loading.value = false
                    refresh()
                    buildQueue(tab, wv, o)
                    ListenService.start(App.ctx)
                    Toasts.show(L("已用嗅探到的视频地址开始收听"))
                } else {
                    loading.value = false
                    restoreGesture()
                    Toasts.show(L("嗅探到的地址无法直接播放；视频可能受 DRM 加密或需要页面脚本"))
                }
            }
        }
    }

    /** 用 DOM 队列 + 页面资源补齐视频队列；广告/0 时长资源不能混进“当音频听”。 */
    private fun buildQueue(tab: Tab, wv: WebView, primary: JSONObject) {
        AppScope.launch {
            val out = LinkedHashMap<String, QueueItem>()
            fun add(url: String, title: String, cover: String, audio: Boolean, duration: Double = 0.0) {
                val u = url.trim()
                if (u.isBlank() || u.startsWith("blob:", true) || u.startsWith("data:", true)) return
                if (!u.startsWith("http", true)) return
                if (VideoSniffer.kindOf(u) == "segment") return
                if (out.containsKey(u)) return
                out[u] = QueueItem(u, title.ifBlank { VideoSniffer.label(u) }, cover, audio, duration)
            }
            val direct = primary.optString("url")
            val domCount = primary.optInt("count", 0)
            if (domCount > 1) {
                // 页面自己暴露了多个 video：直接按 DOM 顺序建队列，标题/封面都跟 DOM 一致。
                val raw = evalAwait(wv, "window.__qfListenItems&&window.__qfListenItems()")
                val arr = parseArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = o.optString("url")
                    val dur = o.optDouble("dur", 0.0)
                    // 0:00、没有时长的通常是广告/占位视频；至少保留当前正在播放的那条。
                    if (dur > 0.4 || u == direct) {
                        add(u, o.optString("title"), o.optString("cover"), o.optBoolean("audio"), dur)
                    }
                }
                if (out.isEmpty()) add(direct, primary.optString("title"), primary.optString("poster"), false, primary.optDouble("duration", 0.0))
            } else {
                // 只有一块 <video>（视频列表/懒加载）时才用页面资源补齐，且不再信任 0 时长的资源。
                add(direct, primary.optString("title"), primary.optString("poster"), false, primary.optDouble("duration", 0.0))
                try {
                    val res = PageResources.load(tab.id)
                    res?.videos?.forEach { add(it.url, it.name.ifBlank { it.text }, it.cover, false) }
                    res?.audios?.forEach { add(it.url, it.name.ifBlank { it.text }, it.cover, true) }
                } catch (_: Exception) { }
                try {
                    VideoSniffer.merge(emptyList(), tab.page).forEach {
                        add(it.url, it.name, it.cover, it.kind == "audio")
                    }
                } catch (_: Exception) { }
            }
            val list = out.values.take(40)
            if (list.size <= 1) return@launch
            items.value = list
            queueMode = true
            val at = list.indexOfFirst { it.url == direct }.takeIf { it >= 0 } ?: 0
            queueIndex.value = at
            count.value = list.size
            title.value = list[at].title
            if (list[at].cover.isNotBlank() && cover.value == null) loadCover(list[at].cover)
            // 当前定位到的是 0:00 广告/占位视频时，自动切到第一个有时长的真实视频，
            // 不让用户一打开收听模式就听到“什么都播不了”的广告。
            val currentDur = primary.optDouble("duration", 0.0)
            val good = list.indexOfFirst { it.duration > 0.4 }
            if (currentDur <= 0.4 && good >= 0 && good != at) {
                selectQueue(good)
                return@launch
            }
            // 打开面板时只预热首屏，避免几十张封面同时请求把网页线程/带宽拖慢。
            list.take(12).forEach { loadThumb(it) }
        }
    }

    private fun parseArray(raw: String?): JSONArray {
        if (raw.isNullOrBlank() || raw == "null") return JSONArray()
        return try {
            val v = JSONTokener(raw).nextValue()
            when (v) {
                is JSONArray -> v
                is String -> JSONArray(v)
                else -> JSONArray()
            }
        } catch (_: Exception) { JSONArray() }
    }

    private suspend fun evalAwait(wv: WebView, js: String): String? =
        withContext(Dispatchers.Main) {
            suspendCoroutine<String?> { c ->
                try {
                    wv.evaluateJavascript(js) { r -> c.resume(r) }
                } catch (_: Exception) { c.resume(null) }
            }
        }

    fun selectQueue(i: Int) {
        val list = items.value
        val item = list.getOrNull(i) ?: return
        val wv = webView ?: return
        queueIndex.value = i
        index.value = i
        loading.value = true
        // 取消上一张封面的网络请求。否则用户点第二个时，第一个封面的晚到结果
        // 仍会写回 cover，就出现“先闪第一个封面，再显示第二个”的现象。
        coverJob?.cancel()
        coverJob = null
        lastCoverUrl = ""
        // 先把旧封面清掉；新封面的缓存/网络结果到了再显示，避免“先闪上一个视频封面”。
        cover.value = thumbs[item.url] ?: coverCache[i]
        if (item.cover.isNotBlank() && cover.value == null) loadCover(item.cover) else loadThumb(item)
        val kind = if (item.audio) "audio" else "video"
        wv.evaluateJavascript("window.__qfListenStartUrl&&window.__qfListenStartUrl(" +
            com.qingfeng.browser.core.jsString(item.url) + "," +
            com.qingfeng.browser.core.jsString(kind) + "," +
            com.qingfeng.browser.core.jsString(item.title) + "," +
            com.qingfeng.browser.core.jsString(item.cover) + ")") { r ->
            loading.value = false
            val o = obj(r)
            if (o == null || !o.optBoolean("ok")) {
                Toasts.show(L("这个视频地址无法直接播放，请回到原页面播放"))
                return@evaluateJavascript
            }
            title.value = item.title
            if (item.cover.isNotBlank()) loadCover(item.cover) else loadThumb(item)
            apply(o, force = true)
            count.value = list.size
            queueIndex.value = i
            index.value = i
        }
    }

    fun stop(pause: Boolean = true) {
        if (pause) eval("window.__qfListenCmd&&window.__qfListenCmd('pause')")
        eval("window.__qfListenCmd&&window.__qfListenCmd('mute',0)")
        restoreGesture()
        active.value = false
        panelVisible.value = false
        hostTabId.value = -1
        missCount = 0
        rateChosen = false
        cover.value = null
        caption.value = ""
        muted.value = false
        webView = null
        coverCache.clear()
        thumbs.clear()
        thumbImages.clear()
        items.value = emptyList()
        queueMode = false
        queueIndex.value = 0
        frameCapturedIndex = -1
        ListenService.stop(App.ctx)
    }

    /** 返回键/收起按钮：只退出播放页，网页视频继续播放。 */
    fun minimize() {
        panelVisible.value = false
    }

    /** 从常驻播放条或通知重新进入播放页。 */
    fun expand() {
        if (active.value) panelVisible.value = true
    }

    fun isHost(tabId: Int): Boolean = active.value && hostTabId.value == tabId

    /** 标签页即将销毁时调用，音源不存在了就停止，避免按钮对已 destroy 的 WebView 发命令。 */
    fun stopIfTab(tabId: Int) {
        if (isHost(tabId)) stop()
    }

    /** 分屏面板关闭时只结束使用该面板音源的收听，主面板视频不受影响。 */
    fun stopIfWebView(wv: WebView?) {
        if (active.value && wv != null && webView === wv) stop()
    }

    private fun eval(js: String) {
        try {
            webView?.evaluateJavascript(js, null)
        } catch (_: Exception) { }
    }

    private fun restoreGesture() {
        try { webView?.settings?.mediaPlaybackRequiresUserGesture = oldGesture } catch (_: Exception) { }
    }

    fun command(cmd: String, arg: Int = 0) {
        if (queueMode) {
            val list = items.value
            if (list.size > 1 && (cmd == "next" || cmd == "prev" || cmd == "select")) {
                val next = when (cmd) {
                    "next" -> (queueIndex.value + 1).mod(list.size)
                    "prev" -> (queueIndex.value - 1).mod(list.size)
                    else -> arg.coerceIn(0, list.size - 1)
                }
                selectQueue(next)
                return
            }
        }
        try {
            webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('$cmd',$arg)") { r ->
                val o = obj(r)
                if (o == null || !o.optBoolean("ok")) {
                    // 当前页面已经没有这块视频了，不能让播放条停在“播放中”假状态。
                    Toasts.show(L("视频已不在当前页面，收听已停止"))
                    stop()
                } else apply(o, force = true)
            }
        } catch (_: Exception) { }
    }

    fun seek(seconds: Float) {
        position.value = seconds.coerceAtLeast(0f)
        seekHoldUntil = System.currentTimeMillis() + 1800
        try {
            webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('seek',${seconds})") { r ->
                obj(r)?.let { apply(it) }
            }
        } catch (_: Exception) { }
    }

    fun setRate(value: Float) {
        rate.value = value
        rateChosen = true
        rateHoldUntil = System.currentTimeMillis() + 2200
        try {
            webView?.evaluateJavascript("window.__qfListenCmd&&window.__qfListenCmd('rate',${value})") { r ->
                obj(r)?.let { apply(it) }
            }
        } catch (_: Exception) { }
    }

    fun setMuted(on: Boolean) {
        muted.value = on
        eval("window.__qfListenCmd&&window.__qfListenCmd('mute',${if (on) 1 else 0})")
    }

    /** “重新读取”必须真的重建视频列表，而不是只读一遍旧状态。 */
    fun reload() {
        if (!active.value) return
        loading.value = true
        try {
            webView?.evaluateJavascript("window.__qfListenReload&&window.__qfListenReload()") { r ->
                loading.value = false
                val o = obj(r)
                if (o == null || !o.optBoolean("ok")) {
                    Toasts.show(L("当前页面没有可重新读取的视频，收听已停止"))
                    stop()
                } else {
                    missCount = 0
                    apply(o, force = true)
                    refresh()
                }
            }
        } catch (_: Exception) {
            loading.value = false
        }
    }

    fun refresh() {
        try {
            webView?.evaluateJavascript("window.__qfListenState&&window.__qfListenState()") { r ->
                val o = obj(r)
                if (o == null || !o.optBoolean("ok")) {
                    missCount++
                    // 允许一次页面刷新/切换的瞬时失败，连续读不到再自动停止。
                    if (missCount >= 3) {
                        Toasts.show(L("视频已不在当前页面，收听已停止"))
                        stop()
                    }
                } else {
                    missCount = 0
                    apply(o)
                }
            }
            val now = System.currentTimeMillis()
            if (now - lastCaptionAt >= 1800) {
                lastCaptionAt = now
                webView?.evaluateJavascript("window.__qfListenCaption&&window.__qfListenCaption()") { c ->
                    caption.value = str(c)
                }
            }
        } catch (_: Exception) { }
    }

    private fun apply(o: JSONObject, force: Boolean = false) {
        // 队列模式下标题/站点必须取当前队列项，不能再用网页隐藏播放器的 titleOf；
        // 否则广告视频会被页面上的另一个视频标题“顶替”，看起来标题和封面不是同一个。
        val qItem = if (queueMode && items.value.size > 1) items.value.getOrNull(queueIndex.value) else null
        title.value = qItem?.title?.ifBlank { o.optString("title") } ?: o.optString("title")
        host.value = o.optString("host")
        val now = System.currentTimeMillis()
        val oldIndex = index.value
        val newIndex = o.optInt("index", 0)
        // 队列模式下网页隐藏播放器每首都从 0 开始，它回报的 index 恒为 0；
        // 画面/进度必须以队列下标为准，否则切到第二首后会被旧 index 拉回去。
        val contentIndex = if (queueMode && items.value.size > 1) queueIndex.value else newIndex
        val switched = contentIndex != oldIndex
        if (force || switched) {
            position.value = o.optDouble("current", 0.0).toFloat()
            seekHoldUntil = 0
        } else if (now >= seekHoldUntil) {
            position.value = o.optDouble("current", 0.0).toFloat()
        }
        val newDuration = o.optDouble("duration", 0.0).toFloat()
        // 切歌/广告占位时网页会短暂报 duration=0；不要用它把正常的总时长清零，
        // 否则进度条范围变成 0..1，用户就“拖不动”了。
        if (newDuration > 0.1f) duration.value = newDuration
        paused.value = o.optBoolean("paused", true)
        if (!rateChosen && now >= rateHoldUntil) rate.value = o.optDouble("rate", 1.0).toFloat()
        index.value = contentIndex
        count.value = if (queueMode && items.value.size > 1) items.value.size else o.optInt("count", 0)
        ListenService.refresh()
        val p = o.optString("poster", "")
        // 只有真正换视频才重置封面；onAppResume/刷新时不能把当前封面换成第一首的缓存。
        if (switched) {
            lastCoverUrl = ""
            cover.value = if (queueMode) {
                items.value.getOrNull(contentIndex)?.let { thumbs[it.url] ?: coverCache[contentIndex] }
            } else coverCache[newIndex]
            if (cover.value == null) coverJob?.cancel()
        }
        val targetPoster = if (queueMode) items.value.getOrNull(contentIndex)?.cover.orEmpty() else p
        if (targetPoster.isNotBlank() && (targetPoster != lastCoverUrl || cover.value == null)) {
            loadCover(targetPoster)
        } else if (targetPoster.isBlank() && cover.value == null) {
            val item = if (queueMode) items.value.getOrNull(contentIndex) else null
            if (item != null) loadThumb(item)
            val cached = coverCache[contentIndex]
            if (cached != null) cover.value = cached else captureFrame()
        }
        // poster 有时是页面广告图/列表占位图，不是视频真实封面。
        // 视频真正播放起来后，用当前帧替换一次；跨域视频取帧失败时仍保留 poster。
        if (switched) frameCapturedIndex = -1
        val frameKey = contentIndex
        if (!paused.value && position.value > 0.8f && frameCapturedIndex != frameKey) {
            frameCapturedIndex = frameKey
            captureFrame()
        }
    }

    /** 封面优先用视频 poster/列表卡片图片；下载时带上页面 Cookie/Referer，避免 CDN 403。 */
    private fun loadCover(url: String) {
        if (url.isBlank()) return
        if (lastCoverUrl == url && coverJob?.isActive == true) return
        if (lastCoverUrl != url) coverJob?.cancel()
        lastCoverUrl = url
        if (url.startsWith("data:image")) {
            cover.value = url
            coverCache[index.value] = url
            return
        }
        coverJob = AppScope.launch {
            val data = fetchCover(url, 720)
            if (lastCoverUrl == url) {
                if (data != null) {
                    cover.value = data
                    coverCache[index.value] = data
                } else {
                    // 图片 URL 可能防盗链失败，退回视频当前帧，避免只剩默认音符。
                    captureFrame()
                }
            }
        }
    }

    private fun loadThumb(item: QueueItem) {
        val url = item.url
        if (item.cover.isBlank() || thumbImages[url] != null) return
        AppScope.launch {
            val result = thumbSlots.withPermit {
                withContext(Dispatchers.IO) {
                    val data = fetchCover(item.cover, 160) ?: return@withContext null
                    val image = try {
                        val bytes = Base64.decode(data.substringAfter("base64,"), Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    } catch (_: Exception) { null }
                    if (image == null) null else data to image
                }
            }
            if (result != null) {
                thumbs[url] = result.first
                thumbImages[url] = result.second
            }
        }
    }

    private suspend fun fetchCover(url: String, maxWidth: Int = 720): String? = withContext(Dispatchers.IO) {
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
                val bytes = Http.readLimited(resp.body, 8 * 1024 * 1024) ?: return@use null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
                val w = maxWidth.coerceAtLeast(48)
                val h = (bmp.height.toFloat() / bmp.width * w).toInt().coerceAtLeast(1)
                val scaled = android.graphics.Bitmap.createScaledBitmap(bmp, w, h, true)
                val out = ByteArrayOutputStream()
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                if (scaled !== bmp) bmp.recycle()
                scaled.recycle()
                "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        } catch (_: Exception) { null }
    }

    /** 网页里用户主动点了视频播放：自动退出收听模式，避免和网页视频双重出声。 */
    fun onExternalVideoPlay(tabId: Int) {
        if (!active.value) return
        // 不管用户在哪个标签页点视频，都要让出声道；旧逻辑只处理宿主标签页，
        // 在另一个标签页播放时会继续双重出声。
        stop()
    }

    /** 页面发生跳转/刷新：收听依赖当前页面的 video，离开后立即停止，避免后台残响。 */
    fun onNavigated(tabId: Int, url: String) {
        if (!isHost(tabId)) return
        if (pageUrl.value.isNotBlank() && url != pageUrl.value) stop()
    }

    /** 从其他 App 回到浏览器时调用：恢复网页媒体、重扫失效 <video> 并同步按钮状态。 */
    fun onAppResume() {
        if (!active.value) return
        webView?.evaluateJavascript("window.__qfListenResume&&window.__qfListenResume()") { r ->
            obj(r)?.let { apply(it, force = true) }
        }
        refresh()
    }

    private fun captureFrame() {
        val wv = webView ?: return
        val now = System.currentTimeMillis()
        if (now - lastCaptureAt < 900) return
        lastCaptureAt = now
        wv.evaluateJavascript("window.__qfListenFrame&&window.__qfListenFrame()") { r ->
            val data = str(r)
            if (data.startsWith("data:image")) {
                cover.value = data
                coverCache[if (queueMode) queueIndex.value else index.value] = data
                ListenService.refresh()
            }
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
