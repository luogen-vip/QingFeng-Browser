package com.qingfeng.browser.browser

import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts
import org.json.JSONTokener

/**
 * 网页增强小工具：解除复制限制、自动滚动。
 * 只做用户主动触发的一次性注入，不在每个页面默认改站点的交互逻辑。
 */
object PageTools {

    /** 先检测页面是否真的存在复制限制，避免把普通网页也提示成“已解除”。 */
    const val COPY_LOCK_CHECK_JS = """(function(){
      try{
        var count=0,reasons=[];
        function add(r){if(reasons.length<6)reasons.push(r);count++;}
        function check(el,name){
          if(!el)return;
          try{
            var st=getComputedStyle(el);
            var us=st.userSelect||st.webkitUserSelect||'';
            if(us==='none')add(name+' 禁止选择');
          }catch(e){}
        }
        check(document.documentElement,'页面');
        check(document.body,'正文');
        var nodes=document.querySelectorAll('[onselectstart],[oncopy],[oncut],[oncontextmenu]');
        for(var i=0;i<nodes.length&&i<20;i++){
          var el=nodes[i],tag=el.tagName||'元素';
          if(el.hasAttribute('onselectstart'))add(tag+' onselectstart');
          if(el.hasAttribute('oncopy'))add(tag+' oncopy');
          if(el.hasAttribute('oncut'))add(tag+' oncut');
          if(el.hasAttribute('oncontextmenu'))add(tag+' oncontextmenu');
        }
        var all=document.body?document.body.getElementsByTagName('*'):[];
        for(var j=0;j<all.length&&j<400;j++){
          try{
            var st2=all[j].style;
            if(st2&&(st2.userSelect==='none'||st2.webkitUserSelect==='none'))add('内联 user-select');
          }catch(e){}
        }
        return JSON.stringify({count:count,reasons:reasons});
      }catch(e){return JSON.stringify({count:0,reasons:[]})}
    })()"""

    /** 覆盖常见的 user-select / oncopy / onselectstart 限制，并保留浏览器原生选区。 */
    const val COPY_UNLOCK_JS = """(function(){
      try{
        if(!window.__qfCopyUnlocked){
          window.__qfCopyUnlocked=1;
          var st=document.createElement('style');
          st.id='qf-copy-unlock';
          st.textContent='*,*::before,*::after{-webkit-user-select:text!important;user-select:text!important;-webkit-touch-callout:default!important}';
          (document.head||document.documentElement).appendChild(st);
          // 只拦截复制/选择相关事件，不能拦 mousedown/touchstart：否则整页按钮和滚动都会失灵。
          ['selectstart','copy','cut','contextmenu'].forEach(function(t){
            document.addEventListener(t,function(e){e.stopPropagation()},true);
          });
          document.onselectstart=null;document.oncopy=null;document.oncut=null;document.oncontextmenu=null;
          document.querySelectorAll('[onselectstart],[oncopy],[oncut],[oncontextmenu]').forEach(function(el){
            el.removeAttribute('onselectstart');el.removeAttribute('oncopy');el.removeAttribute('oncut');el.removeAttribute('oncontextmenu');
          });
        }
        return 'ok';
      }catch(e){return 'err'}
    })()"""

    const val AUTO_SCROLL_JS = """(function(){
      try{
        if(window.__qfAutoScroll){
          clearInterval(window.__qfAutoScroll);window.__qfAutoScroll=null;return 'off';
        }
        window.__qfAutoScroll=setInterval(function(){
          try{
            var before=window.scrollY;
            window.scrollBy(0,4);
            if(window.scrollY===before){
              clearInterval(window.__qfAutoScroll);window.__qfAutoScroll=null;
            }
          }catch(e){}
        },100);
        return 'on';
      }catch(e){return 'err'}
    })()"""

    /** 复制链接后给出“已复制 + 快速分享”，而不是只闪一下 Toast。 */
    fun copyLink(url: String, title: String) {
        if (url.isBlank()) return
        com.qingfeng.browser.core.copyToClipboard(com.qingfeng.browser.core.App.ctx, url)
        UiEvents.copyLink.value = UiEvents.CopyLinkReq(url, title.ifBlank { url })
    }

    fun unlockCopy(tab: Tab) {
        val wv = tab.page.webView ?: return Toasts.show(L("当前页面还没有加载完成"))
        wv.evaluateJavascript(COPY_LOCK_CHECK_JS) { raw ->
            val count = runCatching {
                val v = JSONTokener(raw).nextValue()
                val json = if (v is String) org.json.JSONObject(v) else v as org.json.JSONObject
                json.optInt("count", 0)
            }.getOrDefault(0)
            wv.evaluateJavascript(COPY_UNLOCK_JS) { unlock ->
                if (!unlock.contains("ok")) {
                    Toasts.show(L("当前网页不支持解除复制限制"))
                } else if (count > 0) {
                    Toasts.show(L("已解除当前网页的复制限制（检测到 %d 处限制）").format(count))
                } else {
                    // 普通网页本来就能复制，不能无脑报“已解除成功”。
                    Toasts.show(L("未检测到复制限制，当前网页可以直接复制"))
                }
            }
        }
    }

    fun toggleAutoScroll(tab: Tab) {
        val wv = tab.page.webView ?: return Toasts.show(L("当前页面还没有加载完成"))
        wv.evaluateJavascript(AUTO_SCROLL_JS) { raw ->
            when {
                raw.contains("on") -> Toasts.show(L("自动滚动已开启，再点一次停止"))
                raw.contains("off") -> Toasts.show(L("自动滚动已停止"))
                else -> Toasts.show(L("当前网页不支持自动滚动"))
            }
        }
    }
}
