(function () {
  if (window.__qfBridgeReady || !window.QfNative) return;
  window.__qfBridgeReady = true;
  var seq = 0;
  var waiting = {};

  window.__qfCallback = function (id, ok, data) {
    var item = waiting[id];
    if (!item) return;
    delete waiting[id];
    var value = data;
    if (typeof data === 'string') {
      try { value = JSON.parse(data); } catch (e) { value = data; }
    }
    if (ok) item.resolve(value);
    else item.reject(new Error(value && value.message ? value.message : String(value || '原生调用失败')));
  };

  function call(method, params, callback) {
    var id = 'qf' + (++seq) + '_' + Date.now();
    var payload = JSON.stringify(params || {});
    var promise = new Promise(function (resolve, reject) {
      waiting[id] = { resolve: resolve, reject: reject };
    });
    if (typeof callback === 'function') {
      promise.then(function (v) { callback(v, null); }, function (e) { callback(null, e); });
    }
    try {
      window.QfNative.call(method, payload, id);
    } catch (e) {
      var w = waiting[id];
      delete waiting[id];
      if (w) w.reject(e);
    }
    return promise;
  }

  var Qf = {
    version: 1,
    config: window.QF_CONFIG || {},
    call: call,
    toast: function (text) { return call('toast', { text: String(text == null ? '' : text) }); },
    vibrate: function (ms) { return call('vibrate', { ms: ms || 80 }); },
    battery: function () { return call('battery', {}); },
    device: function () { return call('device', {}); },
    clipboardGet: function () { return call('clipboardGet', {}); },
    clipboardSet: function (text) { return call('clipboardSet', { text: String(text == null ? '' : text) }); },
    share: function (text, title) { return call('share', { text: String(text == null ? '' : text), title: title || '' }); },
    openSettings: function () { return call('openSettings', {}); },
    openUrl: function (url) { return call('openUrl', { url: String(url || '') }); },
    notify: function (title, body, tag) { return call('notify', { title: String(title || ''), body: String(body || ''), tag: String(tag || '') }); },
    sendAgentNotification: function (opts) {
      opts = opts || {};
      return call('sendAgentNotification', opts);
    },
    updateNotification: function (opts) {
      opts = opts || {};
      return call('updateNotification', opts);
    },
    cancelNotification: function (tag) { return call('cancelNotification', { tag: String(tag || '') }); },
    setBadge: function (count) { return call('setBadge', { count: Number(count) || 0 }); },
    requestNotificationPermission: function () { return call('requestNotificationPermission', {}); },
    tts: function (text, opts) { return call('tts', { text: String(text == null ? '' : text), rate: (opts && opts.rate) || 1, pitch: (opts && opts.pitch) || 1 }); },
    stopTts: function () { return call('stopTts', {}); },
    copyText: function (text) { return call('clipboardSet', { text: String(text == null ? '' : text) }); },
    copyCurrentUrl: function () { return call('copyCurrentUrl', {}); },
    getSharedContent: function () { return call('getSharedContent', {}); },
    network: function () { return call('network', {}); },
    mediaState: function (state) { return call('mediaState', state || {}); },
    mediaStop: function () { return call('mediaStop', {}); },
    biometricAuth: function (reason) { return call('biometricAuth', { reason: String(reason || '验证身份') }); },
    screenshot: function () { return call('screenshot', {}); },
    setPageStyle: function (style) { return call('setPageStyle', style || {}); },
    setKeepScreenOn: function (on) { return call('setKeepScreenOn', { on: !!on }); },
    openBatterySettings: function () { return call('openBatterySettings', {}); },
    systemInfo: function () { return call('systemInfo', {}); },
    getLocation: function () { return call('getLocation', {}); },
    pickImage: function () { return call('pickImage', {}); },
    takePhoto: function () { return call('takePhoto', {}); },
    pickFile: function () { return call('pickFile', {}); },
    saveImage: function (base64, name) { return call('saveImageBase64', { base64: base64, name: name || '' }); },
    saveFile: function (base64, name, mime) { return call('saveFileBase64', { base64: base64, name: name || '', mime: mime || 'application/octet-stream' }); },
    corsFetch: function (url, method, headers, body) { return call('corsFetch', { url: url, method: method || 'GET', headers: headers || {}, body: body || '' }); },
    imageFetch: function (url, referer) { return call('imageFetch', { url: url, referer: referer || '' }); },
    base64Decode: function (s) { try { return decodeURIComponent(escape(atob(String(s || '')))); } catch (e) { return ''; } },
    base64Encode: function (s) { try { return btoa(unescape(encodeURIComponent(String(s || '')))); } catch (e) { return ''; } },
    startRecord: function () { return call('startRecord', {}); },
    stopRecord: function () { return call('stopRecord', {}); },
    sqliteExec: function (sql) { return call('sqliteExec', { sql: sql }); },
    sqliteQuery: function (sql) { return call('sqliteQuery', { sql: sql }); },
    fileRead: function (path) { return call('fileRead', { path: path }); },
    fileWrite: function (path, base64) { return call('fileWrite', { path: path, content: base64 }); },
    installApk: function (path) { return call('installApk', { path: path }); },
    pickContact: function () { return call('pickContact', {}); },
    contacts: function () { return call('contacts', {}); },
    sendSms: function (phone, text) { return call('sendSms', { phone: String(phone || ''), text: String(text == null ? '' : text) }); },
    readSms: function (limit) { return call('readSms', { limit: limit || 30 }); },
    call: function (phone) { return call('call', { phone: String(phone || '') }); },
    addCalendar: function (title, begin, end, description, location) {
      return call('addCalendar', { title: title || '新日程', begin: begin || 0, end: end || 0,
        description: description || '', location: location || '' });
    },
    calendars: function () { return call('calendars', {}); },
    sensors: function () { return call('sensors', {}); },
    bluetooth: function () { return call('bluetooth', {}); },
    nfc: function () { return call('nfc', {}); },
    accounts: function () { return call('accounts', {}); },
    createShortcut: function () { return call('createShortcut', {}); },
    createWidget: function () { return call('createWidget', {}); },
    requestPermissions: function (list) { return call('requestPermissions', { permissions: list || [] }); }
  };

  // ---- 扩展网络能力（设备/浏览器伪装、剪贴板、分享、CORS、Blob 下载）----
  (function () {
    var c = window.QF_CONFIG || {};
    try {
      if (c.ua) {
        Object.defineProperty(navigator, 'userAgent', { get: function () { return c.ua; }, configurable: true });
        Object.defineProperty(navigator, 'appVersion', { get: function () { return c.ua.replace(/^Mozilla\//, ''); }, configurable: true });
        Object.defineProperty(navigator, 'vendor', { get: function () { return /Safari|iPhone|iPad/.test(c.ua) ? 'Apple Computer, Inc.' : 'Google Inc.'; }, configurable: true });
        Object.defineProperty(navigator, 'platform', { get: function () { return /iPhone|iPad/.test(c.ua) ? 'iPhone' : (/Windows/.test(c.ua) ? 'Win32' : 'Linux armv8l'); }, configurable: true });
      }
      if (c.deviceWidth) {
        Object.defineProperty(screen, 'width', { get: function () { return c.deviceWidth; }, configurable: true });
        Object.defineProperty(screen, 'availWidth', { get: function () { return c.deviceWidth; }, configurable: true });
      }
      if (c.deviceHeight) {
        Object.defineProperty(screen, 'height', { get: function () { return c.deviceHeight; }, configurable: true });
        Object.defineProperty(screen, 'availHeight', { get: function () { return c.deviceHeight; }, configurable: true });
      }
      if (c.deviceDpr) {
        Object.defineProperty(window, 'devicePixelRatio', { get: function () { return c.deviceDpr; }, configurable: true });
      }
    } catch (e) {}
    if (c.clipboardBridge && navigator.clipboard) {
      try {
        navigator.clipboard.readText = function () { return Qf.clipboardGet(); };
        navigator.clipboard.writeText = function (t) { return Qf.clipboardSet(String(t == null ? '' : t)); };
      } catch (e) {}
    }
    if (c.webShare) {
      try {
        if (!navigator.share) navigator.share = function (d) {
          d = d || {};
          return Qf.share(String(d.text || d.url || ''), String(d.title || ''));
        };
      } catch (e) {}
    }
    if (c.imageRepair && document.addEventListener) {
      document.addEventListener('error', function (ev) {
        try {
          var img = ev.target;
          if (!img || img.tagName !== 'IMG' || img.__qfFix) return;
          var src = img.currentSrc || img.src || '';
          if (!/^https?:/i.test(src)) return;
          img.__qfFix = 1;
          Qf.imageFetch(src, location.href).then(function (r) {
            if (r && r.base64) img.src = 'data:' + (r.mime || 'image/jpeg') + ';base64,' + r.base64;
          }).catch(function () {});
        } catch (e) {}
      }, true);
    }
    if (c.blobDownload && document.addEventListener) {
      document.addEventListener('click', function (ev) {
        try {
          var a = ev.target && ev.target.closest ? ev.target.closest('a') : null;
          if (!a) return;
          var href = a.href || '';
          if (href.indexOf('blob:') !== 0) return;
          ev.preventDefault();
          fetch(href).then(function (r) { return r.blob(); }).then(function (b) {
            var fr = new FileReader();
            fr.onload = function () {
              var raw = String(fr.result || '');
              var comma = raw.indexOf(',');
              if (comma >= 0) raw = raw.substring(comma + 1);
              Qf.saveFile(raw, a.download || '下载文件', b.type || 'application/octet-stream');
            };
            fr.readAsDataURL(b);
          });
        } catch (e) {}
      }, true);
    }
    if (c.corsBypass && window.fetch && Qf.call) {
      var nativeFetch = window.fetch;
      window.fetch = function (input, init) {
        try {
          var u = typeof input === 'string' ? input : (input && input.url) || '';
          var abs = new URL(u, location.href);
          if (abs.origin === location.origin) return nativeFetch.apply(this, arguments);
          init = init || {};
          var hs = {};
          if (init.headers && init.headers.forEach) init.headers.forEach(function (v, k) { hs[k] = v; });
          else if (init.headers) for (var k in init.headers) hs[k] = init.headers[k];
          var body = init.body;
          if (body && typeof body !== 'string') return nativeFetch.apply(this, arguments);
          return Qf.call('corsFetch', { url: abs.href, method: init.method || 'GET', headers: hs, body: body || '' }).then(function (r) {
            var opts = { status: r.status || 200, headers: r.headers || {} };
            if (r.base64) {
              var bin = atob(r.body || '');
              var arr = new Uint8Array(bin.length);
              for (var i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i);
              return new Response(arr, opts);
            }
            return new Response(r.body || '', opts);
          });
        } catch (e) { return nativeFetch.apply(this, arguments); }
      };
    }
    if (!c.base64Decode) { try { delete Qf.base64Decode; delete Qf.base64Encode; } catch (e) {} }
  })();

  // ---- 电话/短信硬拦截 ----
  // 打包壳默认不允许网页把普通按钮写成 tel:/sms: 后直接弹拨号/短信。
  // 系统 WebView 对自定义 scheme 有时不会走 shouldOverrideUrlLoading，必须从页面侧再兜一层。
  (function () {
    function isPhone(u) { return /^(tel|sms):/i.test(String(u || '').trim()); }
    try {
      document.addEventListener('click', function (e) {
        try {
          var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
          if (a && isPhone(a.getAttribute('href'))) {
            e.preventDefault(); e.stopPropagation();
            Qf.toast('已阻止跳转电话/短信');
          }
        } catch (x) {}
      }, true);
      var open = window.open;
      window.open = function (u) {
        if (isPhone(u)) { Qf.toast('已阻止跳转电话/短信'); return null; }
        return open.apply(window, arguments);
      };
      try {
        var assign = location.assign.bind(location);
        var replace = location.replace.bind(location);
        location.assign = function (u) { if (isPhone(u)) { Qf.toast('已阻止跳转电话/短信'); return; } assign(u); };
        location.replace = function (u) { if (isPhone(u)) { Qf.toast('已阻止跳转电话/短信'); return; } replace(u); };
      } catch (x) {}
    } catch (x) {}
  })();

  // 兼容一些网页常用的第三方桥接命名
  window.Qf = Qf;
  window.QfBridge = Qf;
  window.CatNative = Qf;
  window.QfNativeBridge = Qf;
  if (!window.androidBridge) window.androidBridge = Qf;
  window.dispatchEvent(new Event('qfbridge'));
})();
