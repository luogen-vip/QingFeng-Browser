// 后台只做两件事：把页面脚本消息送到原生，把原生的执行请求广播给对应页面。
// 用广播而不是 tabs.sendMessage 指定 tabId，是因为 GeckoView 的原生 Session 和
// WebExtension 的 tabId 没有公开稳定映射；每个页面带自己的 token，只有目标页执行。
let nativePort = null;
let config = { blockImages: false };

function isMediaUrl(url, type) {
  if (type === "media") return true;
  const p = String(url).split("?")[0].split("#")[0].toLowerCase();
  return /\.(mp4|m4v|webm|mov|mkv|flv|f4v|avi|wmv|ts|m2ts|m3u8|mpd|m4s|ism|ogv|mp3|m4a|aac|flac|wav|ogg|oga|opus|wma|aiff|mid|midi)$/.test(p);
}

function applyConfig(msg) {
  if (!msg) return;
  config.blockImages = !!msg.blockImages;
}

function onNativePortMessage(msg) {
  if (!msg) return;
  if (msg.cmd === "config") applyConfig(msg);
}

// 不在 webRequest 里做全量拦截：Gecko 安卓端对 <all_urls> 的 blocking 监听
// 会让每个请求都走一遍扩展，实测会把首屏拖到几分钟。媒体地址改由页面内的
// VideoSniffer 从 <video>/<audio>/performance 资源里收集；图片加载开关在
// Gecko 下暂不通过网络层硬拦，避免再出现同样的慢加载。


function connectNative() {
  try {
    nativePort = browser.runtime.connectNative("qf");
    nativePort.onMessage.addListener((msg) => {
      if (!msg) return;
      if (msg.cmd === "config") { applyConfig(msg); return; }
      if (msg.cmd !== "eval") return;
      browser.tabs.query({}).then((tabs) => {
        for (const tab of tabs) {
          browser.tabs.sendMessage(tab.id, msg).catch(() => {});
        }
      }).catch(() => {});
    });
    nativePort.onDisconnect.addListener(() => {
      nativePort = null;
      // 原生进程可能还没准备好，稍后重连。
      setTimeout(connectNative, 1200);
    });
  } catch (e) {
    setTimeout(connectNative, 1500);
  }
}

connectNative();

browser.runtime.onMessage.addListener((msg) => {
  if (!msg || !msg.cmd) return;
  if (msg.cmd === "config") { applyConfig(msg); return; }
  if (nativePort) {
    try { nativePort.postMessage(msg); } catch (e) { }
  }
});
