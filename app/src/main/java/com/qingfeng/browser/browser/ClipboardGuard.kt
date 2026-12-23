package com.qingfeng.browser.browser

/**
 * 网页读取剪贴板时由原生弹窗确认。
 *
 * WebView 没有提供原生剪贴板权限回调，所以这里接管 navigator.clipboard.readText，
 * 通过 QF 桥请求原生确认；确认后才把文本回传给网页 Promise。
 */
object ClipboardGuard {
    /**
     * 浏览器内“放行/询问”两种模式都要接管剪贴板：
     * - 询问：readText 交给原生弹窗；
     * - 放行：原生直接读，不弹窗；
     * - writeText/permissions/execCommand('copy') 也一并接管，否则抖音等站点只调用写入接口，
     *   仍然会被 WebView 原生权限拒绝并提示“请开启浏览器剪贴板权限”。
     */
    val JS: String = """
        (function(){
          try{
            var oldQuery=navigator.permissions&&navigator.permissions.query?
              navigator.permissions.query.bind(navigator.permissions):null;
            if(oldQuery){
              navigator.permissions.query=function(d){
                try{
                  var n=d&&d.name;
                  if(n==='clipboard-read'||n==='clipboard-write'||n==='clipboard'){
                    return Promise.resolve({state:'granted',onchange:null});
                  }
                }catch(e){}
                return oldQuery(d);
              };
            }
            window.__qfClipWait=window.__qfClipWait||{};
            function read(){
              return new Promise(function(resolve,reject){
                var id='q'+Date.now()+'_'+Math.random().toString(36).slice(2);
                window.__qfClipWait[id]={resolve:resolve,reject:reject};
                try{QF.postMessage(JSON.stringify({type:'clipboardRead',data:{id:id}}));}
                catch(e){delete window.__qfClipWait[id];reject(e);}
              });
            }
            function write(t){
              try{QFNative.setClipboard(String(t==null?'':t));return Promise.resolve();}
              catch(e){return Promise.reject(e);}
            }
            var clip=navigator.clipboard;
            if(!clip){
              try{
                clip={};
                Object.defineProperty(navigator,'clipboard',{configurable:true,get:function(){return clip}});
              }catch(e){clip=navigator.clipboard={};}
            }
            try{clip.readText=read}catch(e){}
            try{clip.writeText=write}catch(e){}
            try{clip.read=function(){return read().then(function(t){return [{types:['text/plain'],getType:function(){return Promise.resolve(new Blob([t],{type:'text/plain'}))}}]})}}catch(e){}
            try{clip.write=function(items){
              try{
                var arr=items&&items[0]&&items[0].getType?items[0].getType('text/plain'):null;
                if(!arr)return Promise.resolve();
                return arr.then(function(b){return b.text()}).then(write);
              }catch(e){return Promise.resolve()}
            }}catch(e){}
            window.__qfClipResult=function(id,text,ok){
              var w=window.__qfClipWait&&window.__qfClipWait[id];
              if(!w)return;
              delete window.__qfClipWait[id];
              if(ok)w.resolve(String(text||'')); else w.reject(new Error('clipboard denied'));
            };
            var oldExec=document.execCommand&&document.execCommand.bind(document);
            if(oldExec){
              document.execCommand=function(cmd){
                if(String(cmd).toLowerCase()==='copy'){
                  try{
                    var s=window.getSelection&&String(window.getSelection());
                    if(s){QFNative.setClipboard(s);return true}
                  }catch(e){}
                }
                return oldExec.apply(document,arguments);
              };
            }
          }catch(e){}
        })()
    """.trimIndent()
}
