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
    private var ctx: Context? = null
    private var job: kotlinx.coroutines.Job? = null

    var speed: Float = 1.0f
        private set

    /** 页面正文提取：按可读性给 <p> 的祖先容器打分 */
    val EXTRACTION_JS = """
(function(){
  var all=document.querySelectorAll('p,pre,blockquote,h1,h2,h3,li');
  var scores={},nodes={};
  for(var i=0;i<all.length;i++){
    var el=all[i],t=(el.innerText||'').trim();
    if(!t||t.length<20||el.closest('script,style,noscript,nav,footer,header,aside,form'))continue;
    var pts=t.length+el.querySelectorAll('a').length*0-20*(el.getElementsByTagName('a').length>t.length/25?1:0);
    var p=el.parentElement,g=el.parentElement&&el.parentElement.parentElement;
    if(p){scores[p]= (scores[p]||0)+pts; if(!nodes[p])nodes[p]=[];nodes[p].push(t);}
    if(g){scores[g]= (scores[g]||0)+pts*0.5;}
    if(el.tagName!=='P'){var s=el.textContent||'';if(!s||s.length<4)continue;}
  }
  var best=null,bs=0;
  for(var k in scores){if(scores[k]>bs){bs=scores[k];best=k;}}
  var paras=[];
  // 打分最高的可能是 <p> 的祖父容器，nodes 里不一定有它的正文；取不到时走下面的兜底。
  if(best&&bs>=40&&nodes[best]&&nodes[best].length){paras=nodes[best];}
  else{
    var body=document.body?document.body:document.documentElement;
    var els=body.querySelectorAll('p,h1,h2,h3,li');
    for(var j=0;j<els.length;j++){var e=els[j],tx=(e.innerText||'').replace(/\s+/g,' ').trim();if(tx.length>=2&&!e.closest('script,style,noscript'))paras.push(tx);}
  }
  var out=[],seen={};
  for(var m=0;m<paras.length;m++){var s2=paras[m].replace(/\s+/g,' ').trim();if(s2&&!seen[s2]){seen[s2]=1;out.push(s2);}}
  var total=0; for(var q=0;q<out.length;q++) total+=out[q].length;
  if(out.length===0 || total<80){
    // 兜底：有些站点不用 p/div 正文，直接读 body 的可见文本，保证页面上有字就能读。
    var body=document.body?document.body:document.documentElement;
    var raw=(body.innerText||body.textContent||'').split(/\n+/);
    out=[];
    for(var n=0;n<raw.length;n++){var t2=raw[n].replace(/\s+/g,' ').trim();if(t2.length>=2)out.push(t2);}
  }
  return {title:document.title||'',paragraphs:out.slice(0,4000)};
})()
""".trimIndent()

    fun init(context: Context) {
        ctx = context.applicationContext
        speed = context.getSharedPreferences("reader", Context.MODE_PRIVATE).getFloat("speed", 1.0f)
        _state.value = _state.value.copy(speed = speed)
    }

    fun setSpeed(v: Float) {
        speed = v
        _state.value = _state.value.copy(speed = v)
        ctx?.getSharedPreferences("reader", Context.MODE_PRIVATE)?.edit()?.putFloat("speed", v)?.apply()
        // 正在朗读时立即用新语速重读当前句；暂停时只更新状态，下一句自然生效。
        if (_state.value.playing) speak(_state.value.index)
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
                raw = try { Tabs.evalJs(tabId, EXTRACTION_JS) } catch (_: Exception) { null }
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
            _state.value = ReaderState(tabId = tabId, title = title, sentences = sentences, loading = false, speed = speed)
            speak(0)
        }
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
                if (_state.value.sentences.isNotEmpty() && !_state.value.playing) speak(_state.value.index)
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
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                AppScope.launch { _state.value = _state.value.copy(playing = false, error = L("朗读出错")) }
            }
        })
        tts = engine
    }

    private fun speak(index: Int) {
        val st = _state.value
        if (index !in st.sentences.indices) return
        val engine = tts
        if (engine == null || !ttsReady) {
            // 先别把状态改成“正在朗读”：没有真正出声时改成播放中，用户点暂停/继续会看起来卡死。
            _state.value = st.copy(index = index, playing = false, error = null)
            initEngine()
            return
        }
        try {
            engine.stop()
            applyLanguage(engine, st.sentences[index])
            engine.setSpeechRate(speed)
            val params = android.os.Bundle()
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            currentUtterId = "qf-$index-" + System.nanoTime()
            val result = engine.speak(st.sentences[index], TextToSpeech.QUEUE_FLUSH, params, currentUtterId)
            if (result == TextToSpeech.ERROR) {
                ttsReady = false
                _state.value = st.copy(index = index, playing = false, error = L("朗读出错"))
            } else {
                _state.value = st.copy(index = index, playing = true, error = null)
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
        if (st.index + 1 < st.sentences.size) speak(st.index + 1)
        else _state.value = st.copy(playing = false)
    }

    fun pause() {
        currentUtterId = ""
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(playing = false)
    }

    fun resume() {
        if (_state.value.sentences.isEmpty()) return
        speak(_state.value.index)
    }

    fun toggle() {
        if (_state.value.playing) pause() else resume()
    }

    fun next() {
        val st = _state.value
        if (st.sentences.isEmpty()) return
        if (st.index + 1 < st.sentences.size) speak(st.index + 1) else _state.value = st.copy(playing = false)
    }

    fun prev() {
        val st = _state.value
        if (st.sentences.isEmpty()) return
        speak((st.index - 1).coerceAtLeast(0))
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
        _state.value = ReaderState(speed = speed)
        ReaderService.finish(App.ctx)
    }

    /** 当前句子的通知文案（最多 60 字） */
    fun notificationText(): String {
        val st = _state.value
        return if (st.index in st.sentences.indices) st.sentences[st.index].take(60) else ""
    }
}
