package com.qingfeng.browser.browser

import android.webkit.WebView
import org.json.JSONObject

/**
 * 网页“看图模式”：把当前页面里所有有效图片收集到一个全屏黑色浮层里，
 * 支持左右滑动/箭头切换、双指缩放、双击放大、返回键关闭。
 * 图片直接用网页自己的 Cookie 与 Referer 加载，避免另开 Activity 后防盗链失效。
 */
fun openWebGallery(wv: WebView, src: String) {
    if (src.isBlank()) return
    val quoted = JSONObject.quote(src)
    wv.evaluateJavascript("(function(target){" + SCRIPT + "})($quoted)", null)
}

private const val SCRIPT = """
    if(document.getElementById('qf-gallery'))return;
    var imgs=Array.prototype.slice.call(document.images||[]).filter(function(i){
      var u=i.currentSrc||i.src||'';return u&&i.naturalWidth>50;
    });
    if(!imgs.length)return;
    var cur=0;
    for(var i=0;i<imgs.length;i++){if((imgs[i].currentSrc||imgs[i].src)===target){cur=i;break;}}
    var ov=document.createElement('div');ov.id='qf-gallery';
    ov.style.cssText='position:fixed;inset:0;z-index:2147483647;background:#000;display:flex;align-items:center;justify-content:center;touch-action:none;overflow:hidden;';
    var img=document.createElement('img');
    img.style.cssText='max-width:100%;max-height:100%;object-fit:contain;transition:transform .12s ease-out;transform-origin:center center;';
    var bar=document.createElement('div');
    bar.style.cssText='position:absolute;top:0;left:0;right:0;padding:calc(10px + env(safe-area-inset-top)) 16px 10px;display:flex;align-items:center;justify-content:space-between;color:#fff;font:14px -apple-system,sans-serif;background:linear-gradient(rgba(0,0,0,.7),transparent);z-index:2;';
    var cnt=document.createElement('span');
    var close=document.createElement('button');
    close.textContent='✕';close.style.cssText='border:0;background:rgba(255,255,255,.14);color:#fff;width:34px;height:34px;border-radius:17px;font-size:17px;line-height:1;';
    bar.appendChild(cnt);bar.appendChild(close);
    var left=document.createElement('button');left.textContent='‹';
    left.style.cssText='position:absolute;left:10px;top:50%;transform:translateY(-50%);border:0;background:rgba(255,255,255,.14);color:#fff;width:40px;height:52px;border-radius:12px;font-size:30px;z-index:2;';
    var right=document.createElement('button');right.textContent='›';
    right.style.cssText='position:absolute;right:10px;top:50%;transform:translateY(-50%);border:0;background:rgba(255,255,255,.14);color:#fff;width:40px;height:52px;border-radius:12px;font-size:30px;z-index:2;';
    var hint=document.createElement('div');
    hint.style.cssText='position:absolute;bottom:calc(12px + env(safe-area-inset-bottom));left:0;right:0;text-align:center;color:#aaa;font:12px -apple-system,sans-serif;z-index:2;';
    hint.textContent='双指缩放 · 左右滑动切换';
    ov.appendChild(img);ov.appendChild(bar);ov.appendChild(left);ov.appendChild(right);ov.appendChild(hint);
    function render(){
      var p=(imgs[cur].currentSrc||imgs[cur].src);img.src=p;scale=1;img.style.transform='scale(1)';
      cnt.textContent=(cur+1)+' / '+imgs.length;
      left.style.display=cur>0?'block':'none';right.style.display=cur<imgs.length-1?'block':'none';
    }
    function closeGallery(){
      if(!ov.parentNode)return;ov.parentNode.removeChild(ov);window.removeEventListener('popstate',onPop);document.body.style.overflow=prevOverflow;
    }
    function onPop(){closeGallery();}
    var prevOverflow=document.body.style.overflow;document.body.style.overflow='hidden';
    var pushed=false;try{history.pushState({qfGallery:1},'');pushed=true;window.addEventListener('popstate',onPop);}catch(e){}
    close.onclick=function(){if(pushed){history.back();}else{closeGallery();}};
    left.onclick=function(){if(cur>0){cur--;render();}};
    right.onclick=function(){if(cur<imgs.length-1){cur++;render();}};
    var sx=0,sy=0,moved=false,scaling=false,scale=1,pinchStart=0,baseScale=1;
    ov.addEventListener('touchstart',function(e){
      if(e.touches.length===2){scaling=true;pinchStart=Math.hypot(e.touches[0].clientX-e.touches[1].clientX,e.touches[0].clientY-e.touches[1].clientY);baseScale=scale;}
      else if(e.touches.length===1){scaling=false;sx=e.touches[0].clientX;sy=e.touches[0].clientY;moved=false;}
    },{passive:true});
    ov.addEventListener('touchmove',function(e){
      if(e.touches.length===2&&scaling){
        var d=Math.hypot(e.touches[0].clientX-e.touches[1].clientX,e.touches[0].clientY-e.touches[1].clientY);
        scale=Math.max(1,Math.min(4,baseScale*(d/(pinchStart||d))));img.style.transform='scale('+scale+')';e.preventDefault();return;
      }
      if(e.touches.length===1){moved=Math.abs(e.touches[0].clientX-sx)>8||Math.abs(e.touches[0].clientY-sy)>8;}
    },{passive:false});
    ov.addEventListener('touchend',function(e){
      if(scaling&&scale<=1.02){scale=1;img.style.transform='scale(1)';}
      if(e.touches.length===0&&!scaling&&moved){
        var t=e.changedTouches[0];var dx=t.clientX-sx;var dy=t.clientY-sy;
        if(Math.abs(dx)>60&&Math.abs(dx)>Math.abs(dy)*1.4){if(dx<0&&cur<imgs.length-1){cur++;render();}else if(dx>0&&cur>0){cur--;render();}}
      }
      if(e.touches.length<2)scaling=false;
    },{passive:true});
    ov.addEventListener('dblclick',function(){scale=scale>1.02?1:2.2;img.style.transform='scale('+scale+')';});
    document.documentElement.appendChild(ov);render();
"""
