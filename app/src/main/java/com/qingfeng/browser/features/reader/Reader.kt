package com.qingfeng.browser.features.reader

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

data class ReaderState(
    val tabId: Int? = null,
    val title: String = "",
    val sentences: List<String> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    /** 当前语速；放在状态里，暂停时切换也能立即刷新高亮并影响下一句。 */
    val speed: Float = 1.0f,
    /** 当前句内已读/正在读的字符区间；用于高亮与“暂停后原位置继续” */
    val charStart: Int = 0,
    val charEnd: Int = 0,
    /** 朗读整页时跳过 <pre>/<code>，避免把代码符号读成乱码 */
    val skipCode: Boolean = false,
    /** 当前内容是网页选中的文字，而不是整页正文 */
    val selection: Boolean = false,
)

/**
 * 屏幕朗读。所有状态在本对象（主线程）中维护；ReaderService 只负责前台通知与转发控制动作。
 */
object Reader {
    val SPEEDS = floatArrayOf(0.8f, 1.0f, 1.2f, 1.5f)

    private val _state = MutableStateFlow(ReaderState())
    val state: StateFlow<ReaderState> = _state

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var currentUtterId = ""
    private var utterBaseOffset = 0
    private var utterFullText = ""
    private var utterIndex = 0
    private var lastRangeStart = 0
    private var speakStartedMs = 0L
    private var speakStartOffset = 0
    private var ctx: Context? = null
    private var job: kotlinx.coroutines.Job? = null

    var speed: Float = 1.0f
        private set
    var skipCode: Boolean = false
        private set

    /** 页面正文提取：按可读性给 <p> 的祖先容器打分 */
    val EXTRACTION_JS = """
(function(){
  try{
    var bad='script,style,noscript,nav,footer,header,aside,form,button,[role="button"],time,[aria-hidden="true"],[class*="advert"],[class*="banner"],[class*="sidebar"],[class*="toolbar"],[class*="share"],[class*="comment"],[class*="related"]';
    function clean(t){return (t||'').replace(/[ \t\u00a0]+/g,' ').replace(/\n{3,}/g,'\n\n').trim()}
    function badEl(el){try{return !!(el&&el.closest&&el.closest(bad))}catch(e){return false}}
    function meta(name){
      var m=document.querySelector('meta[property="'+name+'"],meta[name="'+name+'"]');
      return m?clean(m.getAttribute('content')||''):'';
    }
    function bodyText(root){
      try{return clean((root||document.body||document.documentElement).innerText||'')}catch(e){return ''}
    }
    function textOf(root,skipCode){
      var src=root||document.body||document.documentElement;
      if(skipCode){
        try{
          src=src.cloneNode(true);
          var junk=src.querySelectorAll('pre,code,nav,footer,header,aside,form,button,[role="button"]');
          for(var z=0;z<junk.length;z++)junk[z].parentNode&&junk[z].parentNode.removeChild(junk[z]);
        }catch(e){}
      }
      return bodyText(src);
    }
    var cands='article,main,[role="article"],.article,.post,.entry-content,.rich_media_content,#js_content,.detail-content,.markdown-body,.prose,.post-content,.article-content,.content';
    var best=null,bestScore=0;
    var containers=document.querySelectorAll(cands);
    for(var ci=0;ci<containers.length;ci++){
      var el=containers[ci];
      if(badEl(el))continue;
      var txt=clean(el.innerText||el.textContent||'');
      if(txt.length<2)continue;
      var links=el.querySelectorAll('a'),linkLen=0;
      for(var li=0;li<links.length;li++)linkLen+=clean(links[li].innerText||links[li].textContent||'').length;
      var score=txt.length-linkLen*2-(links.length>txt.length/30?txt.length*0.5:0);
      if(score>bestScore){bestScore=score;best=el}
    }
    if(!best){
      var all=document.querySelectorAll('p,pre,blockquote,h1,h2,h3,li');
      var scores={},els={};
      for(var i=0;i<all.length;i++){
        var e=all[i],t=clean(e.innerText||e.textContent||'');
        if(!t||t.length<8||badEl(e))continue;
        if(window.__qfSkipCode&&e.closest('pre,code'))continue;
        var p=e.parentElement,g=p&&p.parentElement;
        var pts=t.length-(e.getElementsByTagName('a').length>t.length/25?20:0);
        if(p){scores[p]=(scores[p]||0)+pts;els[p]=p}
        if(g){scores[g]=(scores[g]||0)+pts*0.5;els[g]=g}
      }
      var bk=null,bs=0;
      for(var k in scores){if(scores[k]>bs){bs=scores[k];bk=k}}
      if(bk&&bs>=30&&els[bk])best=els[bk];
    }
    var container=best||document.body||document.documentElement;
    var out=[],seen={},total=0;
    function addLine(t){
      t=clean(t||'');
      if(!t||t.length<2)return;
      if(t.length>5000)t=t.slice(0,5000);
      var key=t.replace(/\s+/g,' ').trim();
      if(!key||seen[key])return;
      seen[key]=1;out.push(t);total+=t.length;
    }
    // 先按块提取。div/section 只在没有子块时取 innerText，
    // 这样既不会把子段落重复一遍，也不会漏掉 <span>/<strong> 里的正文。
    var blocks=container.querySelectorAll('h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,td,th,figcaption,dd,dt,summary,div,section');
    var blockSel='h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,td,th,figcaption,dd,dt,summary,div,section';
    for(var bi=0;bi<blocks.length;bi++){
      var b=blocks[bi];
      if(badEl(b))continue;
      if(window.__qfSkipCode&&b.closest('pre,code'))continue;
      if((b.tagName==='DIV'||b.tagName==='SECTION')&&b.querySelector(blockSel)){
        // 有子块时只保留直接文本节点；子块会按文档顺序各自提取。
        var direct='';
        for(var di=0;di<b.childNodes.length;di++){var dn=b.childNodes[di];if(dn.nodeType===3)direct+=(dn.textContent||'')+' '}
        addLine(direct);
        continue;
      }
      addLine(b.innerText||b.textContent||'');
    }
    // 再按当前容器的真实换行补一遍：覆盖 <span>、行内链接、列表里的短行，
    // 以及块选择器没有命中的内容。innerText 会保留段落换行，不会把全文挤成一句。
    var lines=(container.innerText||'').split(/\n+/);
    for(var n=0;n<lines.length;n++)addLine(lines[n]);
    // 正文容器明显小于整页时，补上页面其余可读文字（例如文章正文+图注+页面说明）。
    var full=textOf(document.body,window.__qfSkipCode);
    if(total < full.length*0.45){
      var more=full.split(/\n+/);
      for(var m=0;m<more.length;m++)addLine(more[m]);
    }
    var title=meta('og:title')||meta('twitter:title')||clean(document.title||'')||'';
    return {title:title,paragraphs:out.slice(0,6000)};
  }catch(e){return {title:'',paragraphs:[]}}
})()
""".trimIndent()

    /**
     * 注入每个网页的划词条：选中文字后底部出现“朗读选中 / 整段 / 复制”。
     * 不主动改网页选区，长按仍由系统选择器处理；点“整段”才把选区扩展到所在气泡/段落。
     */
    val SELECTION_JS = """
(function(){
  if(window.top!==window.self)return;
  if(window.__qfReaderBar)return;
  window.__qfReaderBar=1;
  var bar=null,lastText='',lastBlock='';
  function blockOf(node){
    try{
      var el=node&&node.nodeType===1?node:(node?node.parentElement:null);
      if(!el)return '';
      var best=el.closest('article,main,section,blockquote,li,p,pre,[role="article"],[class*="message"],[class*="bubble"],[class*="answer"],[class*="chat"],[class*="comment"],[class*="post"],[class*="content"]');
      var t=(best?best.innerText:(el.innerText||'')).replace(/\s+/g,' ').trim();
      if(t.length>3000){var p=el.closest('p,li,blockquote,pre,div');t=(p||el).innerText.replace(/\s+/g,' ').trim();}
      return t.slice(0,20000);
    }catch(e){return ''}
  }
  function ensure(){
    if(bar)return bar;
    bar=document.createElement('div');
    bar.id='qf-reader-bar';
    bar.style.cssText='position:fixed;left:50%;bottom:96px;top:auto;transform:translateX(-50%);z-index:2147483647;display:none;align-items:center;justify-content:center;flex-wrap:wrap;gap:6px;max-width:calc(100vw - 20px);padding:6px;border-radius:16px;background:rgba(20,24,34,.94);box-shadow:0 8px 28px rgba(0,0,0,.35);font:13px -apple-system,BlinkMacSystemFont,Segoe UI,sans-serif;';
    function add(txt,fn){
      var b=document.createElement('button');
      b.textContent=txt;
      b.style.cssText='border:0;border-radius:12px;padding:8px 11px;background:#2f6bff;color:#fff;font-size:13px;';
      b.addEventListener('pointerdown',function(e){e.preventDefault()});
      b.addEventListener('click',function(e){e.preventDefault();e.stopPropagation();fn()});
      bar.appendChild(b);
    }
    add('朗读选中',function(){ if(lastText) QFNative.speakSelection(lastText); hide(); });
    add('整段',function(){ if(lastBlock||lastText) QFNative.speakSelection(lastBlock||lastText); hide(); });
    add('搜索',function(){ if(lastText) QFNative.searchText(lastText); hide(); });
    add('二维码',function(){ if(lastText) QFNative.showQrCode(lastText); hide(); });
    add('分享',function(){ if(lastText) QFNative.shareSelection(lastText); hide(); });
    add('复制',function(){ if(lastText) QFNative.copyPlainText(lastText); hide(); });
    add('全选',function(){
      try{
        var r=document.createRange();r.selectNodeContents(document.body||document.documentElement);
        var s=window.getSelection();s.removeAllRanges();s.addRange(r);
        lastText=String(s).replace(/\s+/g,' ').trim().slice(0,20000);
        retry();
      }catch(e){}
    });
    (document.body||document.documentElement).appendChild(bar);
    return bar;
  }
  function hide(){ if(bar)bar.style.display='none'; }
  function update(){
    try{
      var sel=window.getSelection();
      var t=sel?String(sel).replace(/\s+/g,' ').trim():'';
      if(!t){ hide(); return; }
      lastText=t.slice(0,20000);
      lastBlock=sel&&sel.anchorNode?blockOf(sel.anchorNode):'';
      ensure().style.display='flex';
    }catch(e){}
  }
  function retry(){update();setTimeout(update,120);setTimeout(update,360);}
  document.addEventListener('selectionchange',function(){setTimeout(update,60)},true);
  // WebView 长按有时不会马上触发 selectionchange；contextmenu/touchend 后再补几次，
  // 系统选择菜单弹出后选区才会稳定，所以不能只补一次。
  document.addEventListener('contextmenu',function(e){
    try{
      var t=e.target;
      // 文字区域屏蔽系统“复制/分享/全选”菜单，改用页面底部自己的工具条；
      // 链接/图片/视频/输入框仍保留各自的系统菜单和浏览器原生长按操作。
      if(t&&!t.closest('a,img,video,audio,button,input,textarea,select,svg'))e.preventDefault();
    }catch(x){}
    retry();
  },true);
  var pressTimer=null;
  function cancelPress(){if(pressTimer){clearTimeout(pressTimer);pressTimer=null}}
  document.addEventListener('touchstart',function(e){
    if(e.touches.length!==1)return;
    var t=e.target;
    try{if(t&&t.closest('a,img,video,audio,button,input,textarea,select,svg'))return}catch(x){}
    cancelPress();
    var x=e.touches[0].clientX,y=e.touches[0].clientY;
    pressTimer=setTimeout(function(){
      try{
        var r=document.caretRangeFromPoint?document.caretRangeFromPoint(x,y):null;
        if(!r||!r.startContainer||r.startContainer.nodeType!==3)return;
        var node=r.startContainer,text=node.textContent||'',p=r.startOffset,a=p,b=p;
        while(a>0&&!/[\s，。！？；：、,.!?;:]/.test(text[a-1]))a--;
        while(b<text.length&&!/[\s，。！？；：、,.!?;:]/.test(text[b]))b++;
        if(b<=a)return;
        var rr=document.createRange();rr.setStart(node,a);rr.setEnd(node,b);
        var s=window.getSelection();s.removeAllRanges();s.addRange(rr);
        retry();
      }catch(x){}
    },520);
  },{passive:true});
  document.addEventListener('touchmove',cancelPress,true);
  document.addEventListener('touchend',cancelPress,true);
  document.addEventListener('mouseup',retry,true);
  document.addEventListener('pointerup',retry,true);
  document.addEventListener('keyup',retry,true);
  document.addEventListener('scroll',function(){ if(bar&&bar.style.display!=='none') update(); },true);
  // 有些站点会清空 body 或重建页面，条被移除后要能自动挂回。
  try{
    new MutationObserver(function(){
      if(!document.getElementById('qf-reader-bar')&&document.body){bar=null;ensure();hide();}
    }).observe(document.documentElement,{childList:true,subtree:false});
  }catch(e){}
  // 兜底轮询：长按选区已存在但事件没触发时，1 秒内也能把条显示出来。
  setInterval(function(){
    try{
      var s=window.getSelection();
      if(s&&String(s).trim()){
        var t=ensure();
        if(!document.body){return}
        if(bar&&bar.parentNode!==document.body)document.body.appendChild(bar);
        if(t.style.display==='none'||!t.style.display)update();
      }
    }catch(e){}
  },900);
})()
""".trimIndent()

    fun init(context: Context) {
        ctx = context.applicationContext
        val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
        speed = prefs.getFloat("speed", 1.0f)
        _state.value = _state.value.copy(speed = speed, skipCode = prefs.getBoolean("skip_code", false))
    }

    fun setSpeed(v: Float) {
        speed = v
        _state.value = _state.value.copy(speed = v)
        ctx?.getSharedPreferences("reader", Context.MODE_PRIVATE)?.edit()?.putFloat("speed", v)?.apply()
        // 正在朗读时用新语速从当前字符位置继续；暂停时只更新状态，下一句自然生效。
        if (_state.value.playing) speak(_state.value.index, _state.value.charStart)
    }

    /** 朗读整页时是否跳过代码块；只影响下一次提取正文。 */
    fun setSkipCode(v: Boolean) {
        skipCode = v
        _state.value = _state.value.copy(skipCode = v)
        ctx?.getSharedPreferences("reader", Context.MODE_PRIVATE)?.edit()?.putBoolean("skip_code", v)?.apply()
    }

    /** 开始朗读标签页 */
    fun start(tabId: Int) {
        initEngine()
        job?.cancel()
        tts?.stop()
        _state.value = ReaderState(tabId = tabId, loading = true, speed = speed)
        ReaderService.start(App.ctx)
        job = AppScope.launch {
            var raw: String? = null
            var title = ""
            var sentences: List<String> = emptyList()
            // 页面可能刚完成跳转或正文懒加载，WebView 已经回调 onPageFinished 但 DOM 还在补内容。
            // 连续取三次，仍为空才真正报“没有正文”，避免误报。
            for (attempt in 0 until 3) {
                raw = try {
                    Tabs.evalJs(tabId, "window.__qfSkipCode=${skipCode};" + EXTRACTION_JS)
                } catch (_: Exception) { null }
                val parsed = extract(raw ?: "")
                title = parsed.first
                sentences = splitSentences(parsed.second)
                if (sentences.isNotEmpty()) break
                if (attempt < 2) kotlinx.coroutines.delay(900L)
            }
            val cur = _state.value
            if (cur.tabId != tabId) return@launch
            if (raw == null) {
                _state.value = cur.copy(loading = false, error = L("无法读取页面内容，请等待页面加载完成后重试"))
                return@launch
            }
            if (sentences.isEmpty()) {
                _state.value = cur.copy(loading = false, title = title, error = L("这个页面没有可朗读的正文"))
                return@launch
            }
            _state.value = ReaderState(
                tabId = tabId, title = title, sentences = sentences,
                loading = false, speed = speed, skipCode = skipCode,
            )
            speak(0)
        }
    }

    /** 网页选中文本里经常带字面量 \n、\r 或 HTML 空格，要当成空白而不是逐字读出来。 */
    private fun normalizeSpeech(raw: String): String {
        var s = raw
            .replace("\\r\\n", " ")
            .replace("\\n", " ")
            .replace("\\r", " ")
            .replace("\\t", " ")
            .replace("&nbsp;", " ")
            .replace("\u00a0", " ")
        s = s.replace(Regex("\\\\[nrt]"), " ")
        return s.replace(Regex("\\s+"), " ").trim().take(20000)
    }

    /** 网页划词条调用：直接把选中文字（或整段）交给 TTS，不重新抓整页。 */
    fun speakSelection(tabId: Int, text: String) {
        val clean = normalizeSpeech(text)
        if (clean.isEmpty()) return
        AppScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            initEngine()
            job?.cancel()
            job = null
            try { tts?.stop() } catch (_: Exception) {
            }
            _state.value = ReaderState(
                tabId = tabId,
                title = L("选中文字"),
                sentences = splitSentences(clean),
                loading = false,
                speed = speed,
                selection = true,
            )
            ReaderService.start(App.ctx)
            speak(0)
        }
    }

    /** 菜单“朗读选中文字”：从当前 WebView 取系统选区。 */
    fun readSelectionFromPage(tabId: Int) {
        AppScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val raw = try {
                Tabs.evalJs(tabId, "JSON.stringify(String(window.getSelection?window.getSelection():''))")
            } catch (_: Exception) { null }
            val text = runCatching {
                if (raw.isNullOrBlank() || raw == "null") "" else JSONObject("{\"v\":$raw}").optString("v")
            }.getOrDefault("")
            if (text.isBlank()) {
                com.qingfeng.browser.core.Toasts.show(L("请先在网页中选中要朗读的文字"))
                return@launch
            }
            speakSelection(tabId, text)
        }
    }

    /** 点击句子列表跳到某一句 */
    fun speakAt(index: Int) {
        val st = _state.value
        if (index !in st.sentences.indices) return
        initEngine()
        speak(index, 0)
        ReaderService.start(App.ctx)
    }

    /** 从头重新朗读当前内容（整页或选中文字） */
    fun restart() {
        val st = _state.value
        if (st.sentences.isEmpty()) return
        initEngine()
        speak(0)
        ReaderService.start(App.ctx)
    }

    private fun extract(raw: String): Pair<String, String> {
        var obj: JSONObject? = null
        try {
            obj = JSONObject(raw)
        } catch (_: Exception) {
        }
        if (obj == null) {
            // 结果被二次编码成字符串
            try {
                val s = JSONObject("{" + "\"v\":" + raw + "}").optString("v")
                obj = JSONObject(s)
            } catch (_: Exception) {
                return "" to ""
            }
        }
        val title = obj?.optString("title") ?: ""
        val arr = obj?.optJSONArray("paragraphs")
        val sb = StringBuilder()
        if (arr != null) for (i in 0 until arr.length()) {
            val p = arr.optString(i).trim()
            if (p.isNotEmpty()) sb.append(p).append('\n')
        }
        return title to sb.toString()
    }

    private val SENT_SPLIT = Regex("[^。！？!?\\n;；]+[。！？!?;；]*")

    /** 按中英文句末标点切分；过短的片段并入下一句 */
    fun splitSentences(text: String): List<String> {
        val raw = ArrayList<String>()
        for (m in SENT_SPLIT.findAll(text)) {
            val s = m.value.trim()
            if (s.isNotEmpty()) raw.add(s)
        }
        val out = ArrayList<String>()
        var buf = StringBuilder()
        for (s in raw) {
            if (buf.isNotEmpty()) buf.append(' ')
            buf.append(s)
            if (buf.length >= 6) {
                out.add(buf.toString())
                buf = StringBuilder()
            }
        }
        if (buf.isNotEmpty()) {
            if (out.isEmpty()) out.add(buf.toString()) else out[out.size - 1] = out[out.size - 1] + " " + buf
        }
        return out
    }

    private fun initEngine() {
        if (tts != null && ttsReady) return
        // 引擎曾经初始化失败/被系统回收后，不能继续用旧对象假装播放。
        if (tts != null && !ttsReady) {
            runCatching { tts?.shutdown() }
            tts = null
        }
        val c = ctx ?: return
        ttsReady = false
        val engine = TextToSpeech(c) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (!ttsReady) tts = null
            if (!ttsReady) {
                AppScope.launch {
                    _state.value = _state.value.copy(playing = false, error = L("语音引擎不可用，请在系统设置中安装文字转语音引擎"))
                }
            } else {
                try {
                    tts?.language = Locale.getDefault()
                } catch (_: Exception) {
                }
                if (_state.value.sentences.isNotEmpty() && !_state.value.playing) {
                    speak(_state.value.index, _state.value.charStart)
                }
            }
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { }
            override fun onDone(utteranceId: String?) {
                AppScope.launch {
                    val st = _state.value
                    if (!st.playing) return@launch
                    if (utteranceId == currentUtterId) advance()
                }
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId != currentUtterId) return
                val full = utterFullText
                val s = (utterBaseOffset + start).coerceIn(0, full.length)
                val e = (utterBaseOffset + end).coerceIn(s, full.length)
                lastRangeStart = s
                AppScope.launch {
                    if (utteranceId == currentUtterId && _state.value.index == utterIndex) {
                        _state.value = _state.value.copy(charStart = s, charEnd = e)
                    }
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId != null && utteranceId != currentUtterId) return
                AppScope.launch { _state.value = _state.value.copy(playing = false, error = L("朗读出错")) }
            }
        })
        tts = engine
    }

    private fun speak(index: Int, fromOffset: Int = 0) {
        val st = _state.value
        if (index !in st.sentences.indices) return
        val engine = tts
        if (engine == null || !ttsReady) {
            // 先别把状态改成“正在朗读”：没有真正出声时改成播放中，用户点暂停/继续会看起来卡死。
            _state.value = st.copy(index = index, playing = false, error = null)
            initEngine()
            return
        }
        val full = st.sentences[index]
        // 暂停后从上次 onRangeStart 的字符位置继续；没有 range 回调时退回整句开头。
        val offset = fromOffset.coerceIn(0, full.length)
        if (offset >= full.length) {
            advance()
            return
        }
        val text = if (offset > 0) full.substring(offset) else full
        try {
            // 先清空旧 id，避免 stop() 的回调把上一句当成正常读完而自动跳到下一句。
            currentUtterId = ""
            engine.stop()
            applyLanguage(engine, text)
            engine.setSpeechRate(speed)
            val params = android.os.Bundle()
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            utterFullText = full
            utterBaseOffset = offset
            utterIndex = index
            lastRangeStart = offset
            currentUtterId = "qf-$index-$offset-" + System.nanoTime()
            speakStartedMs = System.currentTimeMillis()
            speakStartOffset = offset
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, currentUtterId)
            if (result == TextToSpeech.ERROR) {
                ttsReady = false
                _state.value = st.copy(index = index, playing = false, error = L("朗读出错"))
            } else {
                _state.value = st.copy(
                    index = index, playing = true, error = null,
                    charStart = offset, charEnd = offset,
                )
                st.tabId?.let { highlight(it, full) }
            }
        } catch (e: Exception) {
            ttsReady = false
            _state.value = st.copy(index = index, playing = false, error = L("朗读出错"))
        }
    }

    /** 按当前句文字自动选择 TTS 语言，中英日韩俄阿等页面都能读。 */
    private fun applyLanguage(engine: TextToSpeech, text: String) {
        val locale = when {
            text.any { it in '\u3040'..'\u30ff' } -> Locale.JAPANESE
            text.any { it in '\uac00'..'\ud7af' } -> Locale.KOREAN
            text.any { it in '\u4e00'..'\u9fff' } -> Locale.CHINESE
            text.any { it in '\u0400'..'\u04ff' } -> Locale("ru", "RU")
            text.any { it in '\u0600'..'\u06ff' } -> Locale("ar", "SA")
            text.any { it.isLetter() } -> Locale.ENGLISH
            else -> Locale.getDefault()
        }
        try {
            val r = engine.setLanguage(locale)
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.setLanguage(Locale.getDefault())
            }
        } catch (_: Exception) {
        }
    }

    private fun advance() {
        val st = _state.value
        if (st.index + 1 < st.sentences.size) speak(st.index + 1, 0)
        else _state.value = st.copy(playing = false)
    }

    fun pause() {
        // 记录暂停时的字符位置；resume 从这里继续，而不是把整句从头再读一遍。
        val st = _state.value
        val full = st.sentences.getOrNull(st.index) ?: ""
        val exact = st.charStart.coerceIn(0, full.length)
        // 个别 TTS 引擎不回调 onRangeStart，此时按已播放时长估算字符位置，避免“继续”又从整句开头读。
        val estimate = if (full.isNotEmpty() && st.playing && speakStartedMs > 0L) {
            val elapsed = ((System.currentTimeMillis() - speakStartedMs).coerceAtLeast(0L) / 1000f)
            (speakStartOffset + (elapsed * speed * 6f).toInt()).coerceIn(speakStartOffset, full.length)
        } else 0
        val at = if (exact > speakStartOffset) exact else maxOf(exact, estimate)
        currentUtterId = ""
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        _state.value = st.copy(playing = false, charStart = at, charEnd = at)
    }

    fun resume() {
        val st = _state.value
        if (st.sentences.isEmpty()) return
        val full = st.sentences.getOrNull(st.index) ?: return
        if (st.charStart >= full.length) {
            if (st.index + 1 < st.sentences.size) speak(st.index + 1, 0) else _state.value = st.copy(playing = false)
        } else {
            speak(st.index, st.charStart)
        }
    }

    fun toggle() {
        if (_state.value.playing) pause() else resume()
    }

    fun next() {
        val st = _state.value
        if (st.sentences.isEmpty()) return
        if (st.index + 1 < st.sentences.size) speak(st.index + 1, 0) else _state.value = st.copy(playing = false)
    }

    fun prev() {
        val st = _state.value
        if (st.sentences.isEmpty()) return
        speak((st.index - 1).coerceAtLeast(0), 0)
    }

    /** 停止并释放语音引擎 */
    fun stop() {
        currentUtterId = ""
        job?.cancel()
        job = null
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        ttsReady = false
        _state.value.tabId?.let { clearHighlight(it) }
        _state.value = ReaderState(speed = speed)
        ReaderService.finish(App.ctx)
    }

    /** 用 CSS Custom Highlight API 在网页上高亮当前句；不改 DOM，避免破坏站点。 */
    private fun highlight(tabId: Int, text: String) {
        AppScope.launch {
            runCatching {
                val js = """
(function(t){
  try{
    if(!t||!window.CSS||!CSS.highlights||!window.Highlight)return;
    if(!document.getElementById('qf-reader-hl-style')){
      var st=document.createElement('style');st.id='qf-reader-hl-style';
      st.textContent='::highlight(qf-reader){background-color:rgba(47,107,255,.32);color:inherit;}';
      (document.head||document.documentElement).appendChild(st);
    }
    CSS.highlights.delete('qf-reader');
    var target=t.trim();if(!target)return;
    var probes=[target,target.slice(0,Math.min(48,target.length))];
    var walker=document.createTreeWalker(document.body||document.documentElement,NodeFilter.SHOW_TEXT,{acceptNode:function(n){
      var p=n.parentElement;if(!p)return NodeFilter.FILTER_REJECT;
      if(p.closest('script,style,noscript,textarea,input'))return NodeFilter.FILTER_REJECT;
      return n.data&&n.data.trim()?NodeFilter.FILTER_ACCEPT:NodeFilter.FILTER_REJECT;
    }});
    var node=null,idx=-1,use='';
    outer:for(var q=0;q<probes.length;q++){
      var probe=probes[q];if(!probe)continue;
      walker.currentNode=document.body||document.documentElement;
      while((node=walker.nextNode())){
        var i=node.data.indexOf(probe);
        if(i>=0){idx=i;use=probe;break outer;}
      }
    }
    if(idx<0||!node)return;
    var r=document.createRange();r.setStart(node,idx);r.setEnd(node,Math.min(node.data.length,idx+use.length));
    CSS.highlights.set('qf-reader',new Highlight(r));
    var rect=r.getBoundingClientRect();
    if(rect.top<70||rect.bottom>window.innerHeight-90)r.startContainer.parentElement.scrollIntoView({block:'center',behavior:'smooth'});
  }catch(e){}
})( ${org.json.JSONObject.quote(text)} )
""".trimIndent()
                Tabs.evalJs(tabId, js)
            }
        }
    }

    private fun clearHighlight(tabId: Int) {
        AppScope.launch {
            runCatching {
                Tabs.evalJs(tabId, "try{if(window.CSS&&CSS.highlights)CSS.highlights.delete('qf-reader')}catch(e){}")
            }
        }
    }

    /** 当前句子的通知文案（最多 60 字） */
    fun notificationText(): String {
        val st = _state.value
        return if (st.index in st.sentences.indices) st.sentences[st.index].take(60) else ""
    }
}
