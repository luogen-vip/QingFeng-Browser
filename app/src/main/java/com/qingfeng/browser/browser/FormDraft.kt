package com.qingfeng.browser.browser

/** 网页表单草稿：只存在当前标签的 sessionStorage，刷新恢复；密码框、文件框永不保存。 */
object FormDraft {
    val JS: String = """
        (function(){
          if(window.__qfDraftHook) return;
          window.__qfDraftHook=1;
          var KEY='qf_draft:'+location.href;
          function fields(){
            var all=document.querySelectorAll('input,textarea,select');
            var out=[];
            for(var i=0;i<all.length;i++){
              var e=all[i],t=(e.type||'').toLowerCase();
              if(e.disabled||e.readOnly) continue;
              if(t==='password'||t==='file'||t==='hidden'||t==='submit'||t==='button'||t==='image') continue;
              if(e.closest('[data-qf-no-draft]')) continue;
              out.push(e);
            }
            return out;
          }
          function key(e,i){ if(!e.dataset.qfDraft) e.dataset.qfDraft=String(i); return e.dataset.qfDraft; }
          function save(){
            try{
              var fs=fields(),o={};
              for(var i=0;i<fs.length;i++){
                var e=fs[i],k=key(e,i);
                if((e.type||'').toLowerCase()==='checkbox'||(e.type||'').toLowerCase()==='radio'){ if(e.checked)o[k]=1; }
                else if(e.value&&e.value.length){ o[k]=e.value.slice(0,5000); }
              }
              if(Object.keys(o).length)sessionStorage.setItem(KEY,JSON.stringify(o));
              else sessionStorage.removeItem(KEY);
            }catch(e){}
          }
          function restore(){
            try{
              var raw=sessionStorage.getItem(KEY); if(!raw)return;
              var o=JSON.parse(raw),fs=fields();
              for(var i=0;i<fs.length;i++){
                var e=fs[i],k=key(e,i);
                if(!(k in o))continue;
                var t=(e.type||'').toLowerCase();
                if(t==='checkbox'||t==='radio'){ e.checked=!!o[k]; }
                else if(!e.value){ e.value=o[k]; }
                try{
                  e.dispatchEvent(new Event('input',{bubbles:true}));
                  e.dispatchEvent(new Event('change',{bubbles:true}));
                }catch(x){}
              }
            }catch(e){}
          }
          var timer=0;
          function later(){ clearTimeout(timer); timer=setTimeout(save,450); }
          document.addEventListener('input',later,true);
          document.addEventListener('change',later,true);
          document.addEventListener('submit',function(){try{sessionStorage.removeItem(KEY)}catch(e){}},true);
          window.addEventListener('pagehide',save,true);
          if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',restore,{once:true});
          else restore();
          setTimeout(restore,700);
        })()
    """.trimIndent()
}
