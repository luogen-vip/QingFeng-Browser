package com.qingfeng.packer.shell;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.PackageInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import android.webkit.DownloadListener;
import android.webkit.MimeTypeMap;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebChromeClient.FileChooserParams;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.io.InputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

/** 打包生成的极简原生壳。 */
public class ShellActivity extends Activity {

    private QfConfig cfg;
    private FrameLayout root;
    private FrameLayout contentView;
    private LinearLayout bottomBar;
    private ProgressBar progress;
    private View splash;
    private final List<Page> pages = new ArrayList<>();
    private int current = 0;
    private QfBridge bridge;
    private ValueCallback<Uri[]> fileCallback;
    /** 最近一次真实触摸时间：网页自动跳 tel:/sms:/intent: 时必须被拦下，只有用户点了链接才放行。 */
    private long lastUserGestureAt = 0L;

    public boolean hasRecentUserGesture(long windowMs) {
        return System.currentTimeMillis() - lastUserGestureAt <= windowMs;
    }

    private static final String ACTION_DELETE_DOWNLOAD = "com.qingfeng.packer.shell.DELETE_DOWNLOAD";
    private static final String EXTRA_DOWNLOAD_ID = "download_id";
    private static final String EXTRA_DOWNLOAD_PATH = "download_path";
    private static final String CH_DOWNLOAD = "qf_downloads";
    private static final String ACTION_CANCEL_DOC_DOWNLOAD = "com.qingfeng.packer.shell.CANCEL_DOC_DOWNLOAD";
    private static final String ACTION_DELETE_DOC = "com.qingfeng.packer.shell.DELETE_DOC";
    private static final int REQ_DL_DOC = 9101;
    private final Map<Long, String> downloadNames = new HashMap<>();
    private BroadcastReceiver downloadReceiver;
    private String pendingDocUrl, pendingDocUa, pendingDocMime, pendingDocName;
    private volatile boolean docDownloadCanceled;
    private volatile long docDownloadNotifId = 3001;
    private Runnable pendingPermGrant;
    private Runnable pendingPermDenied;
    private boolean splashDone = false;
    private SharedPreferences shellPrefs;
    private int shellBg = 0xFFFFFFFF;
    /** 网址模式自动刷新：记录上次回到前台的时间，避免每次切回来都重载。 */
    private long lastResumeAt = 0L;
    private volatile boolean hotChecking = false;
    private boolean hotChecked = false;
    private final List<QfBridge> bridges = new ArrayList<>();
    private final Set<WebView> erroredPages = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<WebView> offlineFallbackDone = Collections.newSetFromMap(new WeakHashMap<>());

    /** 下拉刷新只允许“从页面顶部区域往下拉”；页面中部上下滑交给 WebView。
     *  原生 SwipeRefreshLayout 只问 canChildScrollUp，部分 WebView 对内部滚动返回 false，
     *  于是任何位置一滑都被当成下拉刷新。这里用滚动回调 + 起始高度双重判断。 */
    private static class QfPullRefresh extends SwipeRefreshLayout {
        private WebView web;
        private int lastScrollY;
        private boolean bypass;

        QfPullRefresh(Context c) { super(c); }

        void bind(WebView w) {
            web = w;
            lastScrollY = w.getScrollY();
            if (Build.VERSION.SDK_INT >= 23) {
                w.setOnScrollChangeListener((v, sx, sy, ox, oy) -> lastScrollY = sy);
            }
        }

        @Override public boolean canChildScrollUp() {
            if (web != null && (lastScrollY > 0 || web.getScrollY() > 0 || web.canScrollVertically(-1))) {
                return true;
            }
            return super.canChildScrollUp();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                // 屏幕下面 78% 起手一律不进入下拉刷新，避免正常上下滑被吃掉。
                bypass = web != null && ev.getY() > getHeight() * 0.22f;
                if (bypass) return false;
            } else if (bypass) {
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) bypass = false;
                return false;
            }
            return super.onInterceptTouchEvent(ev);
        }
    }

    private static final class Page {
        FrameLayout container;
        SwipeRefreshLayout refresh;
        WebView web;
        View veil;
        String url;
        boolean loaded;
        boolean started;
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (ev != null && (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN
                || ev.getActionMasked() == android.view.MotionEvent.ACTION_UP)) {
            lastUserGestureAt = System.currentTimeMillis();
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        cfg = QfConfig.load(getApplicationContext());
        shellPrefs = getSharedPreferences("qf_shell", MODE_PRIVATE);
        // 上一次离线内容为空已经自动降级到在线页面，之后启动直接走在线，
        // 不再每次都先加载空离线页再弹一次同样的提示。
        if (shellPrefs.getBoolean("offline_online_forced", false)) cfg.offline = false;
        shellBg = cfg.darkMode ? 0xFF0F1115 : 0xFFFFFFFF;
        super.onCreate(savedInstanceState);
        try {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        } catch (Throwable ignored) {
        }
        setTitle(cfg.appName);
        applyWindow();
        // 键盘模式必须是可切换的真实窗口行为：推起页面会压缩 WebView 可视区，
        // 覆盖页面则保持页面高度，只把输入框/弹层交给系统平移。部分验证页只显示
        // 上半截，就是因为它依赖 100vh 的弹层，窗口没有按预期 resize。
        try {
            getWindow().setSoftInputMode("overlay".equals(cfg.keyboardMode)
                    ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                    : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        } catch (Throwable ignored) {
        }
        buildUi();
        registerDownloadReceiver();
        if (Build.VERSION.SDK_INT >= 33 && cfg.downloads
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 9001); } catch (Throwable ignored) {}
        }
        if (cfg.keepScreenOn) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (cfg.pullRefresh) {
            // 让下拉刷新在首屏也能用
        }
        new Handler(Looper.getMainLooper()).postDelayed(this::dismissSplash, 2600);
        if (cfg.autoShortcut) new Handler(Looper.getMainLooper()).postDelayed(this::maybeCreateShortcut, 600);
    }

    @Override
    protected void onResume() {
        super.onResume();
        long now = System.currentTimeMillis();
        if (cfg.autoRefresh && !cfg.offline && lastResumeAt > 0 && now - lastResumeAt > 30000) {
            try {
                Page p = pages.get(current);
                if (p != null && p.loaded && p.web != null && p.url != null && !p.url.isEmpty()) {
                    p.web.reload();
                }
            } catch (Throwable ignored) {
            }
        }
        lastResumeAt = now;
    }

    @Override
    protected void onPause() {
        try {
            if (cfg.scrollMemory) {
                for (Page p : pages) {
                    if (p != null && p.loaded && p.web != null) saveScroll(p);
                }
            }
            if (cfg.cookiePersist) CookieManager.getInstance().flush();
        } catch (Throwable ignored) {
        }
        super.onPause();
    }

    private void saveScroll(Page p) {
        try {
            String url = p.web.getUrl();
            if (TextUtils.isEmpty(url)) return;
            p.web.evaluateJavascript("(function(){try{var t=window.__qfScrollTarget;"
                    + "if(!t||!t.isConnected){var best=null,bs=0,all=document.querySelectorAll('*');"
                    + "for(var i=0;i<all.length;i++){var e=all[i];try{var sh=e.scrollHeight,ch=e.clientHeight;"
                    + "if(sh>ch+8&&ch>window.innerHeight*0.25&&sh>bs){bs=sh;best=e}}catch(x){}}t=best;window.__qfScrollTarget=t;}"
                    + "return JSON.stringify({y:window.scrollY||0,top:t?t.scrollTop:0});}catch(e){return '{}'}})()", value -> {
                if (value == null) return;
                String raw = value;
                try {
                    Object parsed = new JSONTokener(value).nextValue();
                    if (parsed instanceof String) raw = (String) parsed;
                    else if (parsed instanceof JSONObject) raw = parsed.toString();
                } catch (Throwable ignored) {}
                shellPrefs.edit().putString("scroll_" + Integer.toHexString(url.hashCode()), raw).apply();
            });
        } catch (Throwable ignored) {}
    }

    private void restoreScroll(Page p) {
        if (!cfg.scrollMemory || p == null || p.web == null) return;
        try {
            String url = p.web.getUrl();
            if (TextUtils.isEmpty(url)) return;
            String raw = shellPrefs.getString("scroll_" + Integer.toHexString(url.hashCode()), null);
            if (TextUtils.isEmpty(raw)) return;
            JSONObject o = new JSONObject(raw);
            int y = o.optInt("y", 0);
            int top = o.optInt("top", 0);
            if (y <= 0 && top <= 0) return;
            p.web.postDelayed(() -> {
                try {
                    p.web.evaluateJavascript("(function(){try{window.scrollTo(0," + y + ");"
                            + "var t=window.__qfScrollTarget;if(t)t.scrollTop=" + top + ";}catch(e){}})()", null);
                } catch (Throwable ignored) {}
            }, 320);
        } catch (Throwable ignored) {}
    }

    private void applyWindow() {
        Window w = getWindow();
        // 非沉浸式：状态栏必须是壳自己的背景色，而不是透明后露出黑色窗口底。
        // 这样顶部能正常看到时间/信号，视觉上和 App 背景连成一体；
        // 只有用户主动开启“沉浸式全屏”时才隐藏系统栏。
        int barColor = cfg.fullScreen ? Color.TRANSPARENT : shellBg;
        w.setStatusBarColor(barColor);
        w.setNavigationBarColor(cfg.fullScreen ? Color.TRANSPARENT : shellBg);
        if (Build.VERSION.SDK_INT >= 29) {
            w.setStatusBarContrastEnforced(false);
            w.setNavigationBarContrastEnforced(false);
        }
        // 不再把安全区交给系统“猜”：系统栏颜色/内容区统一由壳绘制。
        // 某些 Android 15 / 国产 ROM 在 decorFits=true 时仍会先画一条黑色状态栏，
        // 这里改成 edge-to-edge + 自己按 insets 留白，状态栏区域始终是壳背景色。
        w.setBackgroundDrawable(new ColorDrawable(shellBg));
        WindowCompat.setDecorFitsSystemWindows(w, false);
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
        c.setAppearanceLightStatusBars(!cfg.darkMode);
        c.setAppearanceLightNavigationBars(!cfg.darkMode);
        if (cfg.fullScreen) {
            // 真正的沉浸式全屏：状态栏和导航栏一起隐藏，而不是只隐藏状态栏。
            c.hide(WindowInsetsCompat.Type.systemBars());
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            w.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        } else {
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            c.show(WindowInsetsCompat.Type.systemBars());
        }
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(lp);
            }
        } catch (Throwable ignored) {
        }
    }

    private void buildUi() {
        root = new FrameLayout(this);
        // 主题色只用于图标/按钮，不再铺满整屏；这样网页白屏或加载慢时不会出现一整块蓝色。
        root.setBackgroundColor(shellBg);
        setContentView(root);

        FrameLayout content = new FrameLayout(this);
        contentView = content;
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (cfg.showProgress) {
            progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100);
            progress.setProgress(0);
            // 细进度条必须真实可见：直接染成主题色，而不是设置透明 drawable。
            progress.setProgressTintList(android.content.res.ColorStateList.valueOf(cfg.themeColor));
            progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(cfg.themeColor));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
            lp.gravity = Gravity.TOP;
            root.addView(progress, lp);
            progress.setVisibility(View.GONE);
        }

        boolean nav = cfg.bottomNav.size() > 1;
        int barH = nav ? dp(58) : 0;
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        clp.bottomMargin = barH;
        content.setLayoutParams(clp);

        for (int i = 0; i < cfg.bottomNav.size(); i++) {
            QfConfig.NavItem n = cfg.bottomNav.get(i);
            Page p = new Page();
            p.url = n.url;
            p.container = new FrameLayout(this);
            p.refresh = new QfPullRefresh(this);
            p.refresh.setColorSchemeColors(cfg.themeColor, 0xFF9BE48B);
            p.refresh.setEnabled(cfg.pullRefresh);
            p.web = new WebView(this);
            configureWeb(p.web);
            ((QfPullRefresh) p.refresh).bind(p.web);
            p.refresh.addView(p.web, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            p.container.addView(p.refresh, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (cfg.smoothLoad) {
                p.veil = buildLoadVeil();
                p.container.addView(p.veil, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                p.web.setAlpha(0f);
            }
            p.container.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            final int index = i;
            p.refresh.setOnRefreshListener(() -> {
                p.web.reload();
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (p.refresh.isRefreshing()) p.refresh.setRefreshing(false);
                }, 8000);
            });
            content.addView(p.container, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            pages.add(p);
        }

        if (nav) {
            bottomBar = new LinearLayout(this);
            bottomBar.setOrientation(LinearLayout.HORIZONTAL);
            bottomBar.setGravity(Gravity.CENTER);
            bottomBar.setBackgroundColor(cfg.navColor);
            bottomBar.setElevation(dp(8));
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(58));
            blp.gravity = Gravity.BOTTOM;
            root.addView(bottomBar, blp);
            rebuildNav();
        }

        if (pages.isEmpty()) {
            // 配置里没有合法网址时，不要留一整块主题色空白；给用户一个明确提示。
            TextView tv = new TextView(this);
            tv.setText(TextUtils.isEmpty(cfg.startUrl) ? "未配置网页地址" : "网页地址无效：" + cfg.startUrl);
            tv.setTextColor(isLight(cfg.themeColor) ? 0xFF1B2430 : 0xFFFFFFFF);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(28), dp(28), dp(28), dp(28));
            root.addView(tv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }
        if (cfg.splash) {
            splash = buildSplash();
            root.addView(splash, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        applyContentInsets();
        // Activity 还未 attach 时部分机型会忽略 hide()，布局完成后再应用一次系统栏状态。
        getWindow().getDecorView().post(this::applyWindow);
        select(0, true);
    }

    /** 整页加载遮罩：只显示应用图标和背景，页面就绪后整体淡入，不暴露网页骨架。 */
    private View buildLoadVeil() {
        FrameLayout veil = new FrameLayout(this);
        veil.setBackgroundColor(shellBg);
        veil.setClickable(true);
        ImageView icon = new ImageView(this);
        try {
            icon.setImageResource(R.mipmap.ic_launcher);
        } catch (Throwable ignored) {
        }
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(92), dp(92));
        ilp.gravity = Gravity.CENTER;
        veil.addView(icon, ilp);
        return veil;
    }

    private void showPageLoading(Page p) {
        if (!cfg.smoothLoad || p == null || p.veil == null) return;
        p.veil.animate().cancel();
        p.veil.setAlpha(1f);
        p.veil.setVisibility(View.VISIBLE);
        p.web.setAlpha(0f);
    }

    private void finishPageLoading(Page p) {
        if (!cfg.smoothLoad || p == null || p.veil == null) return;
        p.veil.animate().cancel();
        p.web.animate().cancel();
        p.web.setAlpha(1f);
        p.veil.animate().alpha(0f).setDuration(180).withEndAction(() -> {
            if (p.veil != null) p.veil.setVisibility(View.GONE);
        }).start();
    }

    /** 非全屏由壳按 insets 留出状态栏/导航栏；全屏时内容直接铺满整屏。 */
    private void applyContentInsets() {
        if (root == null || contentView == null) return;
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            int top = 0;
            int bottom = 0;
            if (!cfg.fullScreen) {
                WindowInsetsCompat bars = insets;
                top = bars.getInsets(WindowInsetsCompat.Type.systemBars()).top;
                bottom = bars.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;
            }
            // 推起模式必须在“全屏/非全屏”都抬起键盘高度；之前只在非全屏里处理，
            // 所以同一个推起开关，有的打包 App 生效、有的完全不动。
            if (!"overlay".equals(cfg.keyboardMode)) {
                bottom = Math.max(bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            }
            v.setPadding(0, top, 0, bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void rebuildNav() {
        if (bottomBar == null) return;
        bottomBar.removeAllViews();
        for (int i = 0; i < cfg.bottomNav.size(); i++) {
            QfConfig.NavItem n = cfg.bottomNav.get(i);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(10), dp(4), dp(10), dp(4));
            TextView label = new TextView(this);
            label.setText(n.label);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            label.setGravity(Gravity.CENTER);
            label.setTextColor(i == current ? cfg.themeColor
                    : (isLight(cfg.navColor) ? 0xFF77808C : 0xCCFFFFFF));
            label.setTypeface(null, i == current ? Typeface.BOLD : Typeface.NORMAL);
            item.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            final int index = i;
            item.setOnClickListener(v -> select(index, false));
            bottomBar.addView(item, ilp);
        }
    }

    private void select(int index, boolean first) {
        if (index < 0 || index >= pages.size()) return;
        current = index;
        for (int i = 0; i < pages.size(); i++) {
            pages.get(i).container.setVisibility(i == index ? View.VISIBLE : View.GONE);
        }
        if (bottomBar != null) rebuildNav();
        Page p = pages.get(index);
        if (!p.loaded) {
            p.loaded = true;
            loadPage(p);
        }
        if (!first) dismissSplash();
    }

    private void loadPage(Page p) {
        p.started = false;
        try {
            if (TextUtils.isEmpty(p.url) && !cfg.offline) {
                showErrorOnce(p.web, p.url, "网页地址为空");
                return;
            }
            if (cfg.offline) {
                loadOffline(p);
            } else {
                p.web.loadUrl(p.url);
            }
            // 某些站点/内核组合会既不报错也不触发 onPageStarted，页面只剩壳的背景色。
            // 超时后显示可重试的错误页，避免用户对着整块主题色以为应用坏了。
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (!p.started) showErrorOnce(p.web, p.url, "页面加载超时或网页拒绝加载");
            }, 6000);
        } catch (Throwable t) {
            showErrorOnce(p.web, p.url, t.getMessage() == null ? "" : t.getMessage());
        }
    }

    /** 本地网页：优先加载上一次热更新成功的版本，没有就用 APK 内置 assets。 */
    private void loadOffline(Page p) {
        File hot = new File(getFilesDir(), "qf_hot/index.html");
        if (hot.exists() && hot.length() > 0) {
            try { p.web.loadUrl(hot.toURI().toString()); } catch (Throwable t) {
                p.web.loadUrl("file:///android_asset/qf/offline/index.html");
            }
        } else {
            p.web.loadUrl("file:///android_asset/qf/offline/index.html");
        }
        if (!hotChecked && !TextUtils.isEmpty(cfg.hotUpdateUrl)) {
            hotChecked = true;
            checkHotUpdate(p);
        }
    }

    /**
     * 云端热更新：下载 ZIP 到临时目录，确认含 index.html 后再整体替换 qf_hot，
     * 失败/残缺不覆盖旧版本，避免把本来能用的离线页换成白屏。
     */
    private void checkHotUpdate(Page p) {
        if (hotChecking) return;
        hotChecking = true;
        new Thread(() -> {
            File tmpZip = new File(getCacheDir(), "qf_hot_update.zip");
            File tmpDir = new File(getCacheDir(), "qf_hot_new");
            boolean ok = false;
            try {
                deleteRecursive(tmpDir);
                tmpDir.mkdirs();
                URL u = new URL(cfg.hotUpdateUrl);
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(12000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", cfg.uaMode.equals("desktop")
                        ? "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"
                        : "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                c.setInstanceFollowRedirects(true);
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmpZip)) {
                    byte[] buf = new byte[8192];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 80L * 1024 * 1024) throw new IOException("zip too large");
                        out.write(buf, 0, n);
                    }
                }
                try (ZipInputStream zin = new ZipInputStream(new java.io.FileInputStream(tmpZip))) {
                    ZipEntry e;
                    long total = 0;
                    while ((e = zin.getNextEntry()) != null) {
                        if (e.isDirectory()) continue;
                        String name = e.getName().replace('\\', '/').replaceAll("^/", "");
                        if (name.contains("..") || name.startsWith("__MACOSX/")) continue;
                        File dst = new File(tmpDir, name);
                        File parent = dst.getParentFile();
                        if (parent != null) parent.mkdirs();
                        try (FileOutputStream out = new FileOutputStream(dst)) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = zin.read(buf)) > 0) {
                                total += n;
                                if (total > 80L * 1024 * 1024) throw new IOException("zip too large");
                                out.write(buf, 0, n);
                            }
                        }
                    }
                }
                File index = new File(tmpDir, "index.html");
                if (index.exists() && index.length() > 100) {
                    File hot = new File(getFilesDir(), "qf_hot");
                    File old = new File(getFilesDir(), "qf_hot_old");
                    deleteRecursive(old);
                    if (hot.exists() && !hot.renameTo(old)) ok = false;
                    if (!hot.exists()) {
                        ok = tmpDir.renameTo(hot);
                    }
                    if (!ok) {
                        // 重命名失败时退回复制，尽量保留新版本。
                        deleteRecursive(hot);
                        ok = copyDir(tmpDir, hot) && new File(hot, "index.html").exists();
                    }
                    deleteRecursive(old);
                }
            } catch (Throwable ignored) {
            } finally {
                deleteRecursive(tmpDir);
                //noinspection ResultOfMethodCallIgnored
                tmpZip.delete();
                hotChecking = false;
            }
            if (ok) {
                runOnUiThread(() -> {
                    try {
                        Page cur = pages.get(current);
                        if (cur != null && cur.loaded && cur.web != null) loadOffline(cur);
                    } catch (Throwable ignored) {
                    }
                });
            }
        }, "qf-hot-update").start();
    }

    private static boolean copyDir(File src, File dst) {
        try {
            if (src.isDirectory()) {
                if (!dst.exists() && !dst.mkdirs()) return false;
                File[] fs = src.listFiles();
                if (fs != null) for (File f : fs) if (!copyDir(f, new File(dst, f.getName()))) return false;
                return true;
            }
            dst.getParentFile().mkdirs();
            try (InputStream in = new java.io.FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void deleteRecursive(File f) {
        try {
            if (f == null || !f.exists()) return;
            if (f.isDirectory()) {
                File[] fs = f.listFiles();
                if (fs != null) for (File c : fs) deleteRecursive(c);
            }
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        } catch (Throwable ignored) {
        }
    }

    private void configureWeb(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(cfg.javaScript);
        s.setDomStorageEnabled(cfg.domStorage);
        // 数据库存储是独立能力：IndexedDB/WebSQL 页面需要它，不能永远跟 DOM 开关绑死。
        s.setDatabaseEnabled(cfg.domStorage && cfg.databaseStorage);
        s.setAllowFileAccess(cfg.offline);
        s.setAllowContentAccess(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setLoadsImagesAutomatically(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        // 打包后的应用不能靠用户自己调缩放：默认按设备宽度重排，宽表格在内部滚动，
        // 图片/视频永远不超过屏幕宽度，避免整页横向溢出或右边被截断。
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        if (Build.VERSION.SDK_INT >= 19) {
            s.setLayoutAlgorithm(WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING);
        }
        s.setBuiltInZoomControls(cfg.zoom);
        s.setDisplayZoomControls(false);
        // 关闭“允许双指缩放”时，必须同时关闭 supportZoom，否则双指仍能放大。
        s.setSupportZoom(cfg.zoom);
        s.setTextZoom(cfg.textZoom);
        if ("always".equals(cfg.mixedContent)) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        } else if ("never".equals(cfg.mixedContent)) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        } else {
            // 兼容模式允许图片等被动混合内容，但不会像 ALWAYS 一样放行 HTTP 脚本。
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        if (cfg.initialScale > 0 && cfg.initialScale != 100) {
            try {
                w.setInitialScale(cfg.initialScale);
            } catch (Throwable ignored) {
            }
        }
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        if (cfg.offline) {
            s.setAllowFileAccessFromFileURLs(true);
            s.setAllowUniversalAccessFromFileURLs(true);
        }
        s.setUserAgentString(prepareUa(s.getUserAgentString()));
        // 透明 WebView 在部分机型上首次绘制失败会直接露出壳的主题色，表现为整页蓝色空白。
        // 用白/深色底兜底，至少能区分“没有内容”和“壳背景”。
        w.setBackgroundColor(cfg.darkMode ? 0xFF111111 : Color.WHITE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, cfg.thirdPartyCookies);
        // 每个 WebView 各有一个桥；Activity 保存全部桥以分发拍照/选文件回调。
        QfBridge pageBridge = new QfBridge(this, w);
        bridges.add(pageBridge);
        bridge = pageBridge;
        w.addJavascriptInterface(pageBridge, "QfNative");
        w.setWebViewClient(new Client());
        w.setWebChromeClient(new Chrome());
        w.setDownloadListener(new Download());
    }

    String prepareUa(String base) {
        String p = cfg.browserUa == null ? "system" : cfg.browserUa;
        if ("custom".equals(p) && !TextUtils.isEmpty(cfg.customUa)) return cfg.customUa;
        if ("custom".equals(cfg.uaMode) && !TextUtils.isEmpty(cfg.customUa)) return cfg.customUa;
        switch (p) {
            case "chrome_mobile":
                return "Mozilla/5.0 (Linux; Android " + Build.VERSION.RELEASE + "; " + uaModel()
                        + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
            case "edge_mobile":
                return "Mozilla/5.0 (Linux; Android " + Build.VERSION.RELEASE + "; " + uaModel()
                        + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 EdgA/131.0.0.0";
            case "samsung_mobile":
                return "Mozilla/5.0 (Linux; Android " + Build.VERSION.RELEASE + "; " + uaModel()
                        + ") AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/27.0 Chrome/125.0.0.0 Mobile Safari/537.36";
            case "firefox_mobile":
                return "Mozilla/5.0 (Android " + Build.VERSION.RELEASE + "; Mobile; rv:128.0) Gecko/128.0 Firefox/128.0";
            case "safari_mobile":
                return "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1";
            case "chrome_desktop":
                return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
            case "edge_desktop":
                return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0";
            case "firefox_desktop":
                return "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";
            case "safari_desktop":
                return "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15";
            default:
                break;
        }
        if ("desktop".equals(cfg.uaMode)) {
            return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
        }
        // 与浏览器端保持同一套手机 UA；通用 Android UA 容易被站点判定为 WebView/机器人，
        // 直接返回空白页面（例如抖音打包后整页无内容）。保留机型信息更接近真实浏览器。
        return "Mozilla/5.0 (Linux; Android " + Build.VERSION.RELEASE + "; " + uaModel()
                + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36";
    }

    String downloadLocation() { return cfg == null ? "system" : cfg.downloadLocation; }

    private String uaModel() {
        String m = cfg.deviceModel == null ? "" : cfg.deviceModel.trim();
        if (m.isEmpty()) m = Build.MODEL == null ? "" : Build.MODEL;
        return m.isEmpty() ? "Pixel 8" : m;
    }

    private static String jsStr(String value) {
        return "'" + (value == null ? "" : value.replace("\\", "\\\\").replace("'", "\\'")) + "'";
    }

    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleUrl(request.getUrl());
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleUrl(Uri.parse(url));
        }

        private boolean handleUrl(Uri uri) {
            if (uri == null) return false;
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (scheme.equals("http") || scheme.equals("https")) {
                if (!cfg.allowHttp && scheme.equals("http")) {
                    Toast.makeText(ShellActivity.this, "该应用只允许 HTTPS", Toast.LENGTH_SHORT).show();
                    return true;
                }
                if (cfg.externalBrowser) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
                return false;
            }
            if (scheme.equals("file") || scheme.equals("about") || scheme.equals("data")
                    || scheme.equals("javascript") || scheme.equals("blob")) return false;
            // 打包壳里电话/短信属于“按一个普通按钮就跳走”的重灾区：
            // 不管有没有手势都拦掉，避免页面把业务按钮写成 tel:/sms: 后直接弹拨号盘。
            if (scheme.equals("tel") || scheme.equals("sms")) {
                Toast.makeText(ShellActivity.this, "已阻止跳转电话/短信", Toast.LENGTH_SHORT).show();
                return true;
            }
            // 其它外部 App（taobao://、weixin://、alipays://、market://、自定义 scheme 等）
            // 只要确实是用户刚点的，就允许唤起；自动跳转仍然拦截。
            if (System.currentTimeMillis() - lastUserGestureAt > 1500L) {
                Toast.makeText(ShellActivity.this, "已阻止页面自动打开外部应用", Toast.LENGTH_SHORT).show();
                return true;
            }
            if (!scheme.matches("[a-z][a-z0-9+.-]{0,31}")) {
                Toast.makeText(ShellActivity.this, "已阻止不安全的链接", Toast.LENGTH_SHORT).show();
                return true;
            }
            try {
                Intent i;
                if (scheme.equals("intent")) {
                    i = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                    // 网页可以用 intent:// 直接构造 ACTION_CALL，绕过 tel: 拦截并真正拨号。
                    // 只允许打开界面/查看，不允许直接呼叫。
                    if (Intent.ACTION_CALL.equals(i.getAction())) {
                        Toast.makeText(ShellActivity.this, "已阻止网页直接拨号", Toast.LENGTH_SHORT).show();
                        return true;
                    }
                } else {
                    i = new Intent(Intent.ACTION_VIEW, uri);
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Throwable ignored) {
                Toast.makeText(ShellActivity.this, "没有找到可打开这个链接的应用", Toast.LENGTH_SHORT).show();
            }
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            Page p = pageOf(view);
            if (p != null) {
                p.started = true;
                showPageLoading(p);
            }
            erroredPages.remove(view);
            if (progress != null && cfg.showProgress) {
                progress.setVisibility(View.VISIBLE);
                progress.setProgress(1);
            }
            inject(view);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (progress != null) progress.setVisibility(View.GONE);
            Page finishedPage = pageOf(view);
            // 离线空页先不要揭开遮罩：等下面 1.3 秒的空内容检测决定是在线降级还是显示离线页，
            // 否则会先闪一下空白离线页再跳在线，和“整页加载”的观感冲突。
            boolean offlineProbe = cfg.offline && view == pages.get(current).web
                    && url != null && url.startsWith("file:");
            if (!offlineProbe) finishPageLoading(finishedPage);
            inject(view);
            if (view == pages.get(current).web) dismissSplash();
            if (pages.get(current).refresh.isRefreshing()) pages.get(current).refresh.setRefreshing(false);
            readThemeColor(view);
            restoreScroll(finishedPage);
            if (cfg.offline && view == pages.get(current).web && view.getUrl() != null
                    && view.getUrl().startsWith("file:") && offlineFallbackDone.add(view)) {
                // 离线页确实加载成功但内容为空时，才做最后一次在线兜底；
                // 正常情况下绝不因为“抓取文件少”提前降级。
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        view.evaluateJavascript("(function(){try{var b=document.body;"
                                + "if(!b)return false;"
                                + "var t=(b.innerText||'').trim();"
                                + "return t.length>3||b.querySelectorAll('img,video,canvas,svg').length>0;"
                                + "}catch(e){return false}})()", value -> {
                            if (!"true".equals(value)) {
                                if (!TextUtils.isEmpty(cfg.startUrl) && !cfg.startUrl.startsWith("file:")) {
                                    cfg.offline = false;
                                    // 只提示第一次；同时持久化“以后直接在线”，进程被杀/重新启动也不会再走空离线页。
                                    if (!shellPrefs.getBoolean("offline_fallback_toast", false)) {
                                        Toast.makeText(ShellActivity.this,
                                                "离线页面没有可显示内容，已改为加载在线页面", Toast.LENGTH_SHORT).show();
                                    }
                                    shellPrefs.edit()
                                            .putBoolean("offline_fallback_toast", true)
                                            .putBoolean("offline_online_forced", true)
                                            .commit();
                                    // 遮罩保持到在线页面 onPageFinished，避免中间露出空白离线页。
                                    view.loadUrl(cfg.startUrl);
                                } else {
                                    finishPageLoading(pageOf(view));
                                }
                            } else {
                                finishPageLoading(pageOf(view));
                            }
                        });
                    } catch (Throwable ignored) {
                    }
                }, 1300);
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request == null || !request.isForMainFrame()) return;
            showErrorOnce(view, request.getUrl() == null ? "" : request.getUrl().toString(),
                    error == null ? "" : String.valueOf(error.getDescription()));
        }

        @Override
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            // 兼容旧回调；只处理主文档，避免某张图片失败就弹整页错误。
            String current = view.getUrl();
            if (failingUrl == null || current == null || !failingUrl.equals(current)) return;
            showErrorOnce(view, failingUrl, description);
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
            if (request == null || !request.isForMainFrame() || response == null) return;
            int code = response.getStatusCode();
            if (code >= 400) {
                showErrorOnce(view, request.getUrl() == null ? "" : request.getUrl().toString(),
                        "HTTP " + code + (response.getReasonPhrase() == null ? "" : " " + response.getReasonPhrase()));
            }
        }
    }


    /**
     * 网页的 accept 可能是 "image/*", ".jpg", "image/jpeg,image/png" 甚至空串。
     * Android 文件选择器只认标准 MIME；把扩展名/非法串原样塞进 setType 或
     * EXTRA_MIME_TYPES 会让 DocumentsUI 把全部文件标灰。这里统一归一化，
     * 无法识别的类型直接放开为全部类型，保证用户至少能选中文件。
     */
    private Intent buildFileChooserIntent(FileChooserParams params) {
        // 图片/视频专用选择器：网页只允许图片或只允许视频时，优先用系统照片选择器，
        // 不再把整个 SAF 文件树摊给用户；其它情况仍走全类型 GET_CONTENT。
        if (params != null) {
            boolean multiple = params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE;
            String[] accept = params.getAcceptTypes();
            if (onlyKind(accept, true)) {
                if (Build.VERSION.SDK_INT >= 33) {
                    Intent pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
                    pick.setType("image/*");
                    pick.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, multiple ? 50 : 1);
                    return pick;
                }
                if (!multiple) {
                    return new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                }
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("image/*");
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                return pick;
            }
            if (onlyKind(accept, false)) {
                if (!multiple) {
                    return new Intent(Intent.ACTION_PICK, MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
                }
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("video/*");
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                return pick;
            }
        }
        // 不用 ACTION_OPEN_DOCUMENT：部分 ROM 的 DocumentsUI 在收到扩展名/MIME 过滤后
        // 会把所有文件画成灰色且完全点不了（网页 accept 明明允许该格式）。
        // 统一走 ACTION_GET_CONTENT + */*，让系统把全部文件列出来，
        // 选完后由网页自身的 accept/校验逻辑判断。
        // 不加 CATEGORY_OPENABLE：部分 ROM 会把 apk/压缩包/未知 MIME 判成“不可打开”
        // 并画成灰色，网页 accept 明明允许也点不了。GET_CONTENT + */* 直接列出全部文件。
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        return i;
    }

    /** 判断 accept 是否只包含图片（images=true）或只包含视频。 */
    private static boolean onlyKind(String[] accept, boolean images) {
        if (accept == null || accept.length == 0) return false;
        boolean any = false;
        for (String value : accept) {
            if (TextUtils.isEmpty(value)) continue;
            for (String part : value.split(",")) {
                String t = part.trim().toLowerCase(java.util.Locale.US);
                int semi = t.indexOf(';');
                if (semi >= 0) t = t.substring(0, semi).trim();
                if (t.isEmpty()) continue;
                if (t.equals("*/*")) return false;
                boolean image = t.startsWith("image/") || t.equals(".jpg") || t.equals(".jpeg")
                        || t.equals(".png") || t.equals(".gif") || t.equals(".webp")
                        || t.equals(".heic") || t.equals(".heif");
                boolean video = t.startsWith("video/") || t.equals(".mp4") || t.equals(".mov")
                        || t.equals(".m4v") || t.equals(".webm") || t.equals(".mkv");
                if (images ? !image : !video) return false;
                any = true;
            }
        }
        return any;
    }

    private class Chrome extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (progress != null && cfg.showProgress) {
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
                progress.setProgress(newProgress);
            }
        }

        @Override
        public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = callback;
            try {
                Intent i = buildFileChooserIntent(params);
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivityForResult(i, 4204);
                return true;
            } catch (Throwable first) {
                // 个别 ROM 的 DocumentsUI 会拒绝带 EXTRA_MIME_TYPES 的 OPEN_DOCUMENT，
                // 或页面传了 ".jpg" 这种不是 MIME 的扩展名，导致所有文件都变灰。
                // 回退到最宽松的 GET_CONTENT + */*，由网页自己校验文件类型。
                try {
                    Intent fallback = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    fallback.addCategory(Intent.CATEGORY_OPENABLE);
                    fallback.setType("*/*");
                    fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                    fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(fallback, 4204);
                    return true;
                } catch (Throwable second) {
                    fileCallback = null;
                    return false;
                }
            }
        }

        @Override
        public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
            if (!cfg.nativeDialogs) return false;
            showQfAlert(new AlertDialog.Builder(ShellActivity.this)
                    .setTitle(view.getTitle())
                    .setMessage(message)
                    .setPositiveButton("确定", (d, w) -> result.confirm())
                    .setOnCancelListener(d -> result.cancel()));
            return true;
        }

        @Override
        public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
            if (!cfg.nativeDialogs) return false;
            showQfAlert(new AlertDialog.Builder(ShellActivity.this)
                    .setTitle(view.getTitle())
                    .setMessage(message)
                    .setPositiveButton("确定", (d, w) -> result.confirm())
                    .setNegativeButton("取消", (d, w) -> result.cancel())
                    .setOnCancelListener(d -> result.cancel()));
            return true;
        }

        @Override
        public boolean onJsPrompt(WebView view, String url, String message, String defaultValue,
                                  JsPromptResult result) {
            if (!cfg.nativeDialogs) return false;
            android.widget.EditText input = new android.widget.EditText(ShellActivity.this);
            input.setText(defaultValue == null ? "" : defaultValue);
            input.setSelection(input.getText().length());
            showQfAlert(new AlertDialog.Builder(ShellActivity.this)
                    .setTitle(view.getTitle())
                    .setMessage(message)
                    .setView(input)
                    .setPositiveButton("确定", (d, w) -> result.confirm(input.getText().toString()))
                    .setNegativeButton("取消", (d, w) -> result.cancel())
                    .setOnCancelListener(d -> result.cancel()));
            return true;
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            if (request == null) return;
            List<String> perms = new ArrayList<>();
            for (String r : request.getResources()) {
                if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) perms.add(Manifest.permission.CAMERA);
                if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) perms.add(Manifest.permission.RECORD_AUDIO);
            }
            if (perms.isEmpty()) {
                request.deny();
                return;
            }
            askPermissions(perms.toArray(new String[0]),
                    () -> request.grant(request.getResources()),
                    request::deny);
        }
    }

    private void registerDownloadReceiver() {
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                if (ACTION_CANCEL_DOC_DOWNLOAD.equals(action)) {
                    docDownloadCanceled = true;
                    return;
                }
                if (!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(action)) return;
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id > 0) notifyDownloadDone(id);
            }
        };
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        filter.addAction(ACTION_CANCEL_DOC_DOWNLOAD);
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, Context.RECEIVER_EXPORTED);
            else registerReceiver(downloadReceiver, filter);
        } catch (Throwable ignored) {}
    }

    private void notifyDownloadDone(long id) {
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) return;
        String name = downloadNames.get(id);
        String local = "";
        String mime = "";
        int status = -1;
        android.database.Cursor c = null;
        try {
            c = dm.query(new DownloadManager.Query().setFilterById(id));
            if (c != null && c.moveToFirst()) {
                status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                local = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI));
                mime = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE));
                String title = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
                if (TextUtils.isEmpty(name)) name = title;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        downloadNames.remove(id);
        if (status != DownloadManager.STATUS_SUCCESSFUL || TextUtils.isEmpty(name)) return;
        String path = local != null && local.startsWith("file://") ? Uri.parse(local).getPath() : "";
        boolean apk = (mime != null && mime.contains("android.package-archive"))
                || name.toLowerCase(java.util.Locale.US).endsWith(".apk");
        if (!apk) return;
        Bitmap icon = apkIcon(path);
        Uri target = TextUtils.isEmpty(path) ? null : apkUri(path);
        if (target == null) {
            try { target = dm.getUriForDownloadedFile(id); } catch (Throwable ignored) {}
        }
        if (target == null) return;
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.setDataAndType(target, "application/vnd.android.package-archive");
        PendingIntent installPi = PendingIntent.getActivity(this, (int) (1000 + id), install,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent del = new Intent(this, ShellActivity.class)
                .setAction(ACTION_DELETE_DOWNLOAD)
                .putExtra(EXTRA_DOWNLOAD_ID, id)
                .putExtra(EXTRA_DOWNLOAD_PATH, path)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent delPi = PendingIntent.getActivity(this, (int) (2000 + id), del,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        ensureDownloadChannel();
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_DOWNLOAD) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("下载完成")
                .setContentText(name)
                .setAutoCancel(true)
                .setContentIntent(installPi)
                .addAction(android.R.drawable.ic_menu_set_as, "立即安装", installPi)
                .addAction(android.R.drawable.ic_menu_delete, "删除", delPi);
        if (icon != null) b.setLargeIcon(icon);
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify((int) (1000 + id), b.build());
    }

    private void ensureDownloadChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CH_DOWNLOAD) == null) {
            NotificationChannel ch = new NotificationChannel(CH_DOWNLOAD, "下载通知", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("APK 下载完成后的安装与删除");
            nm.createNotificationChannel(ch);
        }
    }

    private Uri apkUri(String path) {
        File f = TextUtils.isEmpty(path) ? null : new File(path);
        if (f == null || !f.exists()) return null;
        try { return FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f); }
        catch (Throwable ignored) { return null; }
    }

    private Bitmap apkIcon(String path) {
        if (TextUtils.isEmpty(path)) return null;
        try {
            PackageManager pm = getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(path, 0);
            if (pi == null || pi.applicationInfo == null) return null;
            ApplicationInfo ai = pi.applicationInfo;
            ai.sourceDir = path;
            ai.publicSourceDir = path;
            Drawable d = ai.loadIcon(pm);
            if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
            int w = Math.max(1, d.getIntrinsicWidth());
            int h = Math.max(1, d.getIntrinsicHeight());
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, w, h);
            d.draw(new android.graphics.Canvas(b));
            return b;
        } catch (Throwable ignored) { return null; }
    }

    private void startDocDownload(Uri target, String url, String ua, String mime, String name) {
        docDownloadCanceled = false;
        final long nid = ++docDownloadNotifId;
        ensureDownloadChannel();
        new Thread(() -> {
            HttpURLConnection c = null;
            java.io.OutputStream out = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(true);
                if (!TextUtils.isEmpty(ua)) c.setRequestProperty("User-Agent", ua);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (!TextUtils.isEmpty(cookie)) c.setRequestProperty("Cookie", cookie);
                c.connect();
                int total = c.getContentLength();
                out = getContentResolver().openOutputStream(target, "w");
                if (out == null) throw new java.io.IOException("无法写入所选位置");
                InputStream in = c.getInputStream();
                byte[] buf = new byte[8192];
                long done = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (docDownloadCanceled) throw new java.io.IOException("已取消");
                    out.write(buf, 0, n);
                    done += n;
                    if (total > 0) showDocProgress(nid, name, (int) (done * 100 / total));
                }
                out.flush();
                showDocDone(nid, target, name, mime);
                runOnUiThread(() -> Toast.makeText(ShellActivity.this, "下载完成", Toast.LENGTH_SHORT).show());
            } catch (Throwable t) {
                try { if (out != null) out.close(); } catch (Throwable ignored) {}
                if (docDownloadCanceled) {
                    try { getContentResolver().delete(target, null, null); } catch (Throwable ignored) {}
                    runOnUiThread(() -> Toast.makeText(ShellActivity.this, "已取消下载", Toast.LENGTH_SHORT).show());
                } else {
                    runOnUiThread(() -> Toast.makeText(ShellActivity.this, "下载失败", Toast.LENGTH_SHORT).show());
                }
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel((int) nid);
            } finally {
                try { if (out != null) out.close(); } catch (Throwable ignored) {}
                if (c != null) c.disconnect();
            }
        }, "qf-doc-download").start();
    }

    private void showDocProgress(long nid, String name, int pct) {
        runOnUiThread(() -> {
            try {
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(this, CH_DOWNLOAD) : new Notification.Builder(this);
                Intent cancel = new Intent(ACTION_CANCEL_DOC_DOWNLOAD).setPackage(getPackageName());
                PendingIntent cp = PendingIntent.getBroadcast(this, (int) nid, cancel,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                b.setSmallIcon(android.R.drawable.stat_sys_download).setOngoing(true)
                        .setContentTitle(name).setContentText(pct + "%")
                        .setProgress(100, Math.max(0, Math.min(100, pct)), false)
                        .addAction(android.R.drawable.ic_menu_close_clear_cancel, "取消", cp);
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.notify((int) nid, b.build());
            } catch (Throwable ignored) {}
        });
    }

    private void showDocDone(long nid, Uri target, String name, String mime) {
        runOnUiThread(() -> {
            try {
                Intent open = new Intent(Intent.ACTION_VIEW).setDataAndType(target,
                        TextUtils.isEmpty(mime) ? "*/*" : mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent op = PendingIntent.getActivity(this, (int) nid, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Intent del = new Intent(this, ShellActivity.class).setAction(ACTION_DELETE_DOC)
                        .putExtra("doc_uri", target.toString()).putExtra("doc_id", nid)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                PendingIntent dp = PendingIntent.getActivity(this, (int) nid + 5000, del,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(this, CH_DOWNLOAD) : new Notification.Builder(this);
                boolean apk = (mime != null && mime.contains("android.package-archive"))
                        || name.toLowerCase(java.util.Locale.US).endsWith(".apk");
                b.setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true)
                        .setContentTitle("下载完成").setContentText(name).setContentIntent(op)
                        .addAction(android.R.drawable.ic_menu_view, apk ? "立即安装" : "打开", op)
                        .addAction(android.R.drawable.ic_menu_delete, "删除", dp);
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.notify((int) nid, b.build());
            } catch (Throwable ignored) {}
        });
    }

    private class Download implements DownloadListener {
        @Override
        public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                    String mimetype, long contentLength) {
            if (!cfg.downloads) {
                Toast.makeText(ShellActivity.this, "该应用未开启下载", Toast.LENGTH_SHORT).show();
                return;
            }
            String guessed = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimetype);
            if ("ask".equals(cfg.downloadLocation)) {
                // “每次选择”：先让用户选保存位置（可落到任意 SAF 目录/网盘/自定义文件夹），
                // 再自己流式下载到该 URI；DownloadManager 不支持 content:// 目标。
                pendingDocUrl = url;
                pendingDocUa = userAgent;
                pendingDocMime = mimetype;
                pendingDocName = guessed;
                try {
                    Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    create.addCategory(Intent.CATEGORY_OPENABLE);
                    create.setType(TextUtils.isEmpty(mimetype) ? "*/*" : mimetype);
                    create.putExtra(Intent.EXTRA_TITLE, guessed);
                    startActivityForResult(create, REQ_DL_DOC);
                } catch (Throwable t) {
                    pendingDocUrl = null;
                    Toast.makeText(ShellActivity.this, "无法打开保存位置选择器", Toast.LENGTH_SHORT).show();
                }
                return;
            }
            try {
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                r.setMimeType(mimetype);
                String name = guessed;
                r.setTitle(name);
                r.setDescription("正在下载");
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                if ("app".equals(cfg.downloadLocation)) {
                    r.setDestinationInExternalFilesDir(ShellActivity.this, Environment.DIRECTORY_DOWNLOADS, name);
                } else {
                    // 系统下载和“每次选择”的普通链接都先落到系统下载目录；
                    // Blob/网页生成文件的“每次选择”由 Qf.saveFile 走 CREATE_DOCUMENT。
                    r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                }
                r.addRequestHeader("User-Agent", userAgent == null ? prepareUa("") : userAgent);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (!TextUtils.isEmpty(cookie)) r.addRequestHeader("Cookie", cookie);
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm != null) {
                    long id = dm.enqueue(r);
                    downloadNames.put(id, name);
                    Toast.makeText(ShellActivity.this, "已开始下载", Toast.LENGTH_SHORT).show();
                }
            } catch (Throwable t) {
                Toast.makeText(ShellActivity.this, "下载失败", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void showErrorOnce(WebView view, String url, String desc) {
        if (view == null || !erroredPages.add(view)) return;
        try {
            view.loadDataWithBaseURL(null, errorHtml("网页无法打开", url, desc),
                    "text/html", "utf-8", null);
        } catch (Throwable ignored) {
        }
        if (progress != null) progress.setVisibility(View.GONE);
        Page p = pageOf(view);
        if (p != null && p.refresh != null) p.refresh.setRefreshing(false);
        finishPageLoading(p);
        dismissSplash();
    }

    private Page pageOf(WebView view) {
        for (Page p : pages) if (p.web == view) return p;
        return null;
    }

    private void inject(WebView w) {
        try {
            String js = QfConfig.readAsset(this, "qf/qf.js");
            JSONObject env = new JSONObject();
            env.put("appName", cfg.appName);
            env.put("packageName", cfg.packageName);
            env.put("versionName", cfg.versionName);
            env.put("versionCode", cfg.versionCode);
            env.put("darkMode", cfg.darkMode);
            env.put("deviceName", cfg.deviceName);
            env.put("deviceModel", cfg.deviceModel);
            env.put("deviceWidth", cfg.deviceWidth);
            env.put("deviceHeight", cfg.deviceHeight);
            env.put("deviceDpr", cfg.deviceDpr);
            env.put("browserUa", cfg.browserUa);
            env.put("ua", prepareUa(""));
            env.put("clipboardBridge", cfg.clipboardBridge);
            env.put("notificationBridge", cfg.notificationBridge);
            env.put("webShare", cfg.webShare);
            env.put("corsBypass", cfg.corsBypass);
            env.put("blobDownload", cfg.blobDownload);
            env.put("base64Decode", cfg.base64Decode);
            env.put("imageRepair", cfg.imageRepair);
            env.put("scrollMemory", cfg.scrollMemory);
            String prefix = "window.QF_CONFIG=" + env + ";";
            w.evaluateJavascript(prefix + "\n" + js, null);
            if (cfg.notifications && cfg.notificationBridge) {
                // 把网页 Notification API 接到本地系统通知；无服务器时无法实现远端推送。
                w.evaluateJavascript("(function(){if(window.__qfNotifyShim)return;window.__qfNotifyShim=1;"
                        + "function QfNotification(title,opts){opts=opts||{};"
                        + "try{window.Qf.notify(String(title),String(opts.body||''));}catch(e){}}"
                        + "QfNotification.permission='granted';"
                        + "QfNotification.requestPermission=function(cb){if(cb)cb('granted');return Promise.resolve('granted');};"
                        + "try{Object.defineProperty(QfNotification,'prototype',{value:(window.Notification&&window.Notification.prototype)||{}});}catch(e){}"
                        + "window.Notification=QfNotification;})()", null);
            }
            // 降低被识别为 WebView 的概率；无法做到数学意义上的 100% 隐身。
            if (cfg.kernelSpoof) {
                w.evaluateJavascript("(function(){try{"
                        + "if(!window.chrome)window.chrome={runtime:{}};"
                        + "Object.defineProperty(navigator,'webdriver',{get:function(){return false},configurable:true});"
                        // 部分站点会直接检查 plugins/mimeTypes 是否为空来判断 WebView。
                        + "try{if(!navigator.plugins||navigator.plugins.length===0)Object.defineProperty(navigator,'plugins',{get:function(){return [1,2,3,4,5]}});}catch(e){}"
                        + "try{if(!navigator.mimeTypes||navigator.mimeTypes.length===0)Object.defineProperty(navigator,'mimeTypes',{get:function(){return [1,2]}});}catch(e){}"
                        + "}catch(e){}})()", null);
            }
            // 自动适配屏幕：重写 viewport，宽图/视频不溢出，宽表格在卡片内横向滚动。
            w.evaluateJavascript("(function(){try{"
                    + "var m=document.querySelector('meta[name=\"viewport\"]');"
                    + "if(!m){m=document.createElement('meta');m.name='viewport';(document.head||document.documentElement).appendChild(m);}"
                    // 保留页面自己的 viewport-fit/缩放设置，只把布局宽度改成设备宽度，避免强制缩放导致字变小。
                    + "var vc=m.content||'';var qfMode=" + jsStr(cfg.viewportMode) + ";var qfW='device-width';var qfH='';"
                    + "if(qfMode==='980'||qfMode==='unity'){qfW='980';}"
                    + "else if(qfMode==='custom'&&(" + Math.max(1, cfg.viewportWidth) + ">0)){qfW='" + Math.max(1, cfg.viewportWidth) + "';"
                    + "if(" + Math.max(0, cfg.viewportHeight) + ">0)qfH=',height=" + Math.max(0, cfg.viewportHeight) + "';}"
                    + "if(/width\\s*=/.test(vc)){vc=vc.replace(/width\\s*=\\s*[^,;]+/,'width='+qfW);}else{vc='width='+qfW+',initial-scale=1'+(vc?','+vc:'');}"
                    + "if(qfH&&!/height\\s*=/.test(vc)){vc+=qfH;}"
                    + "m.content=vc;"
                    + "var old=document.getElementById('qf-fit');if(old)old.remove();"
                    + "var st=document.createElement('style');st.id='qf-fit';"
                    + "st.textContent='html,body{max-width:100vw!important;overflow-x:hidden!important;}"
                    // 只限制超宽，绝不强制 height:auto：验证码/地图/富文本常用固定高度的
                    // iframe/canvas，height:auto 会把它们压成一条，验证码就只剩上半截。
                    + "img,canvas,svg,iframe,object,embed{max-width:100%!important;}"
                    + "video{max-width:100%!important;}"
                    + "table{display:block!important;max-width:100%!important;overflow-x:auto!important;}"
                    + "pre{white-space:pre-wrap!important;word-break:break-word!important;}"
                    + "body *{box-sizing:border-box;}';"
                    + "(document.head||document.documentElement).appendChild(st);"
                    + "document.documentElement.style.overflowX='hidden';"
                    + "}catch(e){}})()", null);
            if (!TextUtils.isEmpty(cfg.injectCss)) {
                String css = cfg.injectCss.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ");
                w.evaluateJavascript("(function(){var s=document.createElement('style');s.textContent='"
                        + css + "';document.documentElement.appendChild(s)})()", null);
            }
            if (cfg.darkMode) {
                w.evaluateJavascript("(function(){if(document.getElementById('qf-dark'))return;"
                        + "var s=document.createElement('style');s.id='qf-dark';"
                        + "s.textContent='html{filter:invert(1) hue-rotate(180deg)!important;background:#111!important}"
                        + "img,video,picture,canvas,svg,iframe{filter:invert(1) hue-rotate(180deg)!important}';"
                        + "document.documentElement.appendChild(s)})()", null);
            }
            if (!TextUtils.isEmpty(cfg.injectJs)) w.evaluateJavascript(cfg.injectJs, null);
        } catch (Throwable ignored) {
        }
    }

    /** 支持 theme-color 常见的 rgb()/rgba()/hsl() 写法；解析失败回退壳背景。 */
    private static int parseCssColor(String value, int fallback) {
        try {
            String v = value.trim().toLowerCase(java.util.Locale.US);
            int open = v.indexOf('('), close = v.lastIndexOf(')');
            if (open < 0 || close <= open) return fallback;
            String[] parts = v.substring(open + 1, close).split(",");
            if (v.startsWith("rgb")) {
                int r = (int) Float.parseFloat(parts[0].trim());
                int g = (int) Float.parseFloat(parts[1].trim());
                int b = (int) Float.parseFloat(parts[2].trim());
                return Color.rgb(Math.max(0, Math.min(255, r)), Math.max(0, Math.min(255, g)), Math.max(0, Math.min(255, b)));
            }
            if (v.startsWith("hsl")) {
                float h = Float.parseFloat(parts[0].trim());
                float sat = Float.parseFloat(parts[1].replace("%", "").trim()) / 100f;
                float light = Float.parseFloat(parts[2].replace("%", "").trim()) / 100f;
                return hslToColor(h, sat, light);
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static int hslToColor(float h, float s, float l) {
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = l - c / 2f;
        float r, g, b;
        if (h < 60) { r = c; g = x; b = 0; }
        else if (h < 120) { r = x; g = c; b = 0; }
        else if (h < 180) { r = 0; g = c; b = x; }
        else if (h < 240) { r = 0; g = x; b = c; }
        else if (h < 300) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        return Color.rgb((int) ((r + m) * 255), (int) ((g + m) * 255), (int) ((b + m) * 255));
    }

    private void readThemeColor(WebView w) {
        try {
            w.evaluateJavascript("(function(){var m=document.querySelector('meta[name=\"theme-color\"]');"
                    + "return m?m.content:''})()", value -> {
                if (value == null) return;
                String s = value.replace("\"", "").trim();
                if (!cfg.fullScreen) {
                    try {
                        int color = shellBg;
                        if (s.startsWith("#") && (s.length() == 7 || s.length() == 4)) {
                            color = Color.parseColor(s);
                        } else if (s.startsWith("rgb") || s.startsWith("hsl")) {
                            color = parseCssColor(s, shellBg);
                        }
                        // 非沉浸式：状态栏区域由根布局的上内边距露出 root 背景。
                        // 用网页自己的 theme-color，而不是固定白/黑，页面和状态栏才会连成一体；
                        // 页面没有 theme-color 时必须回到壳背景，不能残留上一页的配色。
                        root.setBackgroundColor(color);
                        getWindow().setStatusBarColor(color);
                        WindowInsetsControllerCompat wic = WindowCompat.getInsetsController(
                                getWindow(), getWindow().getDecorView());
                        wic.setAppearanceLightStatusBars(isLight(color));
                        wic.setAppearanceLightNavigationBars(isLight(color));
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private String errorHtml(String title, String url, String desc) {
        if (!TextUtils.isEmpty(cfg.errorHtml)) {
            return cfg.errorHtml.replace("{{title}}", TextUtils.isEmpty(title) ? "网页无法打开" : title)
                    .replace("{{url}}", url == null ? "" : url)
                    .replace("{{message}}", desc == null ? "" : desc);
        }
        String safeTitle = TextUtils.htmlEncode(title == null ? "网页无法打开" : title);
        String safeUrl = TextUtils.htmlEncode(url == null ? "" : url);
        String safeDesc = TextUtils.htmlEncode(desc == null ? "" : desc);
        return "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>html,body{margin:0;height:100%;font-family:-apple-system,'Segoe UI',sans-serif;background:#F7FAFF;color:#1B2430}"
                + "body{display:flex;align-items:center;justify-content:center;padding:28px;box-sizing:border-box}"
                + ".box{max-width:360px;text-align:center}.dot{width:62px;height:62px;border-radius:20px;background:#2F6BFF;"
                + "display:flex;align-items:center;justify-content:center;margin:0 auto 18px;color:white;font-size:30px}"
                + "h1{font-size:19px;margin:0 0 8px}p{font-size:13px;line-height:1.7;color:#6E7785;margin:0}"
                + "button{margin-top:22px;border:0;border-radius:12px;background:#2F6BFF;color:white;font-size:14px;padding:11px 22px}"
                + "</style></head><body><div class='box'><div class='dot'>!</div><h1>" + safeTitle + "</h1>"
                + "<p>" + safeDesc + "</p><p style='margin-top:8px;word-break:break-all'>" + safeUrl + "</p>"
                + "<button onclick='location.reload()'>重新加载</button></div></body></html>";
    }

    /** 请求系统把 4x2 小组件固定到桌面；不支持时返回 false。 */
    public boolean createWidget() {
        try {
            if (Build.VERSION.SDK_INT < 26 || !cfg.widget) return false;
            AppWidgetManager manager = AppWidgetManager.getInstance(this);
            if (manager == null || !manager.isRequestPinAppWidgetSupported()) return false;
            ComponentName provider = new ComponentName(this, ShellWidgetProvider.class);
            return manager.requestPinAppWidget(provider, null, null);
        } catch (Throwable t) {
            return false;
        }
    }

    private void maybeCreateShortcut() {
        try {
            SharedPreferences sp = getSharedPreferences("qf_shell", MODE_PRIVATE);
            if (sp.getBoolean("shortcut_requested", false)) return;
            createShortcut();
            sp.edit().putBoolean("shortcut_requested", true).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 请求系统添加桌面快捷方式；是否出现确认框由桌面决定。 */
    public boolean createShortcut() {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                ShortcutManager sm = (ShortcutManager) getSystemService(SHORTCUT_SERVICE);
                if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
                Intent launch = new Intent(this, ShellActivity.class);
                launch.setAction(Intent.ACTION_MAIN);
                launch.addCategory(Intent.CATEGORY_LAUNCHER);
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                ShortcutInfo info = new ShortcutInfo.Builder(this, "qf_webapp")
                        .setShortLabel(cfg.appName)
                        .setLongLabel(cfg.appName)
                        .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                        .setIntent(launch)
                        .build();
                return sm.requestPinShortcut(info, null);
            }
            Intent launch = new Intent(this, ShellActivity.class);
            launch.setAction(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            Intent add = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            add.putExtra(Intent.EXTRA_SHORTCUT_INTENT, launch);
            add.putExtra(Intent.EXTRA_SHORTCUT_NAME, cfg.appName);
            add.putExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE,
                    Intent.ShortcutIconResource.fromContext(this, R.mipmap.ic_launcher));
            add.putExtra("duplicate", false);
            sendBroadcast(add);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private View buildSplash() {
        FrameLayout s = new FrameLayout(this);
        // 现代应用冷启动只展示图标：默认浅色近白/深色近黑，不再默认整屏铺主题蓝。
        // 用户在配置里主动选了启动色时才使用该颜色，不能把默认蓝色强加给所有应用。
        int splashBg = cfg.splashBg;
        if (cfg.darkMode && splashBg == 0xFFF7FAFF) splashBg = 0xFF0F1115;
        s.setBackgroundColor(splashBg);

        boolean hasImage = false;
        try (InputStream in = getAssets().open("qf/splash.png")) {
            Bitmap b = BitmapFactory.decodeStream(in);
            if (b != null) {
                ImageView bg = new ImageView(this);
                bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
                bg.setImageBitmap(b);
                s.addView(bg, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                hasImage = true;
            }
        } catch (Throwable ignored) {
        }

        if (!hasImage) {
            ImageView icon = new ImageView(this);
            try {
                icon.setImageResource(R.mipmap.ic_launcher);
            } catch (Throwable ignored) {
            }
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(104), dp(104));
            ilp.gravity = Gravity.CENTER;
            s.addView(icon, ilp);
        }
        s.setOnClickListener(v -> dismissSplash());
        return s;
    }

    private void dismissSplash() {
        if (splashDone) return;
        splashDone = true;
        if (splash != null) {
            splash.animate().alpha(0f).setDuration(180).withEndAction(() -> {
                try {
                    root.removeView(splash);
                } catch (Throwable ignored) {
                }
                splash = null;
            }).start();
        }
    }

    public void askPermissions(String[] perms, Runnable granted, Runnable denied) {
        Runnable work = () -> askPermissionsOnUi(perms, granted, denied);
        if (Looper.myLooper() == Looper.getMainLooper()) work.run();
        else runOnUiThread(work);
    }

    private void askPermissionsOnUi(String[] perms, Runnable granted, Runnable denied) {
        List<String> need = new ArrayList<>();
        if (perms != null) {
            for (String p : perms) {
                if (!TextUtils.isEmpty(p) && ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                    need.add(p);
                }
            }
        }
        if (need.isEmpty()) {
            if (granted != null) granted.run();
            return;
        }
        pendingPermGrant = granted;
        pendingPermDenied = denied;
        try {
            requestPermissions(need.toArray(new String[0]), 4301);
        } catch (Throwable t) {
            pendingPermGrant = null;
            pendingPermDenied = null;
            if (denied != null) denied.run();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != 4301) return;
        boolean all = true;
        for (int r : grantResults) {
            if (r != PackageManager.PERMISSION_GRANTED) {
                all = false;
                break;
            }
        }
        Runnable g = pendingPermGrant;
        Runnable d = pendingPermDenied;
        pendingPermGrant = null;
        pendingPermDenied = null;
        if (all) {
            if (g != null) g.run();
        } else {
            if (d != null) d.run();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DL_DOC) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null && pendingDocUrl != null) {
                Uri target = data.getData();
                String url = pendingDocUrl, ua = pendingDocUa, mime = pendingDocMime, name = pendingDocName;
                pendingDocUrl = null;
                startDocDownload(target, url, ua, mime, name);
            } else {
                pendingDocUrl = null;
                Toast.makeText(this, "已取消下载", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (requestCode == 4204 && fileCallback != null) {
            Uri[] uris = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    uris = new Uri[count];
                    for (int i = 0; i < count; i++) uris[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) {
                    uris = new Uri[]{data.getData()};
                }
            }
            fileCallback.onReceiveValue(uris);
            fileCallback = null;
            return;
        }
        for (QfBridge b : bridges) b.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        Page p = pages.isEmpty() ? null : pages.get(current);
        if (p != null && p.web != null && p.web.canGoBack()) {
            p.web.goBack();
            return;
        }
        if (pages.size() > 1 && current != 0) {
            select(0, false);
            return;
        }
        switch (cfg.backBehavior == null ? "confirm" : cfg.backBehavior) {
            case "minimize":
                moveTaskToBack(true);
                break;
            case "exit":
                finish();
                break;
            default:
                showQfAlert(new AlertDialog.Builder(this)
                        .setTitle("退出应用")
                        .setMessage("确定要退出吗？")
                        .setPositiveButton("退出", (d, w) -> finish())
                        .setNegativeButton("取消", null));
        }
    }

    /** 系统原生弹窗；圆角模式只改窗口背景，保留系统 AlertDialog 的交互与文案。 */
    private void showQfAlert(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.show();
        if (!"system_round".equals(cfg.dialogStyle)) return;
        Window w = dialog.getWindow();
        if (w == null) return;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cfg.darkMode ? 0xFF1E293B : 0xFFFFFFFF);
        bg.setCornerRadius(dp(20));
        w.setBackgroundDrawable(bg);
        View decor = w.getDecorView();
        decor.setPadding(dp(4), dp(4), dp(4), dp(4));
        if (Build.VERSION.SDK_INT >= 21) decor.setClipToOutline(true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        String action = intent.getAction() == null ? "" : intent.getAction();
        if (ACTION_DELETE_DOC.equals(action)) {
            String uriText = intent.getStringExtra("doc_uri");
            long nid = intent.getLongExtra("doc_id", -1L);
            if (!TextUtils.isEmpty(uriText)) {
                try { getContentResolver().delete(Uri.parse(uriText), null, null); } catch (Throwable ignored) {}
            }
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nid > 0) nm.cancel((int) nid);
            Toast.makeText(this, "已删除文件", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ACTION_DELETE_DOWNLOAD.equals(action)) {
            long id = intent.getLongExtra(EXTRA_DOWNLOAD_ID, -1L);
            String path = intent.getStringExtra(EXTRA_DOWNLOAD_PATH);
            try {
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm != null && id > 0) dm.remove(id);
            } catch (Throwable ignored) {}
            if (!TextUtils.isEmpty(path)) {
                try { new File(path).delete(); } catch (Throwable ignored) {}
            }
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && id > 0) nm.cancel((int) (1000 + id));
            Toast.makeText(this, "已删除下载文件", Toast.LENGTH_SHORT).show();
            return;
        }
        if (pages.isEmpty()) return;
        // 外部应用可显式拉起壳，但绝不允许把 javascript:/file:/content: 直接塞进
        // 当前已登录页面执行。只接受 http/https；分享文本里提取到的链接也走同一白名单。
        Uri data = intent.getData();
        String target = data == null ? "" : data.toString();
        if ("android.intent.action.SEND".equals(action)) {
            if (!cfg.receiveShare) return;
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (!TextUtils.isEmpty(text)) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://[^\\s]+")
                        .matcher(text);
                if (m.find()) target = m.group();
            }
        }
        if (cfg.appCallback && data != null) {
            String callback = data.getQueryParameter("url");
            if (!TextUtils.isEmpty(callback)) target = callback;
        }
        if (TextUtils.isEmpty(target)) return;
        Uri parsed = Uri.parse(target);
        String scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase();
        if (cfg.openFile && "android.intent.action.VIEW".equals(action)
                && ("content".equals(scheme) || "file".equals(scheme))) {
            Page filePage = pages.get(current);
            if (filePage != null && filePage.web != null) {
                filePage.web.loadUrl(target);
                return;
            }
        }
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            Toast.makeText(this, "已拒绝不安全的页面跳转", Toast.LENGTH_SHORT).show();
            return;
        }
        Page p = pages.get(current);
        if (p != null && p.web != null) {
            p.url = target;
            p.web.loadUrl(target);
        }
    }

    @Override
    protected void onDestroy() {
        if (downloadReceiver != null) {
            try { unregisterReceiver(downloadReceiver); } catch (Throwable ignored) {}
            downloadReceiver = null;
        }
        for (QfBridge b : bridges) {
            try {
                b.release();
            } catch (Throwable ignored) {
            }
        }
        for (Page p : pages) {
            try {
                p.web.destroy();
            } catch (Throwable ignored) {
            }
        }
        try {
            if (!cfg.cookiePersist) {
                CookieManager.getInstance().removeAllCookies(null);
                CookieManager.getInstance().flush();
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private static boolean isLight(int color) {
        double y = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return y > 0.65;
    }
}
