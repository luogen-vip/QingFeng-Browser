(function () {
  if (window.__qfEnhanced) return;
  window.__qfEnhanced = 1;
  var Q = window.Qf;
  if (!Q) return;

  // 页面级能力开关。网页可以改 Qf.pagePrefs，原生也可以后续写入 QF_CONFIG 覆盖。
  var prefs = window.QfPagePrefs = {
    mediaSession: true,
    playbackMemory: true,
    audioFade: false,
    formDraft: true,
    inputTrim: true,
    enterFallback: true,
    doubleTapTop: true,
    autoScrollBottom: false,
    autoScrollThreshold: 120,
    blockSensors: false,
    webrtcGuard: false,
    blockFixedOverlay: false,
    preventAutoFocus: false
  };
  try { Object.assign(prefs, (window.QF_CONFIG || {}).pagePrefs || {}); } catch (e) {}

  function lsGet(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
  function lsSet(k, v) { try { localStorage.setItem(k, v); } catch (e) {} }
  function lsDel(k) { try { localStorage.removeItem(k); } catch (e) {} }

  // ---------- MediaSession + 播放记忆 + 音频淡入淡出 ----------
  var mediaEl = null;
  var mediaTimer = 0;
  var fading = 0;

  function pickMedia() {
    var list = document.querySelectorAll('video,audio');
    var best = null;
    for (var i = 0; i < list.length; i++) {
      var m = list[i];
      if (!m) continue;
      if (!best || (!best.currentTime && m.currentTime) || (m.duration > (best.duration || 0))) best = m;
    }
    return best;
  }

  function mediaKey(m) {
    try {
      return 'qf-media:' + location.pathname + ':' + (m.currentSrc || m.src || '').slice(0, 300);
    } catch (e) { return 'qf-media:' + location.pathname; }
  }

  function reportMedia(force) {
    if (!prefs.mediaSession) return;
    var m = mediaEl || pickMedia();
    if (!m) return;
    mediaEl = m;
    var data = {
      playing: !m.paused && !m.ended,
      title: document.title || location.hostname,
      artist: (m.getAttribute('aria-label') || m.title || location.hostname || ''),
      album: location.hostname || '',
      position: Math.round((m.currentTime || 0) * 1000),
      duration: isFinite(m.duration) ? Math.round(m.duration * 1000) : 0
    };
    try { Q.mediaState(data); } catch (e) {}
  }

  function bindMedia(m) {
    if (!m || m.__qfMediaBound) return;
    m.__qfMediaBound = 1;
    mediaEl = m;
    var saved = prefs.playbackMemory ? parseFloat(lsGet(mediaKey(m)) || '0') : 0;
    if (saved > 1 && (!isFinite(m.duration) || saved < m.duration - 2)) {
      try { m.currentTime = saved; } catch (e) {}
    }
    function save() {
      if (!prefs.playbackMemory) return;
      try { lsSet(mediaKey(m), String(m.currentTime || 0)); } catch (e) {}
    }
    ['play', 'pause', 'ended', 'timeupdate', 'loadedmetadata', 'volumechange', 'seeked'].forEach(function (ev) {
      m.addEventListener(ev, function () {
        if (ev === 'timeupdate') save();
        else reportMedia(true);
      }, { passive: true });
    });
    m.addEventListener('play', function () {
      if (prefs.audioFade) fadeTo(m, 1, 260);
      reportMedia(true);
    });
    m.addEventListener('pause', function () {
      if (prefs.audioFade && !m.ended) fadeTo(m, 0, 220, function () { try { m.volume = 1; } catch (e) {} });
      reportMedia(true);
    });
    m.addEventListener('ended', function () {
      if (prefs.playbackMemory) lsDel(mediaKey(m));
      reportMedia(true);
    });
    reportMedia(true);
    clearInterval(mediaTimer);
    mediaTimer = setInterval(function () { if (!m.paused) reportMedia(false); }, 3000);
  }

  function fadeTo(m, target, ms, done) {
    try {
      var from = typeof m.volume === 'number' ? m.volume : 1;
      var start = Date.now();
      var token = ++fading;
      (function step() {
        if (token !== fading) return;
        var p = Math.min(1, (Date.now() - start) / Math.max(1, ms));
        m.volume = Math.max(0, Math.min(1, from + (target - from) * p));
        if (p < 1) requestAnimationFrame(step);
        else if (done) done();
      })();
    } catch (e) { if (done) done(); }
  }

  function scanMedia() {
    var m = pickMedia();
    if (m) bindMedia(m);
  }
  scanMedia();
  setInterval(scanMedia, 2500);

  window.__qfMediaCommand = function (cmd) {
    var m = mediaEl || pickMedia();
    if (!m) return;
    try {
      if (cmd === 'play') { m.play(); }
      else if (cmd === 'pause') { m.pause(); }
      else if (cmd === 'stop') { m.pause(); m.currentTime = 0; }
      else if (cmd === 'next') {
        var next = m.closest && m.closest('[data-qf-media]');
        if (next && next.nextElementSibling) var ne=next.nextElementSibling.querySelector('video,audio');if(ne)ne.play();
      } else if (cmd === 'prev') {
        var prev = m.closest && m.closest('[data-qf-media]');
        if (prev && prev.previousElementSibling) var pe=prev.previousElementSibling.querySelector('video,audio');if(pe)pe.play();
      } else if (cmd.indexOf('seek:') === 0) {
        var pos = parseFloat(cmd.slice(5));
        if (isFinite(pos)) m.currentTime = pos / 1000;
      }
      reportMedia(true);
    } catch (e) {}
  };

  // ---------- 表单草稿 + 输入框保护 ----------
  var draftKey = 'qf-draft:' + location.pathname;
  var draftTimer = 0;
  function collectForm() {
    var out = [];
    var nodes = document.querySelectorAll('input,textarea,[contenteditable="true"]');
    for (var i = 0; i < nodes.length && out.length < 80; i++) {
      var n = nodes[i];
      if (!n || n.type === 'password' || n.type === 'hidden') continue;
      if (n.type === 'checkbox' || n.type === 'radio') {
        if (n.checked) out.push({ t: 'c', i: i, v: 1 });
        continue;
      }
      if (n.isContentEditable) {
        var txt = (n.innerText || '').trim();
        if (txt) out.push({ t: 'e', i: i, v: txt.slice(0, 2000) });
      } else if (typeof n.value === 'string' && n.value.trim()) {
        out.push({ t: 'v', i: i, v: n.value.slice(0, 2000) });
      }
    }
    return out;
  }
  function saveDraft() {
    if (!prefs.formDraft) return;
    try {
      var d = collectForm();
      if (d.length) lsSet(draftKey, JSON.stringify({ at: Date.now(), items: d }));
      else lsDel(draftKey);
    } catch (e) {}
  }
  function restoreDraft() {
    if (!prefs.formDraft) return;
    try {
      var raw = lsGet(draftKey);
      if (!raw) return;
      var o = JSON.parse(raw);
      if (!o || !o.items || Date.now() - o.at > 7 * 24 * 3600 * 1000) { lsDel(draftKey); return; }
      var nodes = document.querySelectorAll('input,textarea,[contenteditable="true"]');
      for (var j = 0; j < o.items.length; j++) {
        var it = o.items[j], n = nodes[it.i];
        if (!n) continue;
        if (it.t === 'c' && !n.checked) n.checked = true;
        else if (it.t === 'e' && !(n.innerText || '').trim()) n.innerText = it.v;
        else if (it.t === 'v' && !n.value) n.value = it.v;
      }
    } catch (e) {}
  }
  function hookDraft() {
    if (!prefs.formDraft) return;
    restoreDraft();
    setInterval(saveDraft, 2000);
    document.addEventListener('visibilitychange', function () { if (document.hidden) saveDraft(); }, { passive: true });
    window.addEventListener('pagehide', saveDraft, { passive: true });
    window.addEventListener('beforeunload', saveDraft, { passive: true });
    document.addEventListener('submit', function () { setTimeout(function () { lsDel(draftKey); }, 500); }, true);
  }

  function trimInputs() {
    if (!prefs.inputTrim) return;
    document.addEventListener('submit', function (e) {
      try {
        var form = e.target;
        if (!form || !form.querySelectorAll) return;
        form.querySelectorAll('input[type=text],input[type=search],input:not([type]),textarea').forEach(function (n) {
          if (typeof n.value === 'string') n.value = n.value.replace(/^\s+|\s+$/g, '');
        });
      } catch (x) {}
    }, true);
  }

  function enterFallback() {
    if (!prefs.enterFallback) return;
    document.addEventListener('keydown', function (e) {
      if (e.key !== 'Enter' || e.isComposing) return;
      var t = e.target;
      if (!t || !/^(INPUT|TEXTAREA)$/.test(t.tagName)) return;
      if (t.tagName === 'TEXTAREA' && !e.ctrlKey && !e.metaKey) return;
      var form = t.form;
      if (form && !form.__qfSubmitting) {
        var hasSubmit = form.querySelector('button[type=submit],input[type=submit]');
        if (!hasSubmit) {
          e.preventDefault();
          form.__qfSubmitting = 1;
          try { form.requestSubmit ? form.requestSubmit() : form.submit(); } catch (x) {}
          setTimeout(function () { form.__qfSubmitting = 0; }, 300);
        }
      }
    }, true);
  }

  // ---------- 自动滚动到底部 / 双击回顶 ----------
  var lastScroll = 0;
  window.addEventListener('scroll', function () {
    lastScroll = window.scrollY || document.documentElement.scrollTop || 0;
  }, { passive: true });

  function maybeAutoScroll() {
    if (!prefs.autoScrollBottom) return;
    try {
      var doc = document.documentElement;
      var max = Math.max(0, (doc.scrollHeight || 0) - window.innerHeight);
      if (!max) return;
      if (max - lastScroll <= prefs.autoScrollThreshold) window.scrollTo(0, max);
    } catch (e) {}
  }
  setInterval(maybeAutoScroll, 1500);

  function doubleTapTop() {
    if (!prefs.doubleTapTop) return;
    var last = 0, x = 0, y = 0;
    document.addEventListener('touchstart', function (e) {
      if (!e.touches || e.touches.length !== 1) return;
      var t = e.touches[0], now = Date.now();
      if (now - last < 320 && Math.abs(t.clientX - x) < 40 && Math.abs(t.clientY - y) < 40) {
        var target = e.target;
        if (target && (target.closest('a,button,input,textarea,select,[contenteditable="true"]'))) return;
        window.scrollTo({ top: 0, behavior: 'smooth' });
      }
      last = now; x = t.clientX; y = t.clientY;
    }, { passive: true });
  }

  // ---------- 传感器 / WebRTC / 悬浮遮罩 ----------
  if (prefs.blockSensors) {
    try {
      ['DeviceOrientationEvent', 'DeviceMotionEvent'].forEach(function (n) {
        if (window[n]) Object.defineProperty(window, n, { value: undefined, configurable: true });
      });
    } catch (e) {}
  }
  if (prefs.webrtcGuard && window.RTCPeerConnection) {
    try {
      var NativeRTC = window.RTCPeerConnection;
      window.RTCPeerConnection = function (cfg, con) {
        cfg = cfg || {};
        cfg.iceTransportPolicy = 'relay';
        return new NativeRTC(cfg, con);
      };
      window.RTCPeerConnection.prototype = NativeRTC.prototype;
    } catch (e) {}
  }
  function scanFixedOverlay() {
    if (!prefs.blockFixedOverlay) return;
    try {
      document.querySelectorAll('body *').forEach(function (el) {
        var cs = getComputedStyle(el);
        if (cs.position !== 'fixed' && cs.position !== 'sticky') return;
        var r = el.getBoundingClientRect();
        if (r.width >= innerWidth * 0.9 && r.height >= innerHeight * 0.55 && cs.zIndex !== 'auto') {
          if (el.querySelector('video,iframe') || el.id === 'qf-fit') return;
          el.style.display = 'none';
        }
      });
    } catch (e) {}
  }
  setInterval(scanFixedOverlay, 4000);

  // ---------- 上传进度 ----------
  function hookUpload() {
    try {
      var XP = XMLHttpRequest.prototype;
      var open = XP.open, send = XP.send;
      XP.open = function (m, u) { this.__qfUrl = String(u || ''); return open.apply(this, arguments); };
      XP.send = function () {
        var xhr = this;
        try {
          if (xhr.upload && prefs.uploadProgress !== false) {
            xhr.upload.addEventListener('progress', function (e) {
              if (!e.lengthComputable) return;
              var pct = Math.round(e.loaded * 100 / e.total);
              try { Q.updateNotification({ tag: 'upload:' + xhr.__qfUrl.slice(0, 120), title: '上传中', body: xhr.__qfUrl.slice(0, 160), channel: 'task', progress: pct, ongoing: pct < 100 }); } catch (x) {}
            }, { passive: true });
          }
        } catch (e) {}
        return send.apply(this, arguments);
      };
    } catch (e) {}
  }
  hookUpload();

  // ---------- 自动聚焦开关 ----------
  if (prefs.preventAutoFocus) {
    function blurOnce() {
      var a = document.activeElement;
      if (a && /^(INPUT|TEXTAREA)$/.test(a.tagName)) a.blur();
    }
    setTimeout(blurOnce, 0);
    setTimeout(blurOnce, 400);
  }

  // ---------- 初始化 ----------
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', function () {
      hookDraft(); trimInputs(); enterFallback(); doubleTapTop();
    }, { once: true });
  } else {
    hookDraft(); trimInputs(); enterFallback(); doubleTapTop();
  }
})();
