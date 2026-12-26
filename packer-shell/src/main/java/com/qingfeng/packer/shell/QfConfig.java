package com.qingfeng.packer.shell;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** 由打包端写入 assets/qf/config.json 的运行时配置。 */
public final class QfConfig {

    public static final class NavItem {
        public final String label;
        public final String url;
        public final String icon;

        public NavItem(String label, String url, String icon) {
            this.label = label == null ? "" : label;
            this.url = url == null ? "" : url;
            this.icon = icon == null ? "" : icon;
        }
    }

    public String appName = "网页应用";
    public String packageName = "";
    public String versionName = "";
    public int versionCode = 1;
    public String startUrl = "";
    public int themeColor = 0xFF2F6BFF;
    public int splashBg = 0xFFF7FAFF;
    public int navColor = 0xFFFFFFFF;
    public boolean splash = true;
    public boolean autoShortcut = false;
    public boolean widget = true;
    public boolean pullRefresh = true;
    public boolean showProgress = true;
    public boolean smoothLoad = false;
    public boolean zoom = true;
    public boolean javaScript = true;
    public boolean domStorage = true;
    public boolean darkMode = false;
    public boolean keepScreenOn = false;
    public boolean fullScreen = false;
    public boolean allowHttp = true;
    public String backBehavior = "confirm";
    public int textZoom = 100;
    public String uaMode = "mobile";
    public String browserUa = "system";
    public String customUa = "";
    public String deviceName = "";
    public String deviceModel = "";
    public int deviceWidth = 0;
    public int deviceHeight = 0;
    public float deviceDpr = 0f;
    public String viewportMode = "standard";
    public int viewportWidth = 0;
    public int viewportHeight = 0;
    public int initialScale = 100;
    public String keyboardMode = "resize";
    public boolean imageRepair = true;
    public boolean scrollMemory = true;
    public boolean backState = true;
    public boolean cookiePersist = true;
    public boolean databaseStorage = true;
    public boolean thirdPartyCookies = true;
    public boolean clipboardBridge = true;
    public boolean notificationBridge = true;
    public boolean appCallback = true;
    public boolean webShare = true;
    public boolean receiveShare = true;
    public boolean openFile = false;
    public boolean base64Decode = true;
    public boolean blobDownload = true;
    public String downloadLocation = "system";
    public boolean kernelSpoof = true;
    public String mixedContent = "compatibility";
    public boolean corsBypass = false;
    public String injectCss = "";
    public String injectJs = "";
    public String errorHtml = "";
    public boolean notifications = true;
    public boolean downloads = true;
    public boolean downloadDoneDialog = true;
    public boolean externalBrowser = false;
    public boolean nativeDialogs = true;
    public String dialogStyle = "system_sharp";
    public boolean offline = false;
    public boolean autoRefresh = false;
    public String hotUpdateUrl = "";
    public final List<NavItem> bottomNav = new ArrayList<>();
    public final List<String> permissions = new ArrayList<>();

    public static QfConfig load(Context ctx) {
        QfConfig c = new QfConfig();
        try {
            String text = readAsset(ctx, "qf/config.json");
            if (TextUtils.isEmpty(text)) return c;
            JSONObject o = new JSONObject(text);
            c.appName = str(o, "appName", c.appName);
            c.packageName = str(o, "packageName", c.packageName);
            c.versionName = str(o, "versionName", c.versionName);
            c.versionCode = o.optInt("versionCode", 1);
            c.startUrl = str(o, "startUrl", c.startUrl).trim();
            c.themeColor = color(o.optString("themeColor", "#2F6BFF"), c.themeColor);
            c.splashBg = color(o.optString("splashBg", "#F7FAFF"), c.splashBg);
            c.navColor = color(o.optString("navColor", "#FFFFFF"), c.navColor);
            c.splash = o.optBoolean("splash", true);
            c.autoShortcut = o.optBoolean("autoShortcut", false);
            c.widget = o.optBoolean("widget", true);
            c.pullRefresh = o.optBoolean("pullRefresh", true);
            c.showProgress = o.optBoolean("showProgress", true);
            c.smoothLoad = o.optBoolean("smoothLoad", false);
            c.zoom = o.optBoolean("zoom", true);
            c.javaScript = o.optBoolean("javaScript", true);
            c.domStorage = o.optBoolean("domStorage", true);
            c.darkMode = o.optBoolean("darkMode", false);
            c.keepScreenOn = o.optBoolean("keepScreenOn", false);
            c.fullScreen = o.optBoolean("fullScreen", false);
            c.allowHttp = o.optBoolean("allowHttp", true);
            c.backBehavior = str(o, "backBehavior", "confirm");
            c.textZoom = clamp(o.optInt("textZoom", 100), 50, 250);
            c.uaMode = str(o, "uaMode", "mobile");
            c.browserUa = str(o, "browserUa", "system");
            c.customUa = str(o, "customUa", "");
            c.deviceName = str(o, "deviceName", "");
            c.deviceModel = str(o, "deviceModel", "");
            c.deviceWidth = clamp(o.optInt("deviceWidth", 0), 0, 10000);
            c.deviceHeight = clamp(o.optInt("deviceHeight", 0), 0, 10000);
            c.deviceDpr = (float) Math.max(0, Math.min(8, o.optDouble("deviceDpr", 0)));
            c.viewportMode = str(o, "viewportMode", "standard");
            c.viewportWidth = clamp(o.optInt("viewportWidth", 0), 0, 10000);
            c.viewportHeight = clamp(o.optInt("viewportHeight", 0), 0, 10000);
            c.initialScale = clamp(o.optInt("initialScale", 100), 25, 300);
            c.keyboardMode = str(o, "keyboardMode", "resize");
            c.imageRepair = o.optBoolean("imageRepair", true);
            c.scrollMemory = o.optBoolean("scrollMemory", true);
            c.backState = o.optBoolean("backState", true);
            c.cookiePersist = o.optBoolean("cookiePersist", true);
            c.databaseStorage = o.optBoolean("databaseStorage", true);
            c.thirdPartyCookies = o.optBoolean("thirdPartyCookies", true);
            c.clipboardBridge = o.optBoolean("clipboardBridge", true);
            c.notificationBridge = o.optBoolean("notificationBridge", true);
            c.appCallback = o.optBoolean("appCallback", true);
            c.webShare = o.optBoolean("webShare", true);
            c.receiveShare = o.optBoolean("receiveShare", true);
            c.openFile = o.optBoolean("openFile", false);
            c.base64Decode = o.optBoolean("base64Decode", true);
            c.blobDownload = o.optBoolean("blobDownload", true);
            c.downloadLocation = str(o, "downloadLocation", "system");
            c.kernelSpoof = o.optBoolean("kernelSpoof", true);
            c.mixedContent = str(o, "mixedContent", "compatibility");
            c.corsBypass = o.optBoolean("corsBypass", false);
            c.injectCss = str(o, "injectCss", "");
            c.injectJs = str(o, "injectJs", "");
            c.errorHtml = str(o, "errorHtml", "");
            c.notifications = o.optBoolean("notifications", true);
            c.downloads = o.optBoolean("downloads", true);
            c.downloadDoneDialog = o.optBoolean("downloadDoneDialog", true);
            c.externalBrowser = o.optBoolean("externalBrowser", false);
            c.nativeDialogs = o.optBoolean("nativeDialogs", true);
            c.dialogStyle = o.optString("dialogStyle", "system_sharp");
            c.offline = o.optBoolean("offline", false);
            c.autoRefresh = o.optBoolean("autoRefresh", false);
            c.hotUpdateUrl = str(o, "hotUpdateUrl", "");
            JSONArray nav = o.optJSONArray("bottomNav");
            if (nav != null) {
                for (int i = 0; i < nav.length() && c.bottomNav.size() < 5; i++) {
                    Object v = nav.opt(i);
                    if (v instanceof JSONObject) {
                        JSONObject n = (JSONObject) v;
                        String url = n.optString("url", "").trim();
                        if (url.isEmpty()) continue;
                        c.bottomNav.add(new NavItem(n.optString("label", "页面"), url, n.optString("icon", "")));
                    } else if (v != null) {
                        String url = String.valueOf(v).trim();
                        if (!url.isEmpty()) c.bottomNav.add(new NavItem("页面" + (c.bottomNav.size() + 1), url, ""));
                    }
                }
            }
            JSONArray perms = o.optJSONArray("permissions");
            if (perms != null) {
                for (int i = 0; i < perms.length(); i++) {
                    String p = perms.optString(i, "").trim();
                    if (p.startsWith("android.permission.") && !c.permissions.contains(p)) c.permissions.add(p);
                }
            }
            if (c.bottomNav.isEmpty() && !c.startUrl.isEmpty()) {
                c.bottomNav.add(new NavItem("主页", c.startUrl, "home"));
            }
        } catch (Throwable ignored) {
        }
        if (c.startUrl.isEmpty()) c.startUrl = "about:blank";
        if (c.bottomNav.isEmpty()) c.bottomNav.add(new NavItem("主页", c.startUrl, "home"));
        if (TextUtils.isEmpty(c.appName)) c.appName = "网页应用";
        return c;
    }

    public static String readAsset(Context ctx, String path) {
        try (InputStream in = ctx.getAssets().open(path)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static String str(JSONObject o, String key, String def) {
        String v = o.optString(key, def);
        return v == null ? def : v;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int color(String s, int def) {
        try {
            return Color.parseColor(s);
        } catch (Throwable t) {
            return def;
        }
    }
}
