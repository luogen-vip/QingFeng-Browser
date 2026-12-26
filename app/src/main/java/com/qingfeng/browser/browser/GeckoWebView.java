package com.qingfeng.browser.browser;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebChromeClient.FileChooserParams;

import com.qingfeng.browser.core.App;
import com.qingfeng.browser.core.Settings;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebNotification;
import org.mozilla.geckoview.WebNotificationDelegate;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;

import java.io.InputStream;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 青枫主界面的 GeckoView 适配器。
 *
 * 这不是“完整 Gecko 移植”：青枫原来的页面、下载、全屏、标签、历史等接口仍按 WebView
 * 的调用方式工作，这里把其中能对等的能力转发到 GeckoSession。GeckoView 本身没有
 * evaluateJavascript / addJavascriptInterface 这种 WebView 私有桥接，因此依赖 JS 注入的
 * 青枫功能（广告拦截、媒体嗅探、阅读模式、网页打包、脚本注入等）在满天星内核下暂时不可用。
 */
public class GeckoWebView extends WebView {
    private static GeckoRuntime sRuntime;
    private static boolean sRuntimeConfigured;

    private final Tab tab;
    private final PageState page;
    private final GeckoView geckoView;
    private final GeckoSession session;
    private WebViewClient client;
    private WebChromeClient chrome;
    private DownloadListener downloadListener;
    private OnLongClickListener longClickListener;
    private boolean destroyed;
    private String bridgeToken;
    private boolean nativePortReady;
    private final Map<String, Object> bridgeObjects = new HashMap<>();
    private final Map<Integer, android.webkit.ValueCallback<String>> pendingEvals = new LinkedHashMap<>();
    private final ArrayDeque<EvalJob> queuedEvals = new ArrayDeque<>();
    private static final java.util.concurrent.atomic.AtomicInteger NEXT_EVAL = new java.util.concurrent.atomic.AtomicInteger(1);

    public GeckoWebView(Context context, Tab tab, PageState page) {
        super(context);
        this.tab = tab;
        this.page = page;

        // 主 View 仍是 WebView，Compose 的 AndroidView / PageState.webView 类型不用改。
        // 真正的网页由 GeckoView 子 View 渲染；这里把原生 WebView 的绘制/背景藏起来，
        // 避免出现“上面 Gecko、下面又闪一块系统 WebView 白底”。
        setBackgroundColor(Color.TRANSPARENT);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);

        geckoView = new GeckoView(context);
        geckoView.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW);
        addView(geckoView, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        geckoView.setOnLongClickListener(v -> {
            if (longClickListener != null) return longClickListener.onLongClick(GeckoWebView.this);
            return false;
        });

        GeckoRuntime runtime = runtime(context);
        GeckoSessionSettings settings = new GeckoSessionSettings();
        Settings app = App.INSTANCE.getSettings().getValue();
        settings.setAllowJavascript(app.getJavaScript());
        settings.setUseTrackingProtection(true);
        settings.setSuspendMediaWhenInactive(false);
        settings.setDisplayMode(GeckoSessionSettings.DISPLAY_MODE_BROWSER);
        settings.setViewportMode(app.getDesktopMode() ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
        if (app.getUserAgentMode().equals("custom") && !app.getCustomUA().isBlank()) {
            settings.setUserAgentOverride(app.getCustomUA());
        } else if (app.getUserAgentMode().equals("desktop") || app.getDesktopMode()) {
            settings.setUserAgentMode(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP);
        } else {
            settings.setUserAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
        }

        session = new GeckoSession(settings);
        session.open(runtime);
        geckoView.setSession(session);
        installDelegates();
        GeckoBridge.ensure(runtime);
        GeckoBridge.register(this);

        page.setWebView(this);
        setOnLongClickListener(v -> {
            if (longClickListener != null) return longClickListener.onLongClick(this);
            return false;
        });
        setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> { });
    }

    private static synchronized GeckoRuntime runtime(Context context) {
        if (sRuntime == null) {
            sRuntime = GeckoRuntime.getDefault(context.getApplicationContext());
            sRuntime.setWebNotificationDelegate(new WebNotificationDelegate() {
                @Override
                public void onShowNotification(WebNotification notification) {
                    Tab active = Tabs.INSTANCE.getCurrent();
                    if (active == null) return;
                    String title = notification.title == null ? "" : notification.title;
                    String body = notification.text == null ? "" : notification.text;
                    String source = notification.source == null ? "" : notification.source;
                    String url = notification.origin == null ? source : notification.origin;
                    WebNotifier.INSTANCE.show(active, title, body, "", url);
                }
            });
        }
        if (!sRuntimeConfigured) {
            sRuntimeConfigured = true;
            try {
                Settings s = App.INSTANCE.getSettings().getValue();
                GeckoRuntimeSettings rs = sRuntime.getSettings();
                rs.setJavaScriptEnabled(s.getJavaScript());
                rs.setWebFontsEnabled(!s.getWebFont().isEmpty());
                rs.setLoginAutofillEnabled(true);
                rs.setPreferredColorScheme(s.getWebDarkMode()
                        ? GeckoRuntimeSettings.COLOR_SCHEME_DARK : GeckoRuntimeSettings.COLOR_SCHEME_LIGHT);
                rs.setFontSizeFactor(Math.max(0.5f, Math.min(3.0f, s.getTextZoom() / 100.0f)));
            } catch (Throwable ignored) { }
        }
        return sRuntime;
    }

    private void installDelegates() {
        session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override
            public void onPageStart(GeckoSession s, String url) {
                page.setUrl(url == null ? "" : url);
                page.setOriginalUrl(url == null ? "" : url);
                page.setErrorPage(null);
                page.setTitle("");
                page.setFavicon(null);
                page.setLoading(true);
                page.setProgress(0.03f);
                if (client != null) client.onPageStarted(GeckoWebView.this, page.getUrl(), null);
            }

            @Override
            public void onPageStop(GeckoSession s, boolean success) {
                page.setLoading(false);
                page.setProgress(1.0f);
                if (client != null) client.onPageFinished(GeckoWebView.this, page.getUrl());
            }

            @Override
            public void onProgressChange(GeckoSession s, int progress) {
                page.setProgress(Math.max(0, Math.min(100, progress)) / 100.0f);
                if (chrome != null) chrome.onProgressChanged(GeckoWebView.this, progress);
            }

            @Override
            public void onSecurityChange(GeckoSession s, SecurityInformation securityInfo) {
                if (securityInfo == null) return;
                if (securityInfo.isSecure) page.setSecurity(Security.HTTPS);
                else if (page.getUrl().startsWith("http://")) page.setSecurity(Security.HTTP);
            }
        });

        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override
            public void onLocationChange(GeckoSession s, String url, java.util.List<GeckoSession.PermissionDelegate.ContentPermission> perms, Boolean hasUserGesture) {
                page.setUrl(url == null ? "" : url);
                page.setOriginalUrl(url == null ? "" : url);
                if (!page.getErrorLoading() && page.getUrl().startsWith("http")) page.setErrorPage(null);
                if (client != null) client.doUpdateVisitedHistory(GeckoWebView.this, page.getUrl(), false);
            }

            @Override
            public void onCanGoBack(GeckoSession s, boolean canGoBack) {
                page.setCanBack(canGoBack);
            }

            @Override
            public void onCanGoForward(GeckoSession s, boolean canGoForward) {
                page.setCanForward(canGoForward);
            }

            @Override
            public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest request) {
                String url = request.uri == null ? "" : request.uri;
                String scheme = Uri.parse(url).getScheme();
                if (scheme == null) scheme = "";
                boolean allowedScheme = scheme.equals("http") || scheme.equals("https") ||
                        scheme.equals("file") || scheme.equals("about") || scheme.equals("data") ||
                        scheme.equals("blob");
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW && allowedScheme) {
                    try {
                        String behavior = App.INSTANCE.getSettings().getValue().getNewLinkBehavior();
                        Tabs.INSTANCE.newTab(url, tab.getIncognito(), behavior.equals("background"));
                    } catch (Throwable ignored) { }
                    return GeckoResult.fromValue(AllowOrDeny.DENY);
                }
                if (!allowedScheme) {
                    // tel/mailto/intent/market 等交给青枫原有外部打开确认逻辑。
                    if (client != null) {
                        try {
                            if (client.shouldOverrideUrlLoading(GeckoWebView.this, request(url, true))) {
                                return GeckoResult.fromValue(AllowOrDeny.DENY);
                            }
                        } catch (Throwable ignored) { }
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY);
                }
                if (client != null) {
                    try {
                        if (client.shouldOverrideUrlLoading(GeckoWebView.this, request(url, true))) {
                            com.qingfeng.browser.core.Toasts.INSTANCE.show("满天星内核已拦截跳转：" + url);
                            return GeckoResult.fromValue(AllowOrDeny.DENY);
                        }
                    } catch (Throwable ignored) { }
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW);
            }

            @Override
            public GeckoResult<String> onLoadError(GeckoSession s, String uri, WebRequestError error) {
                try {
                    String kind = "network";
                    if (error != null) {
                        if (error.code == WebRequestError.ERROR_NET_TIMEOUT) kind = "timeout";
                        else if (error.code == WebRequestError.ERROR_UNKNOWN_HOST) kind = "dns";
                        else if (error.code == WebRequestError.ERROR_SECURITY_SSL ||
                                error.code == WebRequestError.ERROR_SECURITY_BAD_CERT) kind = "ssl";
                        else if (error.code == WebRequestError.ERROR_OFFLINE) kind = "offline";
                    }
                    com.qingfeng.browser.core.Toasts.INSTANCE.show("满天星内核加载失败：" + kind + " " + uri);
                    page.setErrorPage(kind);
                    page.setFailedUrl(uri);
                    page.setLoading(false);
                    page.setProgress(1.0f);
                    page.setErrorLoading(false);
                } catch (Throwable ignored) { }
                // null 让 Gecko 显示它自己的错误页；青枫的 Compose 错误盖层会在上面。
                return GeckoResult.fromValue(null);
            }

            @Override
            public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                try {
                    Tabs.INSTANCE.newTab(uri, tab.getIncognito(), false);
                } catch (Throwable ignored) { }
                return GeckoResult.fromValue(s);
            }
        });

        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override
            public void onTitleChange(GeckoSession s, String title) {
                page.setTitle(title == null ? "" : title);
                if (chrome != null) chrome.onReceivedTitle(GeckoWebView.this, page.getTitle());
            }

            @Override
            public void onPreviewImage(GeckoSession s, String url) {
                loadFavicon(url);
            }

            @Override
            public void onExternalResponse(GeckoSession s, WebResponse response) {
                if (downloadListener == null || response == null) return;
                String mime = response.headers == null ? "" : response.headers.get("content-type");
                String disposition = response.headers == null ? "" : response.headers.get("content-disposition");
                downloadListener.onDownloadStart(response.uri, "", disposition, mime, -1);
            }

            @Override
            public void onFullScreen(GeckoSession s, boolean full) {
                // 网页视频全屏：把 GeckoView 交给青枫原有的全屏容器，退出时再装回适配器。
                if (full) {
                    if (chrome != null) {
                        chrome.onShowCustomView(geckoView, new android.webkit.WebChromeClient.CustomViewCallback() {
                            @Override public void onCustomViewHidden() {
                                try { s.exitFullScreen(); } catch (Throwable ignored) { }
                            }
                        });
                    }
                } else {
                    if (chrome != null) chrome.onHideCustomView();
                    new Handler(Looper.getMainLooper()).post(() -> {
                        try {
                            if (geckoView.getParent() == null) {
                                addView(geckoView, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                            }
                        } catch (Throwable ignored) { }
                    });
                }
            }

            @Override
            public void onCloseRequest(GeckoSession s) {
                try { Tabs.INSTANCE.closeTab(tab.getId(), true, false); } catch (Throwable ignored) { }
            }

            @Override
            public void onCrash(GeckoSession s) {
                try { if (page.getUrl() != null && !page.getUrl().isEmpty()) session.loadUri(page.getUrl()); } catch (Throwable ignored) { }
            }
        });

        session.setPermissionDelegate(new GeckoSession.PermissionDelegate() {
            @Override
            public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission perm) {
                if (perm == null) return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
                if (perm.permission == PERMISSION_DESKTOP_NOTIFICATION ||
                        perm.permission == PERMISSION_PERSISTENT_STORAGE) {
                    return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                }
                // 摄像头/麦克风/定位等隐私权限仍由青枫设置控制；没有做原生弹窗前先拒绝，
                // 避免 Gecko 默认行为静默放行。
                return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
            }
        });

        session.setPromptDelegate(new GeckoSession.PromptDelegate() {
            @Override
            public GeckoResult<GeckoSession.PromptDelegate.PromptResponse> onTextPrompt(GeckoSession s, GeckoSession.PromptDelegate.TextPrompt prompt) {
                String message = prompt.message == null ? "" : prompt.message;
                if (message.startsWith("__QF_BRIDGE__")) {
                    // 目前没有可注入的 JS 桥；这里保留协议入口，后续接 WebExtension 时复用。
                    return GeckoResult.fromValue(prompt.confirm(""));
                }
                return GeckoResult.fromValue(prompt.confirm(prompt.defaultValue == null ? "" : prompt.defaultValue));
            }

            @Override
            public GeckoResult<GeckoSession.PromptDelegate.PromptResponse> onFilePrompt(GeckoSession s, GeckoSession.PromptDelegate.FilePrompt prompt) {
                GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result = new GeckoResult<>();
                if (prompt == null || chrome == null) {
                    if (prompt != null) result.complete(prompt.dismiss());
                    return result;
                }
                if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.FOLDER) {
                    result.complete(prompt.dismiss());
                    return result;
                }
                boolean multiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE;
                final String[] mimes = prompt.mimeTypes == null ? new String[0] : prompt.mimeTypes;
                FileChooserParams params = new FileChooserParams() {
                    @Override public int getMode() { return multiple ? MODE_OPEN_MULTIPLE : MODE_OPEN; }
                    @Override public String[] getAcceptTypes() { return mimes; }
                    @Override public boolean isCaptureEnabled() { return false; }
                    @Override public String getFilenameHint() { return ""; }
                    @Override public CharSequence getTitle() { return ""; }
                    @Override public Intent createIntent() {
                        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("*/*");
                        if (mimes.length > 0) i.putExtra(Intent.EXTRA_MIME_TYPES, mimes);
                        if (multiple) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        return i;
                    }
                };
                boolean shown = chrome.onShowFileChooser(GeckoWebView.this, uris -> {
                    try {
                        if (uris == null || uris.length == 0) result.complete(prompt.dismiss());
                        else result.complete(prompt.confirm(getContext(), uris));
                    } catch (Throwable ignored) {
                        try { result.complete(prompt.dismiss()); } catch (Throwable ignored2) { }
                    }
                }, params);
                if (!shown) result.complete(prompt.dismiss());
                return result;
            }

            @Override
            public GeckoResult<GeckoSession.PromptDelegate.PromptResponse> onAlertPrompt(GeckoSession s, GeckoSession.PromptDelegate.AlertPrompt prompt) {
                return GeckoResult.fromValue(prompt.dismiss());
            }
        });
    }

    private WebResourceRequest request(String url, boolean mainFrame) {
        return new WebResourceRequest() {
            @Override public Uri getUrl() { return Uri.parse(url); }
            @Override public boolean isForMainFrame() { return mainFrame; }
            @Override public boolean isRedirect() { return false; }
            @Override public boolean hasGesture() { return true; }
            @Override public String getMethod() { return "GET"; }
            @Override public Map<String, String> getRequestHeaders() { return Collections.emptyMap(); }
        };
    }

    private void loadFavicon(String url) {
        if (url == null || url.isEmpty()) return;
        new Thread(() -> {
            Bitmap bitmap = null;
            try (InputStream in = new URL(url).openStream()) {
                bitmap = BitmapFactory.decodeStream(in);
            } catch (Throwable ignored) { }
            if (bitmap == null) return;
            Bitmap result = bitmap;
            new Handler(Looper.getMainLooper()).post(() -> {
                page.setFavicon(result);
                if (chrome != null) chrome.onReceivedIcon(GeckoWebView.this, result);
            });
        }).start();
    }

    @Override public void loadUrl(String url) {
        if (url == null || url.isEmpty() || destroyed) return;
        page.setUrl(url);
        try { session.loadUri(url); } catch (Throwable ignored) { }
    }

    @Override public boolean canGoBack() { return !destroyed && page.getCanBack(); }
    @Override public boolean canGoForward() { return !destroyed && page.getCanForward(); }
    @Override public void goBack() { if (!destroyed) session.goBack(); }
    @Override public void goForward() { if (!destroyed) session.goForward(); }
    @Override public void reload() { if (!destroyed) session.reload(); }
    @Override public void stopLoading() { if (!destroyed) session.stop(); }
    @Override public String getUrl() { return page.getUrl(); }
    @Override public String getTitle() { return page.getTitle(); }
    @Override public int getProgress() { return (int) (page.getProgress() * 100); }

    @Override public void setWebViewClient(WebViewClient client) { this.client = client; }
    @Override public void setWebChromeClient(WebChromeClient client) { this.chrome = client; }
    @Override public void setDownloadListener(DownloadListener listener) { this.downloadListener = listener; }
    @Override public void addJavascriptInterface(Object object, String name) {
        if (name != null && object != null) bridgeObjects.put(name, object);
    }

    @Override public void setOnLongClickListener(OnLongClickListener listener) {
        this.longClickListener = listener;
    }

    @Override public void evaluateJavascript(String script, android.webkit.ValueCallback<String> callback) {
        int id = NEXT_EVAL.getAndIncrement();
        if (callback != null) pendingEvals.put(id, callback);
        EvalJob job = new EvalJob(id, script, callback);
        if (bridgeToken != null && GeckoBridge.hasPort(this)) {
            GeckoBridge.sendEval(this, id, script);
        } else {
            // 页面刚开始时扩展 content script 可能还没注册 token，先排队，注册后立刻补发。
            if (queuedEvals.size() > 300) queuedEvals.removeFirst();
            queuedEvals.addLast(job);
        }
    }

    void onTokenRegistered(String token) {
        if (token == null || token.isEmpty()) return;
        if (bridgeToken != null && bridgeToken != token) GeckoBridge.removeToken(bridgeToken);
        bridgeToken = token;
        flushEvals();
    }

    void onNativePortReady() {
        nativePortReady = true;
        flushEvals();
    }

    private void flushEvals() {
        if (bridgeToken == null || !GeckoBridge.hasPort(this)) return;
        nativePortReady = true;
        Iterator<EvalJob> it = queuedEvals.iterator();
        while (it.hasNext()) {
            EvalJob job = it.next();
            it.remove();
            GeckoBridge.sendEval(this, job.id, job.code);
        }
    }

    void onEvalResult(int id, String json, String error) {
        if (id < 0) return;
        android.webkit.ValueCallback<String> cb = pendingEvals.remove(id);
        if (cb != null) {
            try {
                if (error == null) cb.onReceiveValue(json);
                else cb.onReceiveValue(null);
            } catch (Throwable ignored) { }
        }
    }

    void deliverNetwork(String url, String referer, String mime) {
        if (url == null || url.isEmpty()) return;
        try {
            if (!MediaSniffer.INSTANCE.isMedia(url, Collections.emptyMap())) return;
            String kind = MediaSniffer.INSTANCE.kindOf(url, Collections.emptyMap());
            MediaSniffer.INSTANCE.add(page, new SniffedMedia(url, referer == null ? page.getUrl() : referer, kind));
        } catch (Throwable ignored) { }
    }

    void deliverBridge(String payload) {
        if (payload == null) return;
        Object host = bridgeObjects.get("QFNative");
        if (host instanceof WebBridgeHost) {
            ((WebBridgeHost) host).post(payload);
            return;
        }
        if (host != null) {
            try {
                host.getClass().getMethod("post", String.class).invoke(host, payload);
            } catch (Throwable ignored) { }
        }
    }

    GeckoSession getSession() { return session; }
    PageState getPage() { return page; }
    String getToken() { return bridgeToken; }

    private static class EvalJob {
        final int id;
        final String code;
        final android.webkit.ValueCallback<String> callback;
        EvalJob(int id, String code, android.webkit.ValueCallback<String> callback) {
            this.id = id;
            this.code = code;
            this.callback = callback;
        }
    }

    @Override public void loadDataWithBaseURL(String baseUrl, String data, String mimeType, String encoding, String historyUrl) {
        if (data == null) return;
        loadUrl("data:" + (mimeType == null ? "text/html" : mimeType) + ";charset=" +
                (encoding == null ? "utf-8" : encoding) + "," + Uri.encode(data));
    }

    @Override public android.webkit.WebBackForwardList saveState(Bundle outState) { return null; }
    @Override public android.webkit.WebBackForwardList restoreState(Bundle inState) { return null; }

    @Override public void onResume() { super.onResume(); if (!destroyed) session.setActive(true); }
    @Override public void onPause() { super.onPause(); if (!destroyed) session.setActive(false); }

    @Override protected void onDraw(android.graphics.Canvas canvas) {
        // 不绘制原生 WebView，只让子 View（GeckoView）显示。
    }

    @Override public void destroy() {
        destroyed = true;
        GeckoBridge.unregister(this);
        try { session.close(); } catch (Throwable ignored) { }
        try { geckoView.releaseSession(); } catch (Throwable ignored) { }
        try { super.destroy(); } catch (Throwable ignored) { }
    }

    public GeckoView getGeckoView() { return geckoView; }
}
