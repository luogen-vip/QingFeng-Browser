package com.qingfeng.packer.shell;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;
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
import java.security.MessageDigest;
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

import androidx.core.app.NotificationCompat;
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
import java.security.MessageDigest;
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
    // 新渠道 ID：旧安装可能已经把 qf_download_done 调成静默/关闭，新版本用独立渠道保证重新可见。
    private static final String CH_DOWNLOAD_DONE = "qf_download_done_v2";
    private static final String ACTION_CANCEL_DOC_DOWNLOAD = "com.qingfeng.packer.shell.CANCEL_DOC_DOWNLOAD";
    private static final String ACTION_DELETE_DOC = "com.qingfeng.packer.shell.DELETE_DOC";
    private static final int REQ_DL_DOC = 9101;
    static final String ACTION_NOTIFY_OPEN = "com.qingfeng.packer.shell.NOTIFY_OPEN";
    static final String ACTION_NOTIFY_ACTION = "com.qingfeng.packer.shell.NOTIFY_ACTION";
    static final String ACTION_MEDIA_TOGGLE = "com.qingfeng.packer.shell.MEDIA_TOGGLE";
    static final String ACTION_MEDIA_PREV = "com.qingfeng.packer.shell.MEDIA_PREV";
    static final String ACTION_MEDIA_NEXT = "com.qingfeng.packer.shell.MEDIA_NEXT";
    static final String EXTRA_NOTIFY_URL = "qf_notify_url";
    static final String EXTRA_NOTIFY_TAG = "qf_notify_tag";
    static final String EXTRA_NOTIFY_ACTION = "qf_notify_action";
    private static final int NOTIFY_BADGE_ID = 999999;
    private static final int REQ_BIOMETRIC = 9401;
    private final Map<Long, String> downloadNames = new HashMap<>();
    private BroadcastReceiver downloadReceiver;
    private LinearLayout dlPanel;
    private TextView dlText;
    private int dlPanelSeq = 0;
    private final java.util.ArrayDeque<Runnable> downloadDialogs = new java.util.ArrayDeque<>();
    private boolean downloadDialogShowing = false;
    private final Handler dlUiHandler = new Handler(Looper.getMainLooper());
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
    private View inAppNotice;
    private Runnable inAppNoticeHide;
    private int badgeCount;
    private String sharedContent = "";
    private MediaSession mediaSession;
    private boolean mediaPlaying;
    private String pendingBiometricCallback;
    private AudioManager audioManager;
    private AudioFocusRequest audioFocusRequest;
    private PhoneStateListener phoneListener;
    private boolean pausedForCall;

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
        try {
            Intent launch = getIntent();
            if (launch != null && Intent.ACTION_SEND.equals(launch.getAction())) {
                String text = launch.getStringExtra(Intent.EXTRA_TEXT);
                if (!TextUtils.isEmpty(text)) sharedContent = text;
            }
        } catch (Throwable ignored) {
        }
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
        ensureDownloadChannel();
        registerPhoneListener();
        if (Build.VERSION.SDK_INT >= 33 && (cfg.downloads || cfg.notifications)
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

    void showInAppNotice(String title, String body, String clickUrl, String tag, int progress) {
        if (isFinishing() || root == null) return;
        runOnUiThread(() -> {
            try {
                hideInAppNotice();
                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(16), dp(11), dp(10), dp(11));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(cfg.darkMode ? 0xFF1E293B : 0xFFFFFFFF);
                bg.setCornerRadius(dp(16));
                bg.setStroke(dp(1), cfg.themeColor);
                card.setBackground(bg);
                card.setElevation(dp(10));
                TextView t = new TextView(this);
                t.setText(title == null ? "" : title);
                t.setTextColor(cfg.darkMode ? 0xFFF1F5F9 : 0xFF111827);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                t.setTypeface(Typeface.DEFAULT_BOLD);
                t.setMaxLines(2);
                card.addView(t, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                if (body != null && !body.trim().isEmpty()) {
                    TextView b = new TextView(this);
                    b.setText(body);
                    b.setTextColor(cfg.darkMode ? 0xFFCBD5E1 : 0xFF475569);
                    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                    b.setMaxLines(3);
                    b.setPadding(0, dp(3), 0, 0);
                    card.addView(b, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
                if (progress >= 0) {
                    ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                    pb.setMax(100);
                    pb.setProgress(Math.max(0, Math.min(100, progress)));
                    pb.setProgressTintList(android.content.res.ColorStateList.valueOf(cfg.themeColor));
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
                    plp.topMargin = dp(7);
                    card.addView(pb, plp);
                }
                TextView close = new TextView(this);
                close.setText("关闭");
                close.setTextColor(cfg.themeColor);
                close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                close.setPadding(dp(10), dp(8), dp(8), dp(8));
                close.setOnClickListener(v -> hideInAppNotice());
                FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.gravity = Gravity.END | Gravity.TOP;
                card.addView(close, clp);
                card.setOnClickListener(v -> {
                    hideInAppNotice();
                    if (clickUrl != null && !clickUrl.trim().isEmpty()) openNotificationUrl(clickUrl, tag);
                });
                inAppNotice = card;
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.gravity = Gravity.TOP;
                lp.leftMargin = dp(10);
                lp.rightMargin = dp(10);
                lp.topMargin = dp(cfg.showProgress ? 8 : 8);
                root.addView(card, lp);
                inAppNoticeHide = () -> {
                    if (inAppNotice == card) hideInAppNotice();
                };
                dlUiHandler.postDelayed(inAppNoticeHide, progress >= 0 && progress < 100 ? 15000 : 5000);
            } catch (Throwable ignored) {
            }
        });
    }

    private void hideInAppNotice() {
        try {
            if (inAppNoticeHide != null) dlUiHandler.removeCallbacks(inAppNoticeHide);
            inAppNoticeHide = null;
            if (inAppNotice != null && inAppNotice.getParent() instanceof ViewGroup) {
                ((ViewGroup) inAppNotice.getParent()).removeView(inAppNotice);
            }
            inAppNotice = null;
        } catch (Throwable ignored) {
        }
    }

    void setBadge(int count) {
        badgeCount = Math.max(0, count);
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (badgeCount == 0) {
                nm.cancel(NOTIFY_BADGE_ID);
                return;
            }
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            Intent open = new Intent(this, ShellActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, NOTIFY_BADGE_ID, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            NotificationCompat.Builder b = new NotificationCompat.Builder(this, ShellApp.CHANNEL_MESSAGE)
                    .setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle(badgeCount + " 条未读消息")
                    .setContentText(cfg.appName)
                    .setNumber(badgeCount)
                    .setSilent(true)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setContentIntent(pi);
            nm.notify(NOTIFY_BADGE_ID, b.build());
        } catch (Throwable ignored) {
        }
    }

    String getSharedContentJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("text", sharedContent == null ? "" : sharedContent);
            o.put("hasText", sharedContent != null && !sharedContent.isEmpty());
        } catch (Throwable ignored) {
        }
        return o.toString();
    }

    void updateMediaSession(JSONObject source) {
        final JSONObject payload = source == null ? new JSONObject() : source;
        runOnUiThread(() -> {
            try {
                JSONObject p = payload;
                if (mediaSession == null) {
                    mediaSession = new MediaSession(this, "QingFengMedia");
                    mediaSession.setCallback(new MediaSession.Callback() {
                        @Override public void onPlay() { sendMediaCommand("play"); }
                        @Override public void onPause() { sendMediaCommand("pause"); }
                        @Override public void onStop() { sendMediaCommand("stop"); }
                        @Override public void onSeekTo(long pos) { sendMediaCommand("seek:" + pos); }
                        @Override public void onSkipToNext() { sendMediaCommand("next"); }
                        @Override public void onSkipToPrevious() { sendMediaCommand("prev"); }
                    });
                    mediaSession.setActive(true);
                }
                String title = p.optString("title", cfg.appName);
                String artist = p.optString("artist", "");
                String album = p.optString("album", "");
                long duration = p.optLong("duration", 0L);
                long position = p.optLong("position", 0L);
                boolean playing = p.optBoolean("playing", false);
                mediaPlaying = playing;
                MediaMetadata.Builder md = new MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                        .putString(MediaMetadata.METADATA_KEY_ALBUM, album);
                if (duration > 0) md.putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
                mediaSession.setMetadata(md.build());
                int state = playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
                mediaSession.setPlaybackState(new PlaybackState.Builder()
                        .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                                | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_SKIP_TO_NEXT
                                | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                        .setState(state, Math.max(0, position), playing ? 1.0f : 0f)
                        .build());
                showMediaNotification(title, artist, playing);
                if (playing) requestAudioFocus(); else abandonAudioFocus();
            } catch (Throwable ignored) {
            }
        });
    }

    private void showMediaNotification(String title, String artist, boolean playing) {
        try {
            Intent open = new Intent(this, ShellActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 770001, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent toggle = new Intent(this, ShellActivity.class)
                    .setAction(ACTION_MEDIA_TOGGLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent tpi = PendingIntent.getActivity(this, 770002, toggle,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, ShellApp.CHANNEL_MEDIA);
            else b = new Notification.Builder(this);
            b.setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle(title == null ? cfg.appName : title)
                    .setContentText(artist == null ? "" : artist)
                    .setContentIntent(pi)
                    .setOnlyAlertOnce(true)
                    .setOngoing(playing)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .addAction(new Notification.Action.Builder(
                            Icon.createWithResource(this, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play),
                            playing ? "暂停" : "播放", tpi).build());
            if (mediaSession != null) {
                b.setStyle(new Notification.MediaStyle()
                        .setMediaSession(mediaSession.getSessionToken())
                        .setShowActionsInCompactView(0));
            }
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(770001, b.build());
        } catch (Throwable ignored) {
        }
    }

    private void sendMediaCommand(String command) {
        try {
            Page p = pages.get(current);
            if (p != null && p.web != null) {
                p.web.evaluateJavascript("(function(){try{if(window.__qfMediaCommand)window.__qfMediaCommand("
                        + JSONObject.quote(command) + ");}catch(e){}})()", null);
            }
        } catch (Throwable ignored) {
        }
    }

    private void requestAudioFocus() {
        try {
            if (audioManager == null) audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audioManager == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                if (audioFocusRequest == null) {
                    audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                            .setOnAudioFocusChangeListener(change -> {
                                if (change == AudioManager.AUDIOFOCUS_LOSS
                                        || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                                    pausedForCall = mediaPlaying;
                                    sendMediaCommand("pause");
                                } else if (change == AudioManager.AUDIOFOCUS_GAIN && pausedForCall) {
                                    pausedForCall = false;
                                    sendMediaCommand("play");
                                }
                            }).build();
                }
                audioManager.requestAudioFocus(audioFocusRequest);
            } else {
                audioManager.requestAudioFocus(change -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        sendMediaCommand("pause");
                    }
                }, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
            }
        } catch (Throwable ignored) {
        }
    }

    private void abandonAudioFocus() {
        try {
            if (audioManager == null) return;
            if (Build.VERSION.SDK_INT >= 26 && audioFocusRequest != null) {
                audioManager.abandonAudioFocusRequest(audioFocusRequest);
            }
        } catch (Throwable ignored) {
        }
    }

    void clearMediaSession() {
        runOnUiThread(() -> {
            try {
                if (mediaSession != null) {
                    mediaSession.setActive(false);
                    mediaSession.release();
                    mediaSession = null;
                }
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(770001);
                abandonAudioFocus();
                mediaPlaying = false;
            } catch (Throwable ignored) {
            }
        });
    }

    void biometricAuth(String reason, String callbackId) {
        pendingBiometricCallback = callbackId;
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                CancellationSignal cs = new CancellationSignal();
                BiometricPrompt bp = new BiometricPrompt.Builder(this)
                        .setTitle("青枫安全验证")
                        .setSubtitle(reason == null ? "验证身份" : reason)
                        .setNegativeButton("取消", getMainExecutor(), (d, w) -> resolveBiometric(false, "用户取消"))
                        .build();
                bp.authenticate(cs, getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        resolveBiometric(true, "ok");
                    }
                    @Override public void onAuthenticationError(int code, CharSequence msg) {
                        resolveBiometric(false, msg == null ? "验证失败" : msg.toString());
                    }
                    @Override public void onAuthenticationFailed() {
                        // 保留对话框，等待用户重试；不立即回调失败。
                    }
                });
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            Intent i = km == null ? null : km.createConfirmDeviceCredentialIntent("青枫安全验证", reason);
            if (i != null) {
                startActivityForResult(i, REQ_BIOMETRIC);
                return;
            }
        } catch (Throwable ignored) {
        }
        resolveBiometric(false, "设备不支持生物识别");
    }

    private void resolveBiometric(boolean success, String message) {
        String cb = pendingBiometricCallback;
        pendingBiometricCallback = null;
        if (bridge != null) bridge.resolve(cb, success, success ? "true" : JSONObject.quote(message));
    }

    void captureScreenshot(String callbackId) {
        runOnUiThread(() -> {
            try {
                Page p = pages.get(current);
                if (p == null || p.web == null) throw new RuntimeException("没有页面");
                final WebView w = p.web;
                if (Build.VERSION.SDK_INT >= 26) {
                    // PixelCopy 不能直接抓 WebView；先抓整个窗口，再按 WebView 在窗口中的位置裁剪。
                    Window win = getWindow();
                    View decor = win.getDecorView();
                    int ww = Math.max(1, decor.getWidth());
                    int wh = Math.max(1, decor.getHeight());
                    Bitmap full = Bitmap.createBitmap(ww, wh, Bitmap.Config.ARGB_8888);
                    int[] loc = new int[2];
                    w.getLocationInWindow(loc);
                    android.view.PixelCopy.request(win, full, copyResult -> {
                        if (copyResult != android.view.PixelCopy.SUCCESS) {
                            resolveShot(callbackId, false, "截图失败");
                            return;
                        }
                        try {
                            int x = Math.max(0, loc[0]);
                            int y = Math.max(0, loc[1]);
                            int cw = Math.min(full.getWidth() - x, w.getWidth());
                            int ch = Math.min(full.getHeight() - y, w.getHeight());
                            if (cw <= 0 || ch <= 0) throw new RuntimeException("bad crop");
                            Bitmap crop = Bitmap.createBitmap(full, x, y, cw, ch);
                            saveScreenshot(crop, callbackId);
                        } catch (Throwable t) {
                            saveScreenshot(full, callbackId);
                        }
                    }, new Handler(Looper.getMainLooper()));
                } else {
                    Bitmap bmp = Bitmap.createBitmap(Math.max(1, w.getWidth()), Math.max(1, w.getHeight()), Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas c = new android.graphics.Canvas(bmp);
                    w.draw(c);
                    saveScreenshot(bmp, callbackId);
                }
            } catch (Throwable t) {
                resolveShot(callbackId, false, "截图失败");
            }
        });
    }

    private void saveScreenshot(Bitmap bmp, String callbackId) {
        try {
            File dir = new File(getCacheDir(), "shots");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "qf-shot-" + System.currentTimeMillis() + ".png");
            FileOutputStream out = new FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
            resolveShot(callbackId, true, f.getAbsolutePath());
        } catch (Throwable t) {
            resolveShot(callbackId, false, "保存截图失败");
        }
    }

    private void resolveShot(String cb, boolean ok, String data) {
        if (bridge != null) bridge.resolve(cb, ok, ok ? JSONObject.quote(data) : JSONObject.quote(data));
    }

    void setKeepScreenOnFlag(boolean on) {
        try {
            if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Throwable ignored) {
        }
    }

    private void registerPhoneListener() {
        try {
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return;
            TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null) return;
            phoneListener = new PhoneStateListener() {
                @Override public void onCallStateChanged(int state, String number) {
                    if (state == TelephonyManager.CALL_STATE_RINGING || state == TelephonyManager.CALL_STATE_OFFHOOK) {
                        if (mediaPlaying) {
                            pausedForCall = true;
                            sendMediaCommand("pause");
                        }
                    } else if (state == TelephonyManager.CALL_STATE_IDLE && pausedForCall) {
                        pausedForCall = false;
                        sendMediaCommand("play");
                    }
                }
            };
            tm.listen(phoneListener, PhoneStateListener.LISTEN_CALL_STATE);
        } catch (Throwable ignored) {
        }
    }

    void openNotificationUrl(String url, String tag) {
        if (url == null || url.trim().isEmpty()) return;
        try {
            Uri u = Uri.parse(url);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
            if (scheme.isEmpty()) {
                Page p = pages.get(current);
                if (p != null && p.web != null) p.web.loadUrl(url);
                return;
            }
            if ("http".equals(scheme) || "https".equals(scheme)) {
                Page p = pages.get(current);
                if (p != null && p.web != null) {
                    p.url = url;
                    p.web.loadUrl(url);
                }
            } else if (scheme.equals("intent")) {
                Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } else {
                startActivity(new Intent(Intent.ACTION_VIEW, u));
            }
        } catch (Throwable ignored) {
        }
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
        buildDownloadPanel(root, barH + dp(8));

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
        if (cfg.backState && !cfg.offline && !pages.isEmpty() && shellPrefs != null) {
            String last = shellPrefs.getString("last_url", "");
            if (!TextUtils.isEmpty(last)) {
                Uri u = Uri.parse(last);
                String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
                if ("http".equals(sc) || "https".equals(sc)) {
                    pages.get(0).url = last;
                }
            }
        }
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
            // 页面内部的轻量协议：myapp://open?url=...、myapp://close、myapp://share?text=...
            // 不注册系统 scheme，避免多个打包应用抢同一个 myapp://。
            if (scheme.equals("myapp") || scheme.equals("qfapp")) {
                if (handleQfScheme(uri)) return true;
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

        private boolean handleQfScheme(Uri uri) {
            try {
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(java.util.Locale.US);
                String path = uri.getPath() == null ? "" : uri.getPath();
                String action = host.isEmpty() ? path.replace("/", "") : host;
                if ("open".equals(action) || "webview".equals(action) || "route".equals(action)) {
                    String target = uri.getQueryParameter("url");
                    if (TextUtils.isEmpty(target)) target = uri.getQueryParameter("path");
                    if (!TextUtils.isEmpty(target)) {
                        Uri u = Uri.parse(target);
                        String sc = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
                        if ("http".equals(sc) || "https".equals(sc)) {
                            Page p = pages.get(current);
                            if (p != null && p.web != null) {
                                p.url = target;
                                p.web.loadUrl(target);
                            }
                            return true;
                        }
                    }
                    Toast.makeText(ShellActivity.this, "链接无效", Toast.LENGTH_SHORT).show();
                    return true;
                }
                if ("close".equals(action) || "exit".equals(action)) { finish(); return true; }
                if ("back".equals(action)) { onBackPressed(); return true; }
                if ("toast".equals(action)) {
                    String text = uri.getQueryParameter("text");
                    Toast.makeText(ShellActivity.this, text == null ? "" : text, Toast.LENGTH_SHORT).show();
                    return true;
                }
                if ("share".equals(action)) {
                    String text = uri.getQueryParameter("text");
                    if (TextUtils.isEmpty(text)) text = uri.getQueryParameter("url");
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
                    startActivity(Intent.createChooser(send, "分享"));
                    return true;
                }
                if ("browser".equals(action)) {
                    String target = uri.getQueryParameter("url");
                    if (!TextUtils.isEmpty(target)) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(target)));
                    return true;
                }
                Toast.makeText(ShellActivity.this, "未知的 myapp:// 动作", Toast.LENGTH_SHORT).show();
                return true;
            } catch (Throwable t) {
                return false;
            }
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
            try {
                if (cfg.backState && !cfg.offline && url != null && !url.startsWith("file:")) {
                    shellPrefs.edit().putString("last_url", url).apply();
                }
            } catch (Throwable ignored) {
            }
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

    /** 壳内下载状态条：即使系统通知被用户关掉，正在下载/完成也会在当前页面可见。 */
    private void buildDownloadPanel(FrameLayout root, int bottomMargin) {
        dlPanel = new LinearLayout(this);
        dlPanel.setOrientation(LinearLayout.HORIZONTAL);
        dlPanel.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE61B2430);
        bg.setCornerRadius(dp(14));
        dlPanel.setBackground(bg);
        dlPanel.setPadding(dp(12), dp(8), dp(12), dp(8));
        dlText = new TextView(this);
        dlText.setTextColor(0xFFFFFFFF);
        dlText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        dlText.setMaxLines(2);
        dlText.setEllipsize(TextUtils.TruncateAt.END);
        dlPanel.addView(dlText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        dlPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = dp(12);
        lp.rightMargin = dp(12);
        lp.bottomMargin = bottomMargin;
        root.addView(dlPanel, lp);
    }

    void showDownloadPanel(String text) {
        runOnUiThread(() -> {
            if (dlPanel == null || dlText == null) return;
            dlPanelSeq++;
            dlText.setText(text);
            dlPanel.setVisibility(View.VISIBLE);
        });
    }

    void finishDownloadPanel(String text) {
        runOnUiThread(() -> {
            if (dlPanel == null || dlText == null) return;
            int seq = ++dlPanelSeq;
            dlText.setText(text);
            dlPanel.setVisibility(View.VISIBLE);
            dlUiHandler.postDelayed(() -> {
                if (dlPanel != null && seq == dlPanelSeq) dlPanel.setVisibility(View.GONE);
            }, 3200);
        });
    }

    private void monitorDownload(long id, String name) {
        dlUiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm == null || downloadNames.get(id) == null) return;
                android.database.Cursor c = null;
                try {
                    c = dm.query(new DownloadManager.Query().setFilterById(id));
                    if (c != null && c.moveToFirst()) {
                        int status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        long done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        long total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                        if (status == DownloadManager.STATUS_SUCCESSFUL) {
                            finishDownloadPanel("下载完成  " + name);
                            return;
                        }
                        if (status == DownloadManager.STATUS_FAILED) {
                            finishDownloadPanel("下载失败  " + name);
                            return;
                        }
                        int pct = total > 0 ? (int) Math.min(99, done * 100 / total) : 0;
                        showDownloadPanel(total > 0 ? "下载中  " + name + "  " + pct + "%" : "下载中  " + name);
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) {}
                }
                if (downloadNames.get(id) != null) dlUiHandler.postDelayed(this, 650);
            }
        }, 550);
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
        if (TextUtils.isEmpty(name)) name = "下载文件";
        if (status != DownloadManager.STATUS_SUCCESSFUL) {
            finishDownloadPanel("下载失败  " + name);
            postFailedNotification(name);
            return;
        }
        finishDownloadPanel("下载完成  " + name);
        String path = pathFromUri(TextUtils.isEmpty(local) ? null : Uri.parse(local));
        Uri checksumUri = null;
        try { checksumUri = dm.getUriForDownloadedFile(id); } catch (Throwable ignored) {}
        if (checksumUri != null || !TextUtils.isEmpty(path)) showChecksum(name, checksumUri, path);
        Uri target = null;
        try { target = dm.getUriForDownloadedFile(id); } catch (Throwable ignored) {}
        if (target == null && !TextUtils.isEmpty(path)) target = apkUri(path);
        Intent del = new Intent(this, ShellActivity.class)
                .setAction(ACTION_DELETE_DOWNLOAD)
                .putExtra(EXTRA_DOWNLOAD_ID, id)
                .putExtra(EXTRA_DOWNLOAD_PATH, path)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        // 通知必须在 Activity 存活时发出；如果系统通知被关闭，postDownloadDone 会弹应用内完成弹窗。
        postDownloadDone(1000 + id, name, target, mime, path, del);
    }

    private void ensureDownloadChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CH_DOWNLOAD) == null) {
            NotificationChannel ch = new NotificationChannel(CH_DOWNLOAD, "下载进行中", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("显示下载进度和取消下载");
            nm.createNotificationChannel(ch);
        }
        // 完成通知必须能弹出来：用 HIGH 渠道，支持横幅；旧渠道关掉也不影响新渠道。
        if (nm.getNotificationChannel(CH_DOWNLOAD_DONE) == null) {
            NotificationChannel done = new NotificationChannel(CH_DOWNLOAD_DONE, "下载完成提醒", NotificationManager.IMPORTANCE_HIGH);
            done.setDescription("下载完成后的打开、立即安装和删除");
            done.setShowBadge(true);
            done.enableLights(true);
            done.enableVibration(true);
            nm.createNotificationChannel(done);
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
        showDownloadPanel("开始下载  " + name);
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
                showDocDone(nid, target, name, mime, "");
                runOnUiThread(() -> Toast.makeText(ShellActivity.this, "下载完成", Toast.LENGTH_SHORT).show());
            } catch (Throwable t) {
                try { if (out != null) out.close(); } catch (Throwable ignored) {}
                if (docDownloadCanceled) {
                    try { getContentResolver().delete(target, null, null); } catch (Throwable ignored) {}
                    finishDownloadPanel("已取消下载  " + name);
                    runOnUiThread(() -> Toast.makeText(ShellActivity.this, "已取消下载", Toast.LENGTH_SHORT).show());
                } else {
                    finishDownloadPanel("下载失败  " + name);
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
        showDownloadPanel("下载中  " + name + "  " + Math.max(0, Math.min(100, pct)) + "%");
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

    private void showDocDone(long nid, Uri target, String name, String mime, String path) {
        finishDownloadPanel("下载完成  " + name);
        showChecksum(name, target, path);
        Intent del = new Intent(this, ShellActivity.class).setAction(ACTION_DELETE_DOC)
                .putExtra("doc_uri", target == null ? "" : target.toString()).putExtra("doc_id", nid)
                .putExtra("doc_path", path == null ? "" : path)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        runOnUiThread(() -> postDownloadDone(nid, name, target, mime, path, del));
    }

    private void postFailedNotification(String name) {
        try {
            if (!canPostNotifications()) return;
            ensureDownloadChannel();
            Intent open = new Intent(this, ShellActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 880001, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CH_DOWNLOAD_DONE) : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle("下载失败")
                    .setContentText(name == null ? "文件未能下载" : name)
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(880001, b.build());
        } catch (Throwable ignored) {
        }
    }

    private void showChecksum(String name, Uri uri, String path) {
        new Thread(() -> {
            String md5 = null;
            InputStream in = null;
            try {
                if (uri != null) in = getContentResolver().openInputStream(uri);
                else if (!TextUtils.isEmpty(path)) in = new java.io.FileInputStream(path);
                if (in == null) return;
                MessageDigest md = MessageDigest.getInstance("MD5");
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
                byte[] d = md.digest();
                StringBuilder sb = new StringBuilder();
                for (byte x : d) sb.append(String.format(java.util.Locale.US, "%02x", x));
                md5 = sb.toString();
            } catch (Throwable ignored) {
            } finally {
                try { if (in != null) in.close(); } catch (Throwable ignored) {}
            }
            if (md5 == null) return;
            final String value = md5;
            runOnUiThread(() -> {
                finishDownloadPanel("下载完成  " + name + "\nMD5  " + value);
                Toast.makeText(this, "MD5 " + value, Toast.LENGTH_LONG).show();
            });
        }, "qf-md5").start();
    }

    /**
     * 普通链接下载和 Blob/网页生成文件保存共用的完成出口：
     * 1) 通知栏一条带“打开/立即安装 + 删除”的通知；
     * 2) 系统通知权限被关时，弹一个应用内完成弹窗，保证任何文件都有反馈；
     * 3) 非 APK 文件也必须通知，不能只处理 APK。
     */
    private void postDownloadDone(long nid, String name, Uri target, String mime, String path, Intent deleteIntent) {
        String safeName = TextUtils.isEmpty(name) ? "下载文件" : name;
        boolean apk = (mime != null && mime.contains("android.package-archive"))
                || safeName.toLowerCase(java.util.Locale.US).endsWith(".apk");
        String openMime = apk ? "application/vnd.android.package-archive"
                : (TextUtils.isEmpty(mime) ? "*/*" : mime);
        Uri safe = contentUriFor(target);
        if (safe == null) safe = target;
        Intent open = new Intent(Intent.ACTION_VIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (safe != null) open.setDataAndType(safe, openMime);

        // 系统通知：有权限就发；没有权限也不 return，下面的应用内弹窗仍然会出现。
        try {
            ensureDownloadChannel();
            if (canPostNotifications()) {
                PendingIntent openPi = PendingIntent.getActivity(this, (int) (nid * 10 + 1), open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                PendingIntent delPi = PendingIntent.getActivity(this, (int) (nid * 10 + 2),
                        deleteIntent == null ? open : deleteIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(this, CH_DOWNLOAD_DONE) : new Notification.Builder(this);
                b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                        .setContentTitle(apk ? "APK 下载完成" : "下载完成")
                        .setContentText(safeName)
                        .setStyle(new Notification.BigTextStyle().bigText(safeName))
                        .setAutoCancel(true)
                        .setContentIntent(openPi)
                        .setCategory(Notification.CATEGORY_EVENT)
                        .setVisibility(Notification.VISIBILITY_PUBLIC)
                        .setOnlyAlertOnce(false);
                if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH);
                if (apk) {
                    b.addAction(android.R.drawable.ic_menu_set_as, "立即安装", openPi)
                            .addAction(android.R.drawable.ic_menu_view, "打开", openPi);
                    Bitmap icon = apkIcon(path);
                    if (icon != null) b.setLargeIcon(icon);
                } else {
                    b.addAction(android.R.drawable.ic_menu_view, "打开", openPi);
                }
                if (deleteIntent != null) b.addAction(android.R.drawable.ic_menu_delete, "删除", delPi);
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.notify((int) nid, b.build());
            }
        } catch (Throwable ignored) {
            // 系统通知失败不能影响下载，应用内弹窗仍然继续。
        }

        // 应用内完成弹窗默认开启：它是独立于系统通知的第二条反馈，即使通知权限被关也能操作。
        if (cfg == null || cfg.downloadDoneDialog) {
            showDownloadDoneDialog(safeName, apk, open, deleteIntent);
        }
    }

    private boolean canPostNotifications() {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) return false;
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return true;
            if (!nm.areNotificationsEnabled()) return false;
            // 用户可能只把“下载完成提醒”这个渠道关成静默；这时系统通知不会出现，改走应用内弹窗。
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = nm.getNotificationChannel(CH_DOWNLOAD_DONE);
                if (ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void showDownloadDoneDialog(String name, boolean apk, Intent open, Intent deleteIntent) {
        runOnUiThread(() -> {
            try {
                if (isFinishing() || isDestroyed()) return;
                if (downloadDialogShowing) {
                    // 连续下载多个文件时排队，避免多个弹窗叠在一起。
                    downloadDialogs.add(() -> showDownloadDoneDialog(name, apk, open, deleteIntent));
                    return;
                }
                downloadDialogShowing = true;
                java.util.List<String> labels = new ArrayList<>();
                java.util.List<Runnable> actions = new ArrayList<>();
                if (open != null) {
                    Runnable openAction = () -> {
                        try { startActivity(open); }
                        catch (Throwable t) { Toast.makeText(this, "没有可打开该文件的应用", Toast.LENGTH_LONG).show(); }
                    };
                    labels.add(apk ? "立即安装" : "打开");
                    actions.add(openAction);
                    if (apk) {
                        labels.add("打开");
                        actions.add(openAction);
                    }
                }
                if (deleteIntent != null) {
                    labels.add("删除");
                    actions.add(() -> {
                        try { startActivity(deleteIntent); } catch (Throwable ignored) {}
                    });
                }

                // 不用 AlertDialog.setItems：部分 ROM/主题下列表项文字会和弹窗背景同色，屏幕上看只剩“关闭”。
                // 这里自绘每一行操作，显式设置文字颜色，保证安装/打开/删除一定可见可点。
                LinearLayout rows = new LinearLayout(this);
                rows.setOrientation(LinearLayout.VERTICAL);
                rows.setPadding(dp(4), dp(4), dp(4), dp(4));
                java.util.List<TextView> rowViews = new ArrayList<>();
                int textColor = cfg.darkMode ? 0xFFFFFFFF : 0xFF1B2430;
                for (String label : labels) {
                    TextView row = new TextView(this);
                    row.setText(label);
                    row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                    row.setTextColor(textColor);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(20), 0, dp(20), 0);
                    row.setClickable(true);
                    row.setFocusable(true);
                    row.setBackgroundColor(0x00000000);
                    rows.addView(row, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
                    rowViews.add(row);
                }

                AlertDialog.Builder b = new AlertDialog.Builder(this)
                        .setTitle(apk ? "APK 下载完成" : "下载完成")
                        .setMessage(name)
                        .setNegativeButton("关闭", null);
                if (!rowViews.isEmpty()) b.setView(rows);
                AlertDialog dialog = showQfAlert(b);
                if (dialog != null) {
                    for (int i = 0; i < rowViews.size(); i++) {
                        final int index = i;
                        rowViews.get(i).setOnClickListener(v -> {
                            dialog.dismiss();
                            if (index < actions.size()) actions.get(index).run();
                        });
                    }
                    dialog.setOnDismissListener(d -> {
                        downloadDialogShowing = false;
                        Runnable next = downloadDialogs.poll();
                        if (next != null) next.run();
                    });
                } else {
                    downloadDialogShowing = false;
                }
            } catch (Throwable ignored) {
                downloadDialogShowing = false;
            }
        });
    }

    /** 尽量拿到真实文件路径，用于读取 APK 图标和删除文件；拿不到时返回空串。 */
    String pathFromUri(Uri uri) {
        if (uri == null) return "";
        if ("file".equals(uri.getScheme())) return uri.getPath() == null ? "" : uri.getPath();
        if (!"content".equals(uri.getScheme())) return "";
        android.database.Cursor c = null;
        try {
            c = getContentResolver().query(uri, new String[]{"_data"}, null, null, null);
            if (c != null && c.moveToFirst()) return c.getString(0) == null ? "" : c.getString(0);
        } catch (Throwable ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Throwable ignored) {}
        }
        return "";
    }

    /** file:// 不能直接交给通知里的外部 Activity，统一换成 FileProvider content://。 */
    private Uri contentUriFor(Uri uri) {
        if (uri == null) return null;
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            return apkUri(path);
        }
        return uri;
    }

    /** Blob/网页生成文件保存完成后，和普通下载一样给出完成通知与操作。 */
    void notifySavedFile(String name, Uri uri, String mime, String path) {
        String safeName = TextUtils.isEmpty(name) ? "下载文件" : name;
        long nid = ++docDownloadNotifId;
        boolean apk = (mime != null && mime.contains("android.package-archive"))
                || safeName.toLowerCase(java.util.Locale.US).endsWith(".apk");
        String safeMime = apk ? "application/vnd.android.package-archive" : mime;
        finishDownloadPanel("已保存  " + safeName);
        // 下载完成提醒属于下载功能，不再受“网页通知”开关影响；否则关掉网页通知时 APK 下载会静默。
        ensureNotificationPermission(() -> showDocDone(nid, uri, safeName, safeMime, path));
    }

    private void ensureNotificationPermission(Runnable proceed) {
        if (Build.VERSION.SDK_INT < 33
                || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            proceed.run();
            return;
        }
        // 在真正下载/通知时才请求，避免启动时弹一次被忽略后，后面下载全程静默。
        askPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, proceed, () -> {
            Toast.makeText(this, "未开启通知权限，下载进度会显示在页面底部", Toast.LENGTH_LONG).show();
            proceed.run();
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
            // 有些网站不是通过可点击的 <a> 触发 blob，而是 window.open/程序化下载；
            // DownloadListener 会拿到 blob: 地址，DownloadManager 无法处理，改由页面 fetch 后走 Qf.saveFile。
            if (url != null && url.startsWith("blob:")) {
                downloadBlobInPage(url, contentDisposition, mimetype);
                return;
            }
            ensureNotificationPermission(() -> {
                if (contentLength < 0 || contentLength > 3L * 1024 * 1024) {
                    confirmMeteredDownload(() -> startDownloadUrl(url, userAgent, contentDisposition, mimetype));
                } else {
                    startDownloadUrl(url, userAgent, contentDisposition, mimetype);
                }
            });
        }
    }

    /** 服务器经常返回 text/html 或 octet-stream，导致 APK/压缩包被当成网页。
     *  这里只修正在下载场景下明显错误的 MIME，正常类型保持原样。 */
    private String fixedMime(String url, String disposition, String mime, String name) {
        String m = mime == null ? "" : mime.trim().toLowerCase(java.util.Locale.US);
        boolean weak = m.isEmpty() || m.equals("application/octet-stream")
                || m.equals("text/html") || m.equals("text/plain") || m.equals("binary/octet-stream");
        if (!weak) return mime;
        String lower = (name == null ? "" : name).toLowerCase(java.util.Locale.US);
        int cut = lower.indexOf('?');
        if (cut >= 0) lower = lower.substring(0, cut);
        int hash = lower.indexOf('#');
        if (hash >= 0) lower = lower.substring(0, hash);
        String ext = "";
        int dot = lower.lastIndexOf('.');
        if (dot >= 0 && dot < lower.length() - 1) ext = lower.substring(dot + 1);
        if (ext.isEmpty()) {
            try {
                String p = Uri.parse(url).getLastPathSegment();
                if (p != null) {
                    int d = p.lastIndexOf('.');
                    if (d >= 0) ext = p.substring(d + 1).toLowerCase(java.util.Locale.US);
                }
            } catch (Throwable ignored) {
            }
        }
        switch (ext) {
            case "apk": return "application/vnd.android.package-archive";
            case "zip": return "application/zip";
            case "rar": return "application/x-rar-compressed";
            case "7z": return "application/x-7z-compressed";
            case "pdf": return "application/pdf";
            case "mp4": return "video/mp4";
            case "m4v": return "video/mp4";
            case "webm": return "video/webm";
            case "mkv": return "video/x-matroska";
            case "mp3": return "audio/mpeg";
            case "m4a": return "audio/mp4";
            case "wav": return "audio/wav";
            case "ogg": return "audio/ogg";
            case "jpg": case "jpeg": return "image/jpeg";
            case "png": return "image/png";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "svg": return "image/svg+xml";
            case "txt": return "text/plain";
            case "json": return "application/json";
            case "csv": return "text/csv";
            case "doc": return "application/msword";
            case "docx": return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xls": return "application/vnd.ms-excel";
            case "xlsx": return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "ppt": return "application/vnd.ms-powerpoint";
            case "pptx": return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
            case "epub": return "application/epub+zip";
            default:
                String byName = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                return byName == null ? "application/octet-stream" : byName;
        }
    }

    private boolean isMeteredNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            android.net.Network n = cm.getActiveNetwork();
            android.net.NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            return cap != null && !cap.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void confirmMeteredDownload(Runnable proceed) {
        if (!isMeteredNetwork()) {
            proceed.run();
            return;
        }
        try {
            new AlertDialog.Builder(this)
                    .setTitle("正在使用移动数据")
                    .setMessage("当前下载可能消耗较多流量，是否继续？")
                    .setPositiveButton("继续下载", (d, w) -> proceed.run())
                    .setNegativeButton("取消", null)
                    .show();
        } catch (Throwable ignored) {
            proceed.run();
        }
    }

    private void downloadBlobInPage(String url, String contentDisposition, String mime) {
        Page p = pages.isEmpty() ? null : pages.get(Math.max(0, Math.min(current, pages.size() - 1)));
        WebView w = p == null ? null : p.web;
        if (w == null) {
            Toast.makeText(this, "当前页面不可用，无法保存该文件", Toast.LENGTH_SHORT).show();
            return;
        }
        String name = android.webkit.URLUtil.guessFileName(url, contentDisposition, mime);
        if (TextUtils.isEmpty(name) || name.startsWith("blob")) name = "下载文件";
        showDownloadPanel("正在保存  " + name);
        String js = "(function(){try{fetch(" + jsStr(url) + ").then(function(r){return r.blob();}).then(function(b){"
                + "var fr=new FileReader();fr.onload=function(){var raw=String(fr.result||'');"
                + "var comma=raw.indexOf(',');if(comma>=0)raw=raw.substring(comma+1);"
                + "if(window.Qf&&Qf.saveFile)Qf.saveFile(raw," + jsStr(name) + "," + jsStr(TextUtils.isEmpty(mime) ? "application/octet-stream" : mime) + ");"
                + "};fr.readAsDataURL(b);}).catch(function(){});}catch(e){}})()";
        w.evaluateJavascript(js, null);
    }

    private void startDownloadUrl(String url, String userAgent, String contentDisposition, String mimetype) {
        String guessed = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimetype);
        mimetype = fixedMime(url, contentDisposition, mimetype, guessed);
        if ("ask".equals(cfg.downloadLocation)) {
            // “每次选择”：先让用户选保存位置（可落到任意 SAF 目录/网盘/自定义文件夹），
            // 再自己流式下载到该 URI；DownloadManager 不支持 content:// 目标。
            pendingDocUrl = url;
            pendingDocUa = userAgent;
            pendingDocMime = mimetype;
            pendingDocName = guessed;
            showDownloadPanel("准备下载  " + guessed);
            try {
                Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                create.addCategory(Intent.CATEGORY_OPENABLE);
                create.setType(TextUtils.isEmpty(mimetype) ? "*/*" : mimetype);
                create.putExtra(Intent.EXTRA_TITLE, guessed);
                startActivityForResult(create, REQ_DL_DOC);
            } catch (Throwable t) {
                pendingDocUrl = null;
                finishDownloadPanel("无法打开保存位置");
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
            // 系统 DownloadManager 只负责“下载中”的进度通知；
            // 完成后由青枫发一条带“打开/安装 + 删除”的完成通知，避免系统完成通知重复出现。
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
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
                showDownloadPanel("开始下载  " + name);
                monitorDownload(id, name);
                Toast.makeText(ShellActivity.this, "已开始下载", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            finishDownloadPanel("下载失败  " + guessed);
            Toast.makeText(ShellActivity.this, "下载失败", Toast.LENGTH_SHORT).show();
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
            try {
                String enhance = QfConfig.readAsset(this, "qf/qf-enhance.js");
                if (!TextUtils.isEmpty(enhance)) w.evaluateJavascript(enhance, null);
            } catch (Throwable ignored) {
            }
            if (cfg.notifications && cfg.notificationBridge) {
                // 把网页 Notification / PWA showNotification 接到本地系统通知。
                // 注意：只覆盖页面上下文；Service Worker 内部由浏览器直接处理的推送通知
                // 需要网页自己触发或推送服务，纯 WebView 无服务器无法代理远端 push。
                w.evaluateJavascript("(function(){if(window.__qfNotifyShim)return;window.__qfNotifyShim=1;"
                        + "function qfShow(title,opts){opts=opts||{};"
                        + "try{window.Qf.sendAgentNotification({title:String(title||''),body:String(opts.body||''),tag:String(opts.tag||''),channel:'web',clickUrl:String((opts.data&&(opts.data.url||opts.data.clickUrl))||''),priority:'default'});}catch(e){}}"
                        + "function QfNotification(title,opts){opts=opts||{};this.title=String(title||'');"
                        + "this.body=String(opts.body||'');this.tag=String(opts.tag||'');this.close=function(){};qfShow(title,opts);}"
                        + "QfNotification.permission='granted';"
                        + "QfNotification.requestPermission=function(cb){if(cb)cb('granted');return Promise.resolve('granted');};"
                        + "try{Object.defineProperty(QfNotification,'prototype',{value:(window.Notification&&window.Notification.prototype)||{}});}catch(e){}"
                        + "try{Object.defineProperty(window,'Notification',{value:QfNotification,configurable:true,writable:true});}catch(e){window.Notification=QfNotification;}"
                        + "try{var sr=window.ServiceWorkerRegistration&&window.ServiceWorkerRegistration.prototype;"
                        + "if(sr){sr.showNotification=function(title,opts){qfShow(title,opts);return Promise.resolve();};"
                        + "if(!sr.getNotifications)sr.getNotifications=function(){return Promise.resolve([]);};}}catch(e){}"
                        + "})()", null);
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
        if (requestCode == REQ_BIOMETRIC) {
            resolveBiometric(resultCode == RESULT_OK, resultCode == RESULT_OK ? "ok" : "用户取消");
            return;
        }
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
    private AlertDialog showQfAlert(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.show();
        if (!"system_round".equals(cfg.dialogStyle)) return dialog;
        Window w = dialog.getWindow();
        if (w == null) return dialog;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cfg.darkMode ? 0xFF1E293B : 0xFFFFFFFF);
        bg.setCornerRadius(dp(20));
        w.setBackgroundDrawable(bg);
        View decor = w.getDecorView();
        decor.setPadding(dp(4), dp(4), dp(4), dp(4));
        if (Build.VERSION.SDK_INT >= 21) decor.setClipToOutline(true);
        return dialog;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        String action = intent.getAction() == null ? "" : intent.getAction();
        if (ACTION_NOTIFY_OPEN.equals(action)) {
            openNotificationUrl(intent.getStringExtra(EXTRA_NOTIFY_URL), intent.getStringExtra(EXTRA_NOTIFY_TAG));
            return;
        }
        if (ACTION_NOTIFY_ACTION.equals(action)) {
            String tag = intent.getStringExtra(EXTRA_NOTIFY_TAG);
            String act = intent.getStringExtra(EXTRA_NOTIFY_ACTION);
            if ("close".equals(act) || "delete".equals(act)) {
                try {
                    NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null && tag != null) {
                        nm.cancel(900000 + Math.abs(tag.hashCode() % 90000));
                    }
                } catch (Throwable ignored) {
                }
                return;
            }
            openNotificationUrl(intent.getStringExtra(EXTRA_NOTIFY_URL), tag);
            return;
        }
        if (ACTION_MEDIA_TOGGLE.equals(action)) {
            sendMediaCommand(mediaPlaying ? "pause" : "play");
            return;
        }
        if (ACTION_MEDIA_PREV.equals(action)) {
            sendMediaCommand("prev");
            return;
        }
        if (ACTION_MEDIA_NEXT.equals(action)) {
            sendMediaCommand("next");
            return;
        }
        if (ACTION_DELETE_DOC.equals(action)) {
            String uriText = intent.getStringExtra("doc_uri");
            String docPath = intent.getStringExtra("doc_path");
            long nid = intent.getLongExtra("doc_id", -1L);
            if (!TextUtils.isEmpty(docPath)) {
                try { new File(docPath).delete(); } catch (Throwable ignored) {}
            }
            if (!TextUtils.isEmpty(uriText)) {
                Uri du = Uri.parse(uriText);
                try {
                    if ("file".equals(du.getScheme())) new File(du.getPath()).delete();
                    else if ("content".equals(du.getScheme())) getContentResolver().delete(du, null, null);
                } catch (Throwable ignored) {}
            }
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nid > 0) nm.cancel((int) nid);
            finishDownloadPanel("已删除文件");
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
            finishDownloadPanel("已删除下载文件");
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
                sharedContent = text;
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
        clearMediaSession();
        try {
            TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null && phoneListener != null) tm.listen(phoneListener, PhoneStateListener.LISTEN_NONE);
        } catch (Throwable ignored) {
        }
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
