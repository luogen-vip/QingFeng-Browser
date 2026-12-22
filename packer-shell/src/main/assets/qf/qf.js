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
    notify: function (title, body) { return call('notify', { title: String(title || ''), body: String(body || '') }); },
    getLocation: function () { return call('getLocation', {}); },
    pickImage: function () { return call('pickImage', {}); },
    takePhoto: function () { return call('takePhoto', {}); },
    pickFile: function () { return call('pickFile', {}); },
    saveImage: function (base64, name) { return call('saveImageBase64', { base64: base64, name: name || '' }); },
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

  // 兼容一些网页常用的第三方桥接命名
  window.Qf = Qf;
  window.QfBridge = Qf;
  window.CatNative = Qf;
  window.QfNativeBridge = Qf;
  window.dispatchEvent(new Event('qfbridge'));
})();
