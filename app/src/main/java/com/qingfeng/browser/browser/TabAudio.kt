package com.qingfeng.browser.browser

import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts

/** 单个标签的媒体静音。只静音网页里的 video/audio，不影响其他标签和系统音量。 */
object TabAudio {
    fun js(muted: Boolean): String = """
        (function(m){
          window.__qfMuted=m;
          function apply(){
            try{
              var es=document.querySelectorAll('video,audio');
              for(var i=0;i<es.length;i++){ es[i].muted=m; }
            }catch(e){}
          }
          apply();
          if(!window.__qfMuteHook){
            window.__qfMuteHook=1;
            document.addEventListener('play',function(e){
              var t=e.target;
              if(window.__qfMuted && t && (t.tagName==='VIDEO'||t.tagName==='AUDIO')) t.muted=true;
            },true);
            document.addEventListener('loadedmetadata',function(e){
              var t=e.target;
              if(window.__qfMuted && t && (t.tagName==='VIDEO'||t.tagName==='AUDIO')) t.muted=true;
            },true);
          }
        })(${if (muted) "true" else "false"});
    """.trimIndent()

    fun setMuted(tab: Tab, muted: Boolean) {
        tab.muted = muted
        for (p in tab.allPages()) {
            p.webView?.evaluateJavascript(js(muted), null)
        }
        Toasts.show(if (muted) L("已静音这个标签") else L("已恢复这个标签的声音"))
    }

    fun toggle(tab: Tab) = setMuted(tab, !tab.muted)
}
