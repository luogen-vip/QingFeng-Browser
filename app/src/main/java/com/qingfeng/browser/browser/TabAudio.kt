package com.qingfeng.browser.browser

import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts

/** 单个标签的媒体静音。只静音网页里的 video/audio，不影响其他标签和系统音量。 */
object TabAudio {
    fun js(muted: Boolean): String = """
        (function(m){
          window.__qfMuted=m;
          function apply(root){
            try{
              var es=root.querySelectorAll?root.querySelectorAll('video,audio'):[];
              for(var i=0;i<es.length;i++){
                var e=es[i];
                try{
                  if(m){if(!e.muted)e.muted=true;}
                  else{if(e.muted)e.muted=false;if(e.volume===0)e.volume=1;}
                }catch(x){}
              }
              var fs=root.querySelectorAll?root.querySelectorAll('iframe'):[];
              for(var j=0;j<fs.length;j++){
                try{var d=fs[j].contentDocument;if(d)apply(d)}catch(x){}
              }
            }catch(e){}
          }
          function all(){
            apply(document);
            try{
              var fs=document.querySelectorAll('iframe');
              for(var j=0;j<fs.length;j++){try{var d=fs[j].contentDocument;if(d)apply(d)}catch(x){}}
            }catch(e){}
          }
          all();
          if(!window.__qfMuteHook){
            window.__qfMuteHook=1;
            // 站点经常在 play/loadedmetadata/volumechange 里把 muted 改回 false；
            // 用捕获阶段 + 定时看门狗一起纠正，避免“菜单显示已静音但还有声音”。
            document.addEventListener('play',function(e){
              var t=e.target;
              if(window.__qfMuted && t && (t.tagName==='VIDEO'||t.tagName==='AUDIO')) t.muted=true;
            },true);
            document.addEventListener('loadedmetadata',function(e){
              var t=e.target;
              if(window.__qfMuted && t && (t.tagName==='VIDEO'||t.tagName==='AUDIO')) t.muted=true;
            },true);
            document.addEventListener('volumechange',function(e){
              var t=e.target;
              if(window.__qfMuted && t && (t.tagName==='VIDEO'||t.tagName==='AUDIO') && !t.muted) t.muted=true;
            },true);
            document.addEventListener('visibilitychange',all,true);
            try{
              new MutationObserver(function(){if(window.__qfMuted)all()}).observe(document.documentElement,{childList:true,subtree:true});
            }catch(e){}
          }
          if(window.__qfMuteTimer)clearInterval(window.__qfMuteTimer);
          window.__qfMuteTimer=setInterval(function(){if(window.__qfMuted)all()},700);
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
