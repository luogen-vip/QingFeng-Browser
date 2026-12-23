package com.qingfeng.browser.browser

import org.json.JSONObject

/**
 * 网页视频控制。
 *
 * WebView 的原生全屏 custom view 只是把 <video> 挪到一个新容器，
 * 原生播放条会自己隐藏，返回/画中画按钮也没法由壳统一控制。
 * 这里用页面里的“正在播放/可见面积最大的 video”作为目标，
 * 通过 evaluateJavascript 做播放、暂停、进度、音量、倍速与地址嗅探。
 */
data class VideoState(
    val hasVideo: Boolean = false,
    val paused: Boolean = true,
    val time: Double = 0.0,
    val duration: Double = 0.0,
    val volume: Double = 1.0,
    val muted: Boolean = false,
    val rate: Float = 1f,
) {
    val progress: Float
        get() = if (duration > 0) (time / duration).toFloat().coerceIn(0f, 1f) else 0f
}

object VideoControls {

    /**
     * 优先取系统全屏元素；否则先找正在播放的视频，再按可见面积从大到小找。
     * 这样页面角落的广告视频不会抢走全屏控制条。
     */
    private val FIND = """
(function(){
  try{
    var fs=document.fullscreenElement;
    if(fs&&fs.tagName==='VIDEO')return fs;
    var vs=Array.prototype.slice.call(document.querySelectorAll('video'));
    if(!vs.length)return null;
    var best=null,bs=-1;
    for(var i=0;i<vs.length;i++){
      var v=vs[i];
      var r=(v.getBoundingClientRect?v.getBoundingClientRect():{width:0,height:0});
      var area=(r.width||0)*(r.height||0);
      if(!v.paused&&!v.ended&&v.readyState>0&&area>=bs){best=v;bs=area}
    }
    if(best)return best;
    for(var j=0;j<vs.length;j++){
      var w=vs[j];
      var rr=(w.getBoundingClientRect?w.getBoundingClientRect():{width:0,height:0});
      var ar=(rr.width||0)*(rr.height||0);
      if(w.readyState>0&&ar>=bs){best=w;bs=ar}
    }
    return best||vs[0]||null;
  }catch(e){return null}
})()
""".trimIndent()

    fun query(): String = "(function(){try{var v=$FIND;if(!v)return '{\"has\":false}';" +
        "return JSON.stringify({has:true,paused:!!v.paused,time:v.currentTime||0," +
        "duration:isFinite(v.duration)?v.duration:0,volume:v.volume,muted:!!v.muted,rate:v.playbackRate||1})" +
        "}catch(e){return '{\"has\":false}'}})()"

    /** 全屏时关掉网页自带控制条，避免和青枫的控制层叠成两层进度条/两个暂停键。 */
    fun setControls(on: Boolean): String =
        action("try{v.controls=${if (on) "true" else "false"}}catch(e){}")

    fun playPause(): String = action("if(v.paused){var p=v.play();if(p&&p.catch)p.catch(function(){})}else{v.pause()}")

    fun seek(ratio: Float): String =
        action("try{v.currentTime=Math.max(0,Math.min(1,$ratio))*(isFinite(v.duration)?v.duration:0)}catch(e){}")

    fun setRate(rate: Float): String = action("try{v.playbackRate=$rate}catch(e){}")

    /**
     * 取消静音时如果音量被拖到 0，系统会保持无声，用户就会看到“已经取消静音但没声音”。
     * 这里在取消静音的同时把 0 音量恢复为 1，保证按钮状态和实际声音一致。
     */
    fun setMuted(muted: Boolean): String {
        val m = if (muted) "true" else "false"
        return action("try{v.muted=$m;if(!v.muted&&v.volume===0)v.volume=1}catch(e){}")
    }

    fun setVolume(volume: Float): String =
        action("try{v.volume=Math.max(0,Math.min(1,$volume));if(v.volume>0)v.muted=false}catch(e){}")

    fun url(): String = "(function(){try{var v=$FIND;if(!v)return '';var u=v.currentSrc||v.src||'';" +
        "if(!u){var s=v.querySelector('source');if(s)u=s.src||s.getAttribute('src')||''}" +
        "return u||''}catch(e){return ''}})()"

    fun parse(raw: String?): VideoState {
        if (raw.isNullOrBlank() || raw == "null") return VideoState()
        return try {
            val text = org.json.JSONTokener(raw).nextValue()
            val o = if (text is String) JSONObject(text) else (text as? JSONObject ?: return VideoState())
            if (!o.optBoolean("has")) return VideoState()
            VideoState(
                hasVideo = true,
                paused = o.optBoolean("paused", true),
                time = o.optDouble("time", 0.0),
                duration = o.optDouble("duration", 0.0),
                volume = o.optDouble("volume", 1.0),
                muted = o.optBoolean("muted", false),
                rate = o.optDouble("rate", 1.0).toFloat(),
            )
        } catch (_: Exception) {
            VideoState()
        }
    }

    private fun action(body: String): String =
        "(function(){try{var v=$FIND;if(!v)return false;$body;return true}catch(e){return false}})()"

    /** 页面里注入：把正在播放的视频状态告诉原生层，用来保持屏幕常亮。 */
    const val KEEP_SCREEN_JS = "try{(function(){if(window.__qfVideoKeep)return;window.__qfVideoKeep=1;" +
        "function upd(){try{var vs=Array.prototype.slice.call(document.querySelectorAll('video'));" +
        "var playing=vs.some(function(v){return !v.paused&&!v.ended&&v.readyState>0});" +
        "if(window.QF)QF.post(JSON.stringify({type:'videoState',data:{playing:playing}}));}catch(e){}}" +
        "['play','playing','pause','ended','emptied'].forEach(function(e){document.addEventListener(e,upd,true)});" +
        "setInterval(upd,1500);upd();})()}catch(e){}"

    /** 长按视频：把视频地址交给原生长按菜单，避免 WebView 原生菜单吞掉。 */
    const val LONG_PRESS_JS = "try{(function(){if(window.__qfVideoMenu)return;window.__qfVideoMenu=1;" +
        "var timer=0,sx=0,sy=0;function send(v){try{var u=v.currentSrc||v.src||'';" +
        "if(!u){var s=v.querySelector('source');if(s)u=s.src||s.getAttribute('src')||''}" +
        "if(u&&window.QF)QF.post(JSON.stringify({type:'videoMenu',data:{url:u,page:location.href,title:document.title}}));}catch(e){}}" +
        "function find(t){return t&&t.closest?t.closest('video'):null}" +
        "document.addEventListener('contextmenu',function(e){var v=find(e.target);if(v){e.preventDefault();send(v)}},true);" +
        "document.addEventListener('touchstart',function(e){var v=find(e.target);if(!v)return;var t=e.touches&&e.touches[0];" +
        "sx=t?t.clientX:0;sy=t?t.clientY:0;timer=setTimeout(function(){send(v)},500)},true);" +
        "document.addEventListener('touchmove',function(e){var t=e.touches&&e.touches[0];" +
        "if(t&&(Math.abs(t.clientX-sx)>12||Math.abs(t.clientY-sy)>12)){clearTimeout(timer);timer=0}},true);" +
        "document.addEventListener('touchend',function(){clearTimeout(timer);timer=0},true);})()}catch(e){}"
}
