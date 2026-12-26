// 每个页面的唯一 token：原生发执行请求时带 token，只有对应页面会执行。
// 不能依赖 tabId，因为 GeckoView 没有公开的 Session -> WebExtension tabId 映射。
const QF_TOKEN = (crypto && crypto.randomUUID) ? crypto.randomUUID() :
  (Date.now().toString(36) + "-" + Math.random().toString(36).slice(2));

// 优先使用 connectNative，这样原生 Port 的 sender 里带 GeckoSession，能精确对应标签页。
// 某些 GeckoView 版本不允许 content script 直接 connectNative，则退回后台转发。
let nativePort = null;
try {
  nativePort = browser.runtime.connectNative("qf");
  nativePort.onDisconnect.addListener(() => { nativePort = null; });
} catch (e) {
  nativePort = null;
}

function sendToNative(msg) {
  if (nativePort) {
    try { nativePort.postMessage(msg); return; } catch (e) { }
  }
  try { browser.runtime.sendMessage(msg).catch(() => {}); } catch (e) { }
}

// url 用于 content script 还没有绑定 GeckoSession 时的兜底匹配。
sendToNative({ cmd: "register", token: QF_TOKEN, url: location.href });

function pageRoot() {
  return document.documentElement || document.head || document.body;
}

// 在页面主世界注入 QFNative。内容脚本是隔离世界，页面脚本看不到它的 window，
// 所以必须通过 <script> 把桥对象放进页面。
function injectBridge() {
  // Firefox 的隔离世界不允许直接把内容脚本函数交给页面；先尝试 wrappedJSObject，
  // 不行再退回 <script>。两者都受站点 CSP 影响时，至少不影响 DOM 型 JS 执行。
  try {
    const pw = window.wrappedJSObject;
    if (pw) {
      pw.QFNative = { post: function (v) { window.postMessage({ __qfNative: String(v) }, "*"); } };
    }
  } catch (e) { }
  const root = pageRoot();
  if (!root) { setTimeout(injectBridge, 0); return; }
  const s = document.createElement("script");
  s.textContent = "window.QFNative={post:function(v){try{window.postMessage({__qfNative:String(v)},\"*\")}catch(e){}}};";
  root.appendChild(s);
  s.remove();
}

injectBridge();

// 页面 -> 内容脚本：原生桥消息、JS 执行结果
window.addEventListener("message", (ev) => {
  if (ev.source !== window) return;
  const d = ev.data;
  if (!d || typeof d !== "object") return;
  if (d.__qfNative) {
    sendToNative({ cmd: "bridge", token: QF_TOKEN, payload: String(d.__qfNative) });
  } else if (d.__qfNetwork) {
    sendToNative({ cmd: "network", token: QF_TOKEN, url: d.__qfNetwork.url, mime: d.__qfNetwork.mime, referer: d.__qfNetwork.referer });
  } else if (d.__qfEvalResult) {
    sendToNative({
      cmd: "evalResult", token: QF_TOKEN, id: d.id,
      json: (typeof d.json === "undefined" ? null : d.json),
      error: (d.error || null),
    });
  }
});

// 原生 -> 内容脚本：执行一段页面 JS。通过 <script> 在页面主世界执行，
// 这样能访问 let/const、闭包和页面自己的 DOM 对象，和 WebView 的 evaluateJavascript 接近。
function postEvalResult(id, result) {
  let json = null;
  try { json = JSON.stringify(result); } catch (e) { try { json = JSON.stringify(String(result)); } catch (e2) { json = null; } }
  window.postMessage({ __qfEvalResult: 1, id: Number(id), json: json }, "*");
}

function evalInPage(code, id) {
  // 页面主世界 eval：能访问页面的 let/const 和 window 变量；在部分站点不受 CSP 限制。
  try {
    const pw = window.wrappedJSObject;
    if (pw && typeof pw.eval === "function") {
      postEvalResult(id, pw.eval(String(code)));
      return;
    }
  } catch (e1) { }
  // 内容脚本隔离世界 eval：不能读页面闭包，但 DOM/选择器/标题等绝大多数青枫脚本够用，
  // 而且不会因为页面 CSP 直接失败。
  try {
    postEvalResult(id, (0, eval)(String(code)));
    return;
  } catch (e2) { }
  const root = pageRoot();
  if (!root) { setTimeout(() => evalInPage(code, id), 0); return; }
  // 最后退回页面 <script> 注入。
  const safe = String(code).replace(/<\/script/gi, "<\\/script");
  const s = document.createElement("script");
  s.textContent =
    "(function(){try{var __r=(function(){" + safe + "\n})();" +
    "var __s;try{__s=JSON.stringify(__r)}catch(e){__s=JSON.stringify(String(__r))}" +
    "window.postMessage({__qfEvalResult:1,id:" + Number(id) + ",json:__s},\"*\")" +
    "}catch(e){window.postMessage({__qfEvalResult:1,id:" + Number(id) +
    ",error:String(e)},\"*\")}})();";
  root.appendChild(s);
  s.remove();
}

function onNativeMessage(msg) {
  if (!msg || msg.cmd !== "eval" || msg.token !== QF_TOKEN) return;
  evalInPage(msg.code, msg.id);
}
if (nativePort) nativePort.onMessage.addListener(onNativeMessage);

browser.runtime.onMessage.addListener((msg) => {
  if (msg && msg.cmd === "network") {
    sendToNative({ cmd: "network", token: QF_TOKEN, url: msg.url, mime: msg.mime, referer: msg.referer });
    return;
  }
  onNativeMessage(msg);
});
