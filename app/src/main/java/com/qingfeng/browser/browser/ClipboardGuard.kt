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
                    return Promise.resolve({state:'granted',onchange:null,addEventListener:function(){},removeEventListener:function(){}});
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
            // 备份原生 execCommand，兜底写剪贴板时不能调用被本脚本覆盖后的版本，否则会递归。
            var rawExec=document.execCommand?document.execCommand.bind(document):null;
            function nativeWrite(t){
              var text=String(t==null?'':t);
              try{
                if(window.QFNative&&QFNative.setClipboard){QFNative.setClipboard(text);return true}
              }catch(e){}
              try{
                var ta=document.createElement('textarea');
                ta.value=text;ta.style.cssText='position:fixed;left:-9999px;top:0;opacity:0';
                (document.body||document.documentElement).appendChild(ta);
                ta.select();var ok=rawExec?rawExec('copy'):false;
                ta.remove();return !!ok;
              }catch(e){return false}
            }
            function write(t){
              try{
                if(!nativeWrite(t)) return Promise.reject(new Error('clipboard unavailable'));
                return Promise.resolve();
              }catch(e){return Promise.reject(e);}
            }
            // navigator.clipboard 在不同 WebView 版本里可能是只读 getter。
            // 只赋值 clip.writeText 有时会静默失败，因此直接定义自己的对象，保证站点调用到原生桥。
            var clip={};
            try{Object.defineProperty(navigator,'clipboard',{configurable:true,get:function(){return clip}});}
            catch(e){try{navigator.clipboard=clip}catch(x){}}
            try{Object.defineProperty(clip,'readText',{configurable:true,value:read})}catch(e){clip.readText=read}
            try{Object.defineProperty(clip,'writeText',{configurable:true,value:write})}catch(e){clip.writeText=write}
            try{Object.defineProperty(clip,'read',{configurable:true,value:function(){return read().then(function(t){return [{types:['text/plain'],getType:function(){return Promise.resolve(new Blob([t],{type:'text/plain'}))}}]})}})}catch(e){}
            try{Object.defineProperty(clip,'write',{configurable:true,value:function(items){
              try{
                var arr=items&&items[0]&&items[0].getType?items[0].getType('text/plain'):null;
                if(!arr)return Promise.resolve();
                return arr.then(function(b){return b.text()}).then(write);
              }catch(e){return Promise.resolve()}
            }})}catch(e){}
            window.__qfClipResult=function(id,text,ok){
              var w=window.__qfClipWait&&window.__qfClipWait[id];
              if(!w)return;
              delete window.__qfClipWait[id];
              if(ok)w.resolve(String(text||'')); else w.reject(new Error('clipboard denied'));
            };
            function copySource(){
              try{
                var s=window.getSelection&&String(window.getSelection());
                if(s&&s.trim()) return s;
                var el=document.activeElement;
                if(el){
                  if(el.value!=null&&String(el.value)) return String(el.value);
                  if(el.innerText&&String(el.innerText)) return String(el.innerText);
                  if(el.textContent&&String(el.textContent)) return String(el.textContent);
                }
              }catch(e){}
              return '';
            }
            var oldExec=rawExec;
            if(oldExec){
              document.execCommand=function(cmd){
                if(String(cmd).toLowerCase()==='copy'){
                  var s=copySource();
                  if(s&&nativeWrite(s))return true;
                }
                return oldExec.apply(document,arguments);
              };
            }
            // 站点有时直接触发原生 copy 事件；不拦的话 WebView 仍会弹权限/静默失败。
            document.addEventListener('copy',function(e){
              try{
                var s=copySource();
                if(s&&nativeWrite(s)){e.preventDefault();e.stopPropagation();}
              }catch(x){}
            },true);
          }catch(e){}
        })()
    """.trimIndent()
}
