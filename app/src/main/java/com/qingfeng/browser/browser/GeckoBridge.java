package com.qingfeng.browser.browser;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.WebExtension;

import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * GeckoView 与青枫 WebView 世界之间的桥。
 *
 * GeckoView 没有 evaluateJavascript / addJavascriptInterface，这里用一个内置
 * WebExtension 做中转：扩展注入页面脚本并负责执行 JS，页面 QFNative 的消息
 * 通过扩展回到原生，再交给原有的 WebBridgeHost。
 *
 * 注意：这是第二阶段的基础设施，不是“完整功能已经全部恢复”。依赖网络拦截的
 * 广告拦截/媒体嗅探、依赖 Gecko Autofill 的密码填充等还需要各自迁移。
 */
final class GeckoBridge {
    private static final String TAG = "GeckoBridge";
    private static final String EXT_PATH = "resource://android/assets/extensions/qf-bridge/";
    private static final String EXT_ID = "qf-bridge@qingfeng.local";
    private static final String NATIVE_APP = "qf";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<GeckoSession, GeckoWebView> VIEWS = new ConcurrentHashMap<>();
    private static final Map<GeckoSession, WebExtension.Port> SESSION_PORTS = new ConcurrentHashMap<>();
    private static final Map<String, GeckoWebView> TOKEN_VIEWS = new ConcurrentHashMap<>();
    private static WebExtension.Port backgroundPort;
    private static boolean installing;
    private static boolean installed;

    private GeckoBridge() { }

    static void ensure(final GeckoRuntime runtime) {
        if (installed || installing) return;
        installing = true;
        try {
            runtime.getWebExtensionController()
                    .ensureBuiltIn(EXT_PATH, EXT_ID)
                    .accept(extension -> MAIN.post(() -> {
                        installed = true;
                        try {
                            extension.setMessageDelegate(new WebExtension.MessageDelegate() {
                                @Override
                                public void onConnect(WebExtension.Port port) {
                                    attachPort(port);
                                }

                                @Override
                                public GeckoResult<Object> onMessage(String nativeApp, Object message, WebExtension.MessageSender sender) {
                                    // connectNative 路径主要走 Port；这里保留兜底。
                                    handleMessage(message, sender == null ? null : sender.session);
                                    return GeckoResult.fromValue(null);
                                }
                            }, NATIVE_APP);
                            Log.i(TAG, "native bridge extension installed: " + extension.id);
                        } catch (Throwable t) {
                            Log.e(TAG, "setMessageDelegate failed", t);
                        }
                    }), error -> {
                        installing = false;
                        Log.e(TAG, "ensureBuiltIn failed", error);
                    });
        } catch (Throwable t) {
            installing = false;
            Log.e(TAG, "ensureBuiltIn threw", t);
        }
    }

    private static void attachPort(WebExtension.Port port) {
        if (port == null) return;
        port.setDelegate(new WebExtension.PortDelegate() {
            @Override
            public void onPortMessage(Object message, WebExtension.Port p) {
                WebExtension.MessageSender sender = p == null ? null : p.sender;
                handleMessage(message, sender == null ? null : sender.session);
            }

            @Override
            public void onDisconnect(WebExtension.Port p) {
                WebExtension.MessageSender sender = p == null ? null : p.sender;
                GeckoSession session = sender == null ? null : sender.session;
                if (session != null) SESSION_PORTS.remove(session);
                if (p == backgroundPort) backgroundPort = null;
            }
        });
        WebExtension.MessageSender sender = port.sender;
        // 只有 content script 的端口才属于某个标签页；后台页端口的 environmentType 是 EXTENSION，
        // 不能把它当成标签端口，否则多标签会把 eval 全发给最后一个标签。
        boolean contentPort = sender != null && sender.environmentType == WebExtension.MessageSender.ENV_TYPE_CONTENT_SCRIPT;
        if (contentPort && sender.session != null) {
            SESSION_PORTS.put(sender.session, port);
            GeckoWebView view = VIEWS.get(sender.session);
            if (view != null) { view.onNativePortReady(); sendConfig(view); }
        } else {
            backgroundPort = port;
        }
    }

    static void sendConfig(GeckoWebView view) {
        if (view == null) return;
        try {
            JSONObject cfg = new JSONObject();
            cfg.put("cmd", "config");
            com.qingfeng.browser.core.Settings s = com.qingfeng.browser.core.App.INSTANCE.getSettings().getValue();
            cfg.put("blockImages", !s.getLoadImages());
            WebExtension.Port p = SESSION_PORTS.get(view.getSession());
            if (p == null) p = backgroundPort;
            if (p != null) p.postMessage(cfg);
        } catch (Throwable ignored) { }
    }

    static void updateConfig() {
        for (GeckoWebView v : VIEWS.values()) sendConfig(v);
        if (backgroundPort != null) {
            try {
                JSONObject cfg = new JSONObject();
                cfg.put("cmd", "config");
                com.qingfeng.browser.core.Settings s = com.qingfeng.browser.core.App.INSTANCE.getSettings().getValue();
                cfg.put("blockImages", !s.getLoadImages());
                backgroundPort.postMessage(cfg);
            } catch (Throwable ignored) { }
        }
    }

    static void register(GeckoWebView view) {
        if (view == null) return;
        VIEWS.put(view.getSession(), view);
        WebExtension.Port p = SESSION_PORTS.get(view.getSession());
        if (p != null) view.onNativePortReady();
        sendConfig(view);
    }

    static void unregister(GeckoWebView view) {
        if (view == null) return;
        VIEWS.remove(view.getSession());
        SESSION_PORTS.remove(view.getSession());
        String token = view.getToken();
        if (token != null) TOKEN_VIEWS.remove(token);
    }

    private static void handleMessage(Object raw, GeckoSession session) {
        if (raw == null) return;
        JSONObject msg;
        try {
            if (raw instanceof JSONObject) msg = (JSONObject) raw;
            else msg = new JSONObject(String.valueOf(raw));
        } catch (Throwable t) {
            return;
        }
        String cmd = msg.optString("cmd");
        String token = msg.optString("token");
        if ("register".equals(cmd)) {
            GeckoWebView view = session == null ? null : VIEWS.get(session);
            if (view == null) view = matchByUrl(msg.optString("url"), token);
            if (view != null) {
                view.onTokenRegistered(token);
                TOKEN_VIEWS.put(token, view);
            }
            return;
        }
        if ("bridge".equals(cmd)) {
            GeckoWebView view = viewFor(token, session);
            if (view != null) view.deliverBridge(msg.optString("payload"));
            return;
        }
        if ("network".equals(cmd)) {
            GeckoWebView view = viewFor(token, session);
            if (view != null) view.deliverNetwork(msg.optString("url"), msg.optString("referer"), msg.optString("mime"));
            return;
        }
        if ("evalResult".equals(cmd)) {
            GeckoWebView view = viewFor(token, session);
            if (view != null) view.onEvalResult(msg.optInt("id", -1), msg.optString("json", null), msg.optString("error", null));
        }
    }

    private static GeckoWebView viewFor(String token, GeckoSession session) {
        if (token != null && TOKEN_VIEWS.containsKey(token)) return TOKEN_VIEWS.get(token);
        if (session != null) return VIEWS.get(session);
        return null;
    }

    private static GeckoWebView matchByUrl(String url, String token) {
        if (url == null || url.isEmpty()) return null;
        GeckoWebView only = null;
        for (GeckoWebView v : VIEWS.values()) {
            String current = v.getPage() == null ? "" : v.getPage().getUrl();
            if (url.equals(current) || (current != null && current.startsWith(url))) {
                if (only != null) return null;
                only = v;
            }
        }
        if (only != null) only.onTokenRegistered(token);
        return only;
    }

    static boolean hasPort(GeckoWebView view) {
        if (view == null) return false;
        if (SESSION_PORTS.containsKey(view.getSession())) return true;
        return backgroundPort != null;
    }

    static void removeToken(String token) {
        if (token != null) TOKEN_VIEWS.remove(token);
    }

    static void sendEval(GeckoWebView view, int id, String code) {
        if (view == null) return;
        WebExtension.Port p = SESSION_PORTS.get(view.getSession());
        if (p == null) p = backgroundPort;
        if (p == null) {
            view.onEvalResult(id, null, "native bridge not connected");
            return;
        }
        try {
            JSONObject msg = new JSONObject();
            msg.put("cmd", "eval");
            msg.put("token", view.getToken());
            msg.put("id", id);
            msg.put("code", code);
            p.postMessage(msg);
        } catch (Throwable t) {
            view.onEvalResult(id, null, String.valueOf(t));
        }
    }
}
