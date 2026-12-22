package com.qingfeng.browser.browser

/**
 * 网页读取剪贴板时由原生弹窗确认。
 *
 * WebView 没有提供原生剪贴板权限回调，所以这里接管 navigator.clipboard.readText，
 * 通过 QF 桥请求原生确认；确认后才把文本回传给网页 Promise。
 */
object ClipboardGuard {
    val JS: String = """
        (function(){
          try{
            if(!navigator.clipboard||!navigator.clipboard.readText) return;
            if(navigator.clipboard.__qfClipGuard) return;
            navigator.clipboard.__qfClipGuard=1;
            window.__qfClipWait=window.__qfClipWait||{};
            navigator.clipboard.readText=function(){
              return new Promise(function(resolve,reject){
                var id='q'+Date.now()+'_'+Math.random().toString(36).slice(2);
                window.__qfClipWait[id]={resolve:resolve,reject:reject};
                try{QF.postMessage(JSON.stringify({type:'clipboardRead',data:{id:id}}));}
                catch(e){delete window.__qfClipWait[id];reject(e);}
              });
            };
            window.__qfClipResult=function(id,text,ok){
              var w=window.__qfClipWait&&window.__qfClipWait[id];
              if(!w)return;
              delete window.__qfClipWait[id];
              if(ok)w.resolve(String(text||'')); else w.reject(new Error('clipboard denied'));
            };
          }catch(e){}
        })()
    """.trimIndent()
}
