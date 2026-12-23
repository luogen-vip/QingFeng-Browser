package com.qingfeng.browser.browser

import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Toasts

/**
 * 网页增强小工具：解除复制限制、自动滚动。
 * 只做用户主动触发的一次性注入，不在每个页面默认改站点的交互逻辑。
 */
object PageTools {

    /** 覆盖常见的 user-select / oncopy / onselectstart 限制，并保留浏览器原生选区。 */
    const val COPY_UNLOCK_JS = """(function(){
      try{
        if(!window.__qfCopyUnlocked){
          window.__qfCopyUnlocked=1;
          var st=document.createElement('style');
          st.id='qf-copy-unlock';
          st.textContent='*,*::before,*::after{-webkit-user-select:text!important;user-select:text!important;-webkit-touch-callout:default!important}';
          (document.head||document.documentElement).appendChild(st);
          ['selectstart','copy','cut','contextmenu','mousedown','mouseup','touchstart','touchend'].forEach(function(t){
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
        wv.evaluateJavascript(COPY_UNLOCK_JS) { raw ->
            Toasts.show(if (raw.contains("ok")) L("已解除当前网页的复制限制") else L("当前网页不支持解除复制限制"))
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
