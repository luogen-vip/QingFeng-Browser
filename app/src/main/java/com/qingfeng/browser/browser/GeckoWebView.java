package com.qingfeng.browser.browser;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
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

import androidx.core.content.ContextCompat;

import com.qingfeng.browser.core.App;
import com.qingfeng.browser.core.Http;
import com.qingfeng.browser.core.Settings;
import com.qingfeng.browser.features.permissions.SitePermissions;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebNotification;
import org.mozilla.geckoview.WebNotificationDelegate;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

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
    private WebView.FindListener findListener;
    private String lastFindQuery = "";
    private String lastSettingsKey = "";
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
        try { session.getFinder().setDisplayFlags(GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL); } catch (Throwable ignored) { }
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
            GeckoRuntimeSettings.Builder builder = new GeckoRuntimeSettings.Builder();
            try {
                builder.configFilePath(writeConfig(context));
            } catch (Throwable ignored) { }
            try {
                Settings s = App.INSTANCE.getSettings().getValue();
                builder.javaScriptEnabled(s.getJavaScript());
                builder.webFontsEnabled(!s.getWebFont().isEmpty());
                builder.loginAutofillEnabled(true);
                builder.preferredColorScheme(s.getWebDarkMode()
                        ? GeckoRuntimeSettings.COLOR_SCHEME_DARK : GeckoRuntimeSettings.COLOR_SCHEME_LIGHT);
                builder.fontSizeFactor(Math.max(0.5f, Math.min(3.0f, s.getTextZoom() / 100.0f)));
            } catch (Throwable ignored) { }
            try {
                sRuntime = GeckoRuntime.create(context.getApplicationContext(), builder.build());
            } catch (Throwable t) {
                // 配置 YAML 写坏时不能让整个浏览器起不来；退回默认配置，至少能打开页面。
                sRuntime = GeckoRuntime.create(context.getApplicationContext());
            }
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

    /**
     * GeckoView 的普通 RuntimeSettings 没有覆盖扩展、进程数、HTTP3/RCWN 等开关。
     * 这些只能通过 configFilePath 的 YAML 在 runtime 启动前交给 Gecko 读取。
     */
    private static String writeConfig(Context context) throws Exception {
        File dir = context.getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, "gypsophila-runtime.yaml");
        String body = "prefs:\n" +
                "  xpinstall.signatures.required: false\n" +
                "  extensions.autoDisableScopes: 0\n" +
                "  extensions.enabledScopes: 15\n" +
                "  extensions.installDistroAddons: true\n" +
                "  dom.webgpu.enabled: true\n" +
                "  dom.payments.request.enabled: true\n" +
                "  dom.payments.request.supportedRegions: \"US,CA,GB,AU,CN,DE,FR,JP,KR,SG\"\n" +
                "  dom.ipc.processCount: 8\n" +
                "  network.http.http3.enable: true\n" +
                "  network.http.rcwn.enabled: true\n" +
                "  network.http.max-persistent-connections-per-server: 10\n" +
                "  network.http.speculative-parallel-limit: 10\n" +
                "  network.predictor.enabled: true\n" +
                "  browser.cache.memory.capacity: 262144\n";
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        return file.getAbsolutePath();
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

            @Override
            public void onContextMenu(GeckoSession s, int x, int y, GeckoSession.ContentDelegate.ContextElement element) {
                if (element == null) return;
                String kind = "link";
                if (element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE) {
                    kind = element.linkUri == null || element.linkUri.isEmpty() ? "image" : "imagelink";
                } else if (element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO ||
                        element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO) {
                    kind = "image";
                }
                String url = element.linkUri == null ? "" : element.linkUri;
                if (url.isEmpty()) url = page.getUrl();
                String src = element.srcUri == null ? "" : element.srcUri;
                String title = element.title == null ? "" : element.title;
                UiEvents.INSTANCE.getContextMenu().setValue(
                        new UiEvents.ContextReq(tab.getId(), kind, url, src, title, title));
            }
        });

        session.setPermissionDelegate(new GeckoSession.PermissionDelegate() {
            @Override
            public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission perm) {
                if (perm == null) return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
                if (perm.permission == PERMISSION_AUTOPLAY_INAUDIBLE ||
                        perm.permission == PERMISSION_AUTOPLAY_AUDIBLE) {
                    // 青枫允许脚本播放；视频全屏按钮属于 Compose 点击，不能让 Gecko 再按“无手势”拒绝。
                    return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                }
                if (perm.permission == PERMISSION_PERSISTENT_STORAGE) {
                    return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
                }
                String host = Uri.parse(perm.uri == null ? page.getUrl() : perm.uri).getHost();
                if (host == null) host = "";
                if (perm.permission == PERMISSION_GEOLOCATION) {
                    return askContentPermission(perm, host, SitePermissions.KIND_LOCATION, "location");
                }
                if (perm.permission == PERMISSION_DESKTOP_NOTIFICATION) {
                    return askContentPermission(perm, host, SitePermissions.KIND_NOTIFICATIONS, "notifications");
                }
                return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
            }

            @Override
            public void onMediaPermissionRequest(GeckoSession s, String origin,
                                                 MediaSource[] video, MediaSource[] audio,
                                                 MediaCallback callback) {
                if (callback == null) return;
                Settings settings = App.INSTANCE.getSettings().getValue();
                String host = Uri.parse(origin == null ? page.getUrl() : origin).getHost();
                if (host == null) host = "";
                if (!settings.getWebrtcEnabled()) {
                    callback.reject();
                    com.qingfeng.browser.core.Toasts.INSTANCE.show(
                            "网页摄像头/麦克风已在设置中关闭");
                    return;
                }
                MediaSource videoSource = video != null && video.length > 0 ? video[0] : null;
                MediaSource audioSource = audio != null && audio.length > 0 ? audio[0] : null;
                String kind = videoSource != null && audioSource != null ? "camera_mic"
                        : (videoSource != null ? "camera" : "microphone");
                boolean anyDenied = false;
                boolean allAllowed = true;
                if (videoSource != null) {
                    String site = SitePermissions.INSTANCE.get(host, SitePermissions.KIND_CAMERA);
                    if (site.equals(SitePermissions.DENY)) anyDenied = true;
                    if (!site.equals(SitePermissions.ALLOW)) allAllowed = false;
                }
                if (audioSource != null) {
                    String site = SitePermissions.INSTANCE.get(host, SitePermissions.KIND_MIC);
                    if (site.equals(SitePermissions.DENY)) anyDenied = true;
                    if (!site.equals(SitePermissions.ALLOW)) allAllowed = false;
                }
                if (anyDenied) {
                    callback.reject();
                    return;
                }
                boolean runtime = hasRuntimePermission(videoSource != null, audioSource != null);
                if (allAllowed && runtime) {
                    callback.grant(videoSource, audioSource);
                    return;
                }
                if (UiEvents.INSTANCE.getPermission().getValue() != null) {
                    callback.reject();
                    return;
                }
                UiEvents.INSTANCE.getPermission().setValue(new UiEvents.PermReq(
                        tab.getId(), kind, host, origin == null ? page.getUrl() : origin,
                        null, null, null, value -> {
                    if ("allow".equals(value) && hasRuntimePermission(videoSource != null, audioSource != null)) {
                        callback.grant(videoSource, audioSource);
                    } else {
                        callback.reject();
                    }
                }));
            }

            @Override
            public void onAndroidPermissionsRequest(GeckoSession s, String[] permissions, Callback callback) {
                if (callback == null) return;
                boolean granted = true;
                if (permissions != null) {
                    for (String p : permissions) {
                        if (ContextCompat.checkSelfPermission(getContext(), p) != PackageManager.PERMISSION_GRANTED) {
                            granted = false;
                            break;
                        }
                    }
                }
                if (granted) callback.grant(); else callback.reject();
            }
        });

        session.setPromptDelegate(new GeckoSession.PromptDelegate() {
            @Override
            public GeckoResult<GeckoSession.PromptDelegate.PromptResponse> onTextPrompt(GeckoSession s, GeckoSession.PromptDelegate.TextPrompt prompt) {
                GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result = new GeckoResult<>();
                UiEvents.INSTANCE.postJs(new UiEvents.JsDialogReq(
                        tab.getId(), "prompt", prompt.title == null ? "" : prompt.title,
                        prompt.message == null ? "" : prompt.message,
                        prompt.defaultValue, null, null,
                        (ok, text) -> result.complete(ok
                                ? prompt.confirm(text == null ? "" : text) : prompt.dismiss())));
                return result;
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
                GeckoResult<GeckoSession.PromptDelegate.PromptResponse> result = new GeckoResult<>();
                UiEvents.INSTANCE.postJs(new UiEvents.JsDialogReq(
                        tab.getId(), "confirm", "",
                        prompt.message == null ? "" : prompt.message,
                        null, null, null,
                        (ok, text) -> result.complete(ok ? confirmAlert(prompt) : prompt.dismiss())));
                return result;
            }
        });
    }

    /** AlertPrompt 的 confirm() 在 GeckoView 里是 protected，只能反射调用；失败时至少关闭。 */
    private static GeckoSession.PromptDelegate.PromptResponse confirmAlert(
            GeckoSession.PromptDelegate.AlertPrompt prompt) {
        try {
            java.lang.reflect.Method m = GeckoSession.PromptDelegate.BasePrompt.class
                    .getDeclaredMethod("confirm");
            m.setAccessible(true);
            return (GeckoSession.PromptDelegate.PromptResponse) m.invoke(prompt);
        } catch (Throwable t) {
            return prompt.dismiss();
        }
    }

    private GeckoResult<Integer> askContentPermission(ContentPermission perm, String host,
                                                     String siteKind, String uiKind) {
        String site = SitePermissions.INSTANCE.get(host, siteKind);
        if (site.equals(SitePermissions.DENY)) {
            return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
        }
        boolean runtime = true;
        if (uiKind.equals("location")) {
            runtime = ContextCompat.checkSelfPermission(getContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(getContext(), Manifest.permission.ACCESS_COARSE_LOCATION)
                            == PackageManager.PERMISSION_GRANTED;
        } else if (uiKind.equals("notifications")) {
            runtime = android.os.Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(getContext(), Manifest.permission.POST_NOTIFICATIONS)
                            == PackageManager.PERMISSION_GRANTED;
        }
        if (site.equals(SitePermissions.ALLOW) && runtime) {
            return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW);
        }
        if (UiEvents.INSTANCE.getPermission().getValue() != null) {
            return GeckoResult.fromValue(ContentPermission.VALUE_DENY);
        }
        GeckoResult<Integer> result = new GeckoResult<>();
        UiEvents.INSTANCE.getPermission().setValue(new UiEvents.PermReq(
                tab.getId(), uiKind, host, page.getUrl(), null, null, null,
                value -> result.complete("allow".equals(value)
                        ? ContentPermission.VALUE_ALLOW : ContentPermission.VALUE_DENY)));
        return result;
    }

    private boolean hasRuntimePermission(boolean camera, boolean microphone) {
        if (camera && ContextCompat.checkSelfPermission(getContext(), Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) return false;
        if (microphone && ContextCompat.checkSelfPermission(getContext(), Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) return false;
        return true;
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

    @Override public void setFindListener(WebView.FindListener listener) { this.findListener = listener; }

    @Override public void findAllAsync(String query) {
        lastFindQuery = query == null ? "" : query;
        if (lastFindQuery.isEmpty()) {
            clearMatches();
            return;
        }
        try {
            session.getFinder().find(lastFindQuery, GeckoSession.FINDER_FIND_FORWARD)
                    .accept(this::dispatchFindResult, err -> dispatchFindResult(null));
        } catch (Throwable t) {
            dispatchFindResult(null);
        }
    }

    @Override public void findNext(boolean forward) {
        if (lastFindQuery.isEmpty()) return;
        try {
            session.getFinder().find(lastFindQuery, forward
                            ? GeckoSession.FINDER_FIND_FORWARD : GeckoSession.FINDER_FIND_BACKWARDS)
                    .accept(this::dispatchFindResult, err -> dispatchFindResult(null));
        } catch (Throwable t) {
            dispatchFindResult(null);
        }
    }

    @Override public void clearMatches() {
        try { session.getFinder().clear(); } catch (Throwable ignored) { }
        dispatchFindResult(null);
    }

    private void dispatchFindResult(GeckoSession.FinderResult result) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (findListener == null) return;
            try {
                int total = result == null ? 0 : result.total;
                int active = result == null || !result.found ? -1 : result.current - 1;
                findListener.onFindResultReceived(active, total, true);
            } catch (Throwable ignored) { }
        });
    }

    /** Gecko 自带 saveAsPdf，比 WebView 的 capturePicture 更适合长页面。 */
    public void savePdf(File target, Consumer<File> callback) {
        try {
            session.saveAsPdf().accept(in -> new Thread(() -> {
                File out = null;
                try (InputStream input = in; FileOutputStream output = new FileOutputStream(target)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = input.read(buf)) > 0) output.write(buf, 0, n);
                    out = target;
                } catch (Throwable ignored) { }
                callback.accept(out);
            }).start(), err -> callback.accept(null));
        } catch (Throwable t) {
            callback.accept(null);
        }
    }

    /** 设置页改变后同步到 GeckoSession，不再只改青枫界面状态。 */
    public void applySettings(Settings s) {
        if (s == null) return;
        String key = s.getJavaScript() + "|" + s.getTextZoom() + "|" + s.getDesktopMode() + "|"
                + s.getUserAgentMode() + "|" + s.getCustomUA() + "|" + s.getWebDarkMode() + "|"
                + s.getWebrtcEnabled() + "|" + s.getLoadImages() + "|" + s.getThirdPartyCookies();
        if (key.equals(lastSettingsKey)) return;
        lastSettingsKey = key;
        try {
            GeckoSessionSettings ss = session.getSettings();
            ss.setAllowJavascript(s.getJavaScript());
            ss.setViewportMode(s.getDesktopMode() || s.getUserAgentMode().equals("desktop")
                    ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
            ss.setUserAgentMode(s.getDesktopMode() || s.getUserAgentMode().equals("desktop")
                    ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
            ss.setUserAgentOverride(Http.INSTANCE.ua());
            ss.setSuspendMediaWhenInactive(false);
            ss.setUseTrackingProtection(true);
        } catch (Throwable ignored) { }
        if (sRuntime != null) {
            try {
                GeckoRuntimeSettings rs = sRuntime.getSettings();
                rs.setJavaScriptEnabled(s.getJavaScript());
                rs.setFontSizeFactor(Math.max(0.5f, Math.min(3.0f, s.getTextZoom() / 100.0f)));
                rs.setPreferredColorScheme(s.getWebDarkMode()
                        ? GeckoRuntimeSettings.COLOR_SCHEME_DARK : GeckoRuntimeSettings.COLOR_SCHEME_LIGHT);
            } catch (Throwable ignored) { }
        }
        try { session.reload(); } catch (Throwable ignored) { }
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
