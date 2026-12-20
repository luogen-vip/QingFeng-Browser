package com.qingfeng.browser.features.passwords

import com.qingfeng.browser.core.jsString

/** 注入到网页的登录/表单脚本 */
object PasswordScripts {

    private val COMMON = """
(function(){
  if(!/^https?:/.test(location.protocol)) return;
  if(window.__qfAf) return; window.__qfAf=1;
  function post(t,d){try{window.QF.postMessage(JSON.stringify({type:t,data:d}))}catch(e){}}
  function host(){try{return location.hostname||''}catch(e){return ''}}
  function vis(el){try{var r=el.getBoundingClientRect();return !el.disabled&&r.width>0&&r.height>0&&el.type!=='hidden'}catch(e){return !el.disabled}}
  function inputs(root){try{return [].slice.call((root||document).querySelectorAll('input')).filter(function(i){return i.type!=='hidden'&&!i.disabled})}catch(e){return []}}
  function pwdInputs(root){return inputs(root).filter(function(i){return i.type==='password'})}
  function keyOf(el){return ((el.name||'')+' '+(el.autocomplete||'')+' '+(el.id||'')+' '+(el.placeholder||'')+' '+(el.getAttribute('aria-label')||'')).toLowerCase()}
  var CREDIT=/pass|pwd|card|cvc|cvv|exp|captcha|verify|valid|token|secret|otp|sms|code|amount|pin/;
  var USERKEY=/(^|[^a-z])(user|username|user_?name|login|login_?name|account|email|phone|mobile)([^a-z]|$)/;
  function textLike(i){return /text|email|tel|number|url|search/.test(i.type)}
  // 用户名：密码框之前（DOM 顺序）的最后一个文本类输入框；否则按字段名；否则第一个文本框
  function usernameFor(form){
    var ins=inputs(form), pw=-1, i;
    for(i=0;i<ins.length;i++){if(ins[i].type==='password'){pw=i;break}}
    for(i=pw-1;i>=0;i--){if(textLike(ins[i]))return ins[i].value||''}
    for(i=0;i<ins.length;i++){if(ins[i].type!=='password'&&textLike(ins[i])&&USERKEY.test(keyOf(ins[i])))return ins[i].value||''}
    for(i=0;i<ins.length;i++){if(ins[i].type!=='password'&&textLike(ins[i]))return ins[i].value||''}
    return '';
  }
  function tokensOf(el){
    var raw=keyOf(el), out=[], parts=raw.split(/[^a-z0-9一-龥]+), j, k, m;
    for(j=0;j<parts.length;j++){
      var p=parts[j]; if(!p)continue;
      m=p.match(/[A-Z]/);
      out.push(p);
      var camel=p.split(/(?=[A-Z])/); for(k=0;k<camel.length;k++)if(camel[k])out.push(camel[k].toLowerCase());
    }
    return out;
  }
  // 把字段名归一成表单数据的键
  function canon(el){
    var ts=tokensOf(el), t, i;
    for(i=0;i<ts.length;i++){
      t=ts[i];
      if(CREDIT.test(t)&&!/username|user_?name/.test(t))return null;
      if(/email|^e?mail$|邮/.test(t))return 'email';
      if(/^(tel|telephone|phone|mobile|cellphone|手机|电话)/.test(t))return 'phone';
      if(/^(zip|zipcode|postal|postcode|邮编)/.test(t))return 'zip';
      if(/^(company|organization|org|organisation|公司|单位)/.test(t))return 'company';
      if(/^(city|town|市)/.test(t))return 'city';
      if(/^(province|state|region|省)/.test(t))return 'province';
      if(/^(country|nation|国家)/.test(t))return 'country';
      if(/^(address|addr|street|road|地址)/.test(t))return 'address';
      if(/^(fullname|full_?name|realname|real_?name|name|姓名|名称)/.test(t)&&!/user|nick|file|host|card|search/.test(t))return 'name';
    }
    return null;
  }
  function collect(form){
    var ins=inputs(form), d={hasPwd:false,u:'',p:'',fields:{}}, seen={};
    var pws=ins.filter(function(i){return i.type==='password'});
    d.hasPwd=pws.length>0;
    if(d.hasPwd){
      d.u=usernameFor(form)||'';
      var p=''; for(var x=0;x<pws.length;x++){if(pws[x].value){p=pws[x].value;break}}
      d.p=p;
      return d;
    }
    ins.forEach(function(i){
      if(!textLike(i)||!i.value)return;
      var v=i.value||'';
      if(/@/.test(v)&&!/\s/.test(v)){ var k=canon(i); if(k!=='email'&&!/email|mail|邮/.test(keyOf(i)))return; if(!/^\S+@\S+\.\S+$/.test(v))return; if(seen['email'])return; seen['email']=1; d.fields['email']=v; return; }
      var k=canon(i); if(!k||seen[k])return; seen[k]=1; d.fields[k]=v;
    });
    return d;
  }
  window.__qfAfCollect=collect;
  var lastSent={u:'',p:'',h:'',t:0};
  function send(form){
    try{
      var d=collect(form); if(!d)return;
      var h=host(); if(!h)return;
      if(d.hasPwd){
        if(!d.p)return;
        var now=Date.now();
        if(lastSent.p===d.p&&lastSent.u===d.u&&lastSent.h===h&&now-lastSent.t<1500)return;
        lastSent={u:d.u,p:d.p,h:h,t:now};
        post('loginSubmitted',{host:h,username:d.u,password:d.p,hasFormAction:!!(form&&form.action)});
      }else{
        var n=0;for(var k in d.fields)n++;
        if(n>0)post('formSubmitted',{host:h,fields:d.fields});
      }
    }catch(e){}
  }
  document.addEventListener('submit',function(e){send(e.target)},true);
  // 无 <form> 或被脚本拦截的提交：密码框回车 / 失焦变化时补报
  document.addEventListener('keydown',function(e){
    if(e.key!=='Enter'||e.keyCode!==13)return;
    var el=e.target; if(!el||el.type!=='password')return;
    var form=el.form||el.closest?el.form: null;
    if(!form){
      setTimeout(function(){var d=collect(document);if(d&&d.hasPwd)send(document)},0);
    }
  },true);
  var pendingPwdChange=null;
  document.addEventListener('change',function(e){
    var el=e.target; if(!el||el.type!=='password')return;
    var form=el.form; if(!form)return;
    pendingPwdChange=form;
    setTimeout(function(){ if(pendingPwdChange){var f=pendingPwdChange;pendingPwdChange=null;send(f);} },800);
  },true);
})();
"""

    /** 页面加载前注入：监听登录/表单提交 */
    fun startScript(): String = COMMON

    /** 页面加载后注入：报告密码框与文本字段 */
    fun endScript(): String = """
(function(){
  if(!/^https?:/.test(location.protocol))return;
  try{
    function post(t,d){try{window.QF.postMessage(JSON.stringify({type:t,data:d}))}catch(e){}}
    var ins=[].slice.call(document.querySelectorAll('input')).filter(function(i){return i.type!=='hidden'});
    var has=ins.some(function(i){return i.type==='password'});
    var keys=[],ts,i,j,k;
    for(i=0;i<ins.length;i++){
      if(!/text|email|tel|number|search/.test(ins[i].type))continue;
      var raw=((ins[i].name||'')+' '+(ins[i].autocomplete||'')+' '+(ins[i].id||'')+' '+(ins[i].placeholder||'')+' '+(ins[i].getAttribute('aria-label')||'')).toLowerCase();
      var parts=raw.split(/[^a-z0-9一-龥]+);
      for(j=0;j<parts.length;j++){var p=parts[j];if(!p)continue;var cam=p.split(/(?=[A-Z])/);ts=[];ts.push(p);for(k=0;k<cam.length;k++)if(cam[k])ts.push(cam[k].toLowerCase());
        for(k=0;k<ts.length;k++)if(keys.indexOf(ts[k])<0&&keys.length<80)keys.push(ts[k]);}
    }
    var d={host:(location.hostname||''),hasPasswordField:has,keys:keys};
    window.__qfAfKeys=keys;
    post('pageLoaded',d);
  }catch(e){}
})();
"""

    private const val SETTER = """
  function set(el,v){
    try{el.focus();var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');if(d&&d.set)d.set.call(el,v);else el.value=v;}catch(e){try{el.value=v}catch(_){}}
    try{el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}catch(e){}
  }
  function vis(el){try{var r=el.getBoundingClientRect();return !el.disabled&&r.width>0&&r.height>0}catch(e){return !el.disabled}}
"""

    private const val KEYFN = """
  function keyOf(el){return ((el.name||'')+' '+(el.autocomplete||'')+' '+(el.id||'')+' '+(el.placeholder||'')+' '+(el.getAttribute('aria-label')||'')).toLowerCase()}
  function tokensOf(el){var raw=keyOf(el),out=[],parts=raw.split(/[^a-z0-9一-龥]+),j,k;for(j=0;j<parts.length;j++){var p=parts[j];if(!p)continue;out.push(p);var cam=p.split(/(?=[A-Z])/);for(k=0;k<cam.length;k++)if(cam[k])out.push(cam[k].toLowerCase());}return out}
  function canon(el){
    var ts=tokensOf(el),t,i;
    for(i=0;i<ts.length;i++){
      t=ts[i];
      if(/pass|pwd|card|cvc|cvv|exp|captcha|verify|valid|token|secret|otp|amount|pin/.test(t)&&!/username|user_?name/.test(t))return null;
      if(/email|^e?mail$|邮/.test(t))return 'email';
      if(/^(tel|telephone|phone|mobile|cellphone|手机|电话)/.test(t))return 'phone';
      if(/^(zip|zipcode|postal|postcode|邮编)/.test(t))return 'zip';
      if(/^(company|organization|org|organisation|公司|单位)/.test(t))return 'company';
      if(/^(city|town|市)/.test(t))return 'city';
      if(/^(province|state|region|省)/.test(t))return 'province';
      if(/^(country|nation|国家)/.test(t))return 'country';
      if(/^(address|addr|street|road|地址)/.test(t))return 'address';
      if(/^(fullname|full_?name|realname|real_?name|name|姓名|名称)/.test(t)&&!/user|nick|file|host|card|search/.test(t))return 'name';
    }
    return null;
  }
"""

    /** 把已保存的账号填入当前页面 */
    fun fillLoginJs(username: String, password: String): String = """
(function(){
  if(!/^https?:/.test(location.protocol))return;
  function set(el,v){
    try{el.focus();var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');if(d&&d.set)d.set.call(el,v);else el.value=v;}catch(e){try{el.value=v}catch(_){}}
    try{el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}catch(e){}
  }
  function vis(el){try{var r=el.getBoundingClientRect();return !el.disabled&&r.width>0&&r.height>0}catch(e){return !el.disabled}}
  function keyOf(el){return ((el.name||'')+' '+(el.autocomplete||'')+' '+(el.id||'')+' '+(el.placeholder||'')+' '+(el.getAttribute('aria-label')||'')).toLowerCase()}
  var ins=[].slice.call(document.querySelectorAll('input')).filter(vis).filter(function(i){return i.type!=='hidden'});
  var pws=ins.filter(function(i){return i.type==='password'});
  var texts=ins.filter(function(i){return i.type!=='password'&&/text|email|tel|number/.test(i.type)});
  var target=null,i,pi=-1;
  for(i=0;i<ins.length;i++){if(ins[i]===pws[0]){pi=i;break}}
  for(i=pi-1;i>=0&&pi>0;i--){if(/text|email|tel|number/.test(ins[i].type)){target=ins[i];break}}
  if(!target){for(i=0;i<texts.length;i++){if(/user|login|account|email|phone|mobile/.test(keyOf(texts[i]))){target=texts[i];break}}}
  if(!target)target=texts[0]||null;
  if(target)set(target,${jsString(username)});
  var n=0;for(i=0;i<pws.length;i++){set(pws[i],${jsString(password)});n++;}
  try{if(pws.length&&target===null)pws[0].focus()}catch(e){}
  window.QF.postMessage(JSON.stringify({type:'loginFilled',data:{filled:n,hasUser:!!target}}));
})();
"""

    /** 填入表单信息（地址、电话等） */
    fun fillFormJs(fields: Map<String, String>): String {
        val json = org.json.JSONObject()
        fields.forEach { (k, v) -> json.put(k, v) }
        return """
(function(){
  if(!/^https?:/.test(location.protocol))return;
$SETTER
$KEYFN
  var data=$json;
  var ins=[].slice.call(document.querySelectorAll('input')).filter(vis).filter(function(i){return /text|email|tel|number/.test(i.type)});
  var done={},n=0,i;
  for(var k in data){
    for(i=0;i<ins.length;i++){
      var el=ins[i]; if(el.__qfDone)continue;
      if(canon(el)===k){set(el,data[k]);el.__qfDone=1;done[k]=1;n++;break;}
    }
  }
  window.QF.postMessage(JSON.stringify({type:'formFilled',data:{filled:n}}));
})();
"""
    }
}
