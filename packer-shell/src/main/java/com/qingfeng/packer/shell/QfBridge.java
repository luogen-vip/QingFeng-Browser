package com.qingfeng.packer.shell;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.accounts.Account;
import android.accounts.AccountManager;
import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.database.sqlite.SQLiteDatabase;
import android.location.Location;
import android.location.LocationManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.text.TextUtils;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.provider.MediaStore;
import android.provider.ContactsContract;
import android.provider.CalendarContract;
import android.provider.Telephony;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.nfc.NfcAdapter;
import android.telephony.SmsManager;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/** 网页可调用的原生能力。所有敏感能力都先走运行时权限。 */
public final class QfBridge {

    private static final int REQ_CAMERA = 4201;
    private static final int REQ_GALLERY = 4202;
    private static final int REQ_FILE = 4203;
    private static final int REQ_CONTACT = 4205;
    private static final int REQ_SAVE = 4206;

    private final ShellActivity activity;
    private final WebView web;
    private String pendingCallback;
    private byte[] pendingSaveBytes;
    private String pendingSaveName;
    private String pendingSaveMime;
    private File pendingCameraFile;
    private MediaRecorder recorder;
    private File recordFile;
    private long recordStartedAt;
    private TextToSpeech tts;

    public QfBridge(ShellActivity activity, WebView web) {
        this.activity = activity;
        this.web = web;
    }

    @JavascriptInterface
    public void call(String method, String paramsJson, String callbackId) {
        JSONObject p;
        try {
            p = paramsJson == null || paramsJson.isEmpty() ? new JSONObject() : new JSONObject(paramsJson);
        } catch (Throwable t) {
            p = new JSONObject();
        }
        switch (method == null ? "" : method) {
            case "toast":
                toast(p.optString("text", ""));
                ok(callbackId, "true");
                break;
            case "vibrate":
                vibrate(p.optLong("ms", 80L));
                ok(callbackId, "true");
                break;
            case "battery":
                battery(callbackId);
                break;
            case "device":
                device(callbackId);
                break;
            case "clipboardGet":
                clipboardGet(callbackId);
                break;
            case "clipboardSet":
                clipboardSet(p.optString("text", ""));
                ok(callbackId, "true");
                break;
            case "share":
                share(p.optString("text", ""), p.optString("title", ""));
                ok(callbackId, "true");
                break;
            case "openSettings":
                openSettings();
                ok(callbackId, "true");
                break;
            case "openUrl":
                openUrl(p.optString("url", ""));
                ok(callbackId, "true");
                break;
            case "notify":
                notifyWeb(p.optString("title", activity.getTitle().toString()), p.optString("body", ""),
                        p.optString("tag", ""), callbackId);
                break;
            case "sendAgentNotification":
                notifyAdvanced(p, callbackId);
                break;
            case "updateNotification":
                notifyAdvanced(p, callbackId);
                break;
            case "cancelNotification":
                cancelNotification(p.optString("tag", ""));
                ok(callbackId, "true");
                break;
            case "setBadge":
                activity.setBadge(p.optInt("count", 0));
                ok(callbackId, "true");
                break;
            case "requestNotificationPermission":
                requestNotificationPermission(callbackId);
                break;
            case "tts":
                speak(p.optString("text", ""), (float) p.optDouble("rate", 1.0),
                        (float) p.optDouble("pitch", 1.0), callbackId);
                break;
            case "stopTts":
                stopTts();
                ok(callbackId, "true");
                break;
            case "copyCurrentUrl":
                copyCurrentUrl(callbackId);
                break;
            case "getSharedContent":
                ok(callbackId, activity.getSharedContentJson());
                break;
            case "network":
                network(callbackId);
                break;
            case "systemInfo":
                systemInfo(callbackId);
                break;
            case "mediaState":
                activity.updateMediaSession(p);
                ok(callbackId, "true");
                break;
            case "mediaStop":
                activity.clearMediaSession();
                ok(callbackId, "true");
                break;
            case "biometricAuth":
                activity.biometricAuth(p.optString("reason", "验证身份"), callbackId);
                break;
            case "screenshot":
                activity.captureScreenshot(callbackId);
                break;
            case "setPageStyle":
                setPageStyle(p);
                ok(callbackId, "true");
                break;
            case "setKeepScreenOn": {
                final boolean keepOn = p.optBoolean("on", false);
                ui(() -> activity.setKeepScreenOnFlag(keepOn));
                ok(callbackId, "true");
                break;
            }
            case "openBatterySettings":
                openBatterySettings();
                ok(callbackId, "true");
                break;
            case "getLocation":
                location(callbackId);
                break;
            case "pickImage":
                pickImage(callbackId);
                break;
            case "takePhoto":
                takePhoto(callbackId);
                break;
            case "pickFile":
                pickFile(callbackId);
                break;
            case "saveImageBase64":
                saveImage(p.optString("base64", ""), p.optString("name", ""), callbackId);
                break;
            case "saveFileBase64":
                saveFile(p.optString("base64", ""), p.optString("name", ""), p.optString("mime", ""), callbackId);
                break;
            case "corsFetch":
                corsFetch(p, callbackId);
                break;
            case "imageFetch":
                imageFetch(p.optString("url", ""), p.optString("referer", ""), callbackId);
                break;
            case "startRecord":
                startRecord(callbackId);
                break;
            case "stopRecord":
                stopRecord(callbackId);
                break;
            case "sqliteExec":
                sqliteExec(p.optString("sql", ""), callbackId);
                break;
            case "sqliteQuery":
                sqliteQuery(p.optString("sql", ""), callbackId);
                break;
            case "fileRead":
                fileRead(p.optString("path", ""), callbackId);
                break;
            case "fileWrite":
                fileWrite(p.optString("path", ""), p.optString("content", ""), callbackId);
                break;
            case "installApk":
                installApk(p.optString("path", ""), callbackId);
                break;
            case "pickContact":
                pickContact(callbackId);
                break;
            case "contacts":
                contacts(callbackId);
                break;
            case "sendSms":
                sendSms(p.optString("phone", ""), p.optString("text", ""), callbackId);
                break;
            case "readSms":
                readSms(p.optInt("limit", 30), callbackId);
                break;
            case "call":
                call(p.optString("phone", ""), callbackId);
                break;
            case "addCalendar":
                addCalendar(p, callbackId);
                break;
            case "calendars":
                calendars(callbackId);
                break;
            case "sensors":
                sensors(callbackId);
                break;
            case "bluetooth":
                bluetooth(callbackId);
                break;
            case "nfc":
                nfc(callbackId);
                break;
            case "accounts":
                accounts(callbackId);
                break;
            case "createShortcut":
                ok(callbackId, String.valueOf(activity.createShortcut()));
                break;
            case "createWidget":
                ok(callbackId, String.valueOf(activity.createWidget()));
                break;
            case "requestPermissions":
                requestPermissions(p.optJSONArray("permissions"), callbackId);
                break;
            default:
                fail(callbackId, "不支持的原生方法: " + method);
        }
    }

    private void ui(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run();
        else activity.runOnUiThread(r);
    }

    private void toast(String text) {
        if (text == null || text.isEmpty()) return;
        activity.runOnUiThread(() ->
                android.widget.Toast.makeText(activity, text, android.widget.Toast.LENGTH_SHORT).show());
    }

    private void vibrate(long ms) {
        try {
            android.os.Vibrator v = (android.os.Vibrator) activity.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) return;
            long d = Math.min(ms, 1000);
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(android.os.VibrationEffect.createOneShot(d, android.os.VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(d);
            }
        } catch (Throwable ignored) {
        }
    }

    private void battery(String cb) {
        try {
            Intent i = activity.registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
            int scale = i == null ? 100 : i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            JSONObject o = new JSONObject();
            o.put("level", scale <= 0 ? 0 : level * 100 / scale);
            o.put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL);
            ok(cb, o.toString());
        } catch (Throwable t) {
            fail(cb, "读取电池信息失败");
        }
    }

    private void device(String cb) {
        try {
            JSONObject o = new JSONObject();
            o.put("brand", Build.BRAND);
            o.put("model", Build.MODEL);
            o.put("manufacturer", Build.MANUFACTURER);
            o.put("sdk", Build.VERSION.SDK_INT);
            o.put("release", Build.VERSION.RELEASE);
            o.put("package", activity.getPackageName());
            android.content.pm.PackageInfo pi = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0);
            o.put("versionName", pi.versionName);
            o.put("versionCode", Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode);
            ok(cb, o.toString());
        } catch (Throwable t) {
            fail(cb, "读取设备信息失败");
        }
    }

    private void clipboardGet(String cb) {
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData d = cm == null ? null : cm.getPrimaryClip();
            String s = "";
            if (d != null && d.getItemCount() > 0 && d.getItemAt(0).getText() != null) {
                s = d.getItemAt(0).getText().toString();
            }
            ok(cb, JSONObject.quote(s));
        } catch (Throwable t) {
            fail(cb, "读取剪贴板失败");
        }
    }

    private void clipboardSet(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("网页文本", text == null ? "" : text));
        } catch (Throwable ignored) {
        }
    }

    private void share(String text, String title) {
        ui(() -> {
            try {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
                if (title != null && !title.isEmpty()) i.putExtra(Intent.EXTRA_SUBJECT, title);
                activity.startActivity(Intent.createChooser(i, "分享"));
            } catch (Throwable ignored) {
            }
        });
    }

    private void openSettings() {
        ui(() -> {
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(i);
            } catch (Throwable ignored) {
            }
        });
    }

    private void openUrl(String url) {
        ui(() -> {
            try {
                if (url == null || url.isEmpty()) return;
                Uri uri = Uri.parse(url);
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.US);
                // 拨号/短信默认拦截；其它 App scheme 必须由用户刚刚点击触发。
                if (scheme.equals("tel") || scheme.equals("sms")) {
                    fail("openUrl", "已阻止跳转电话/短信");
                    return;
                }
                if (!activity.hasRecentUserGesture(1500L)) {
                    fail("openUrl", "已阻止页面自动打开外部应用");
                    return;
                }
                activity.startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (Throwable ignored) {
            }
        });
    }

    private void notifyWeb(String title, String body, String tag, String cb) {
        JSONObject p = new JSONObject();
        try {
            p.put("title", title);
            p.put("body", body);
            p.put("tag", tag);
            p.put("channel", "web");
        } catch (Throwable ignored) {
        }
        notifyAdvanced(p, cb);
    }

    /** 高级通知：支持通道、优先级、进度、操作按钮、点击回到页面、角标。 */
    private void notifyAdvanced(JSONObject p, String cb) {
        Runnable show = () -> {
            try {
                String title = p.optString("title", activity.getTitle().toString());
                String body = p.optString("body", "");
                String tag = p.optString("tag", "");
                if (tag.isEmpty()) tag = "web-" + System.currentTimeMillis();
                String priority = p.optString("priority", "default").toLowerCase(java.util.Locale.US);
                String channel = p.optString("channel", "web").toLowerCase(java.util.Locale.US);
                String clickUrl = p.optString("clickUrl", p.optString("click_url", ""));
                int progress = p.optInt("progress", -1);
                boolean ongoing = p.optBoolean("ongoing", progress >= 0 && progress < 100);
                boolean autoCancel = p.optBoolean("autoCancel", progress < 0 || progress >= 100);
                int number = p.optInt("badge", p.optInt("number", 0));
                String chId;
                switch (channel) {
                    case "agent": chId = ShellApp.CHANNEL_AGENT; break;
                    case "task": chId = ShellApp.CHANNEL_TASK; break;
                    case "message": chId = ShellApp.CHANNEL_MESSAGE; break;
                    case "media": chId = ShellApp.CHANNEL_MEDIA; break;
                    default: chId = ShellApp.CHANNEL_WEB; break;
                }
                int nid = notificationId(tag);
                Intent open = new Intent(activity, ShellActivity.class)
                        .setAction(ShellActivity.ACTION_NOTIFY_OPEN)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        .putExtra(ShellActivity.EXTRA_NOTIFY_URL, clickUrl)
                        .putExtra(ShellActivity.EXTRA_NOTIFY_TAG, tag);
                PendingIntent pi = PendingIntent.getActivity(activity, nid, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

                NotificationCompat.Builder b = new NotificationCompat.Builder(activity, chId)
                        .setSmallIcon(activity.getApplicationInfo().icon)
                        .setContentTitle(title == null ? "" : title)
                        .setContentText(body == null ? "" : body)
                        .setStyle(new NotificationCompat.BigTextStyle().bigText(body == null ? "" : body))
                        .setContentIntent(pi)
                        .setAutoCancel(autoCancel)
                        .setOngoing(ongoing)
                        .setOnlyAlertOnce(progress >= 0)
                        .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                        .setNumber(number)
                        .setPriority("high".equals(priority)
                                ? NotificationCompat.PRIORITY_HIGH
                                : ("low".equals(priority) ? NotificationCompat.PRIORITY_LOW : NotificationCompat.PRIORITY_DEFAULT));
                if (progress >= 0) {
                    b.setProgress(100, Math.max(0, Math.min(100, progress)), false);
                    b.setSubText(progress + "%");
                }
                JSONArray actions = p.optJSONArray("actions");
                int actionCount = 0;
                if (actions != null) {
                    for (int i = 0; i < actions.length() && actionCount < 3; i++) {
                        JSONObject a = actions.optJSONObject(i);
                        if (a == null) continue;
                        String label = a.optString("title", a.optString("label", ""));
                        String action = a.optString("action", "open");
                        String url = a.optString("url", clickUrl);
                        if (label.isEmpty()) continue;
                        Intent ai = new Intent(activity, ShellActivity.class)
                                .setAction(ShellActivity.ACTION_NOTIFY_ACTION)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                .putExtra(ShellActivity.EXTRA_NOTIFY_TAG, tag)
                                .putExtra(ShellActivity.EXTRA_NOTIFY_ACTION, action)
                                .putExtra(ShellActivity.EXTRA_NOTIFY_URL, url);
                        PendingIntent api = PendingIntent.getActivity(activity, nid * 10 + i, ai,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                        b.addAction(0, label, api);
                        actionCount++;
                    }
                }
                NotificationManager nm = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.notify(nid, b.build());
                ok(cb, "true");
            } catch (Throwable t) {
                fail(cb, "发送通知失败");
            }
        };
        // 应用内提示不依赖系统通知权限：权限被拒时仍然要让用户在 App 内看到。
        try {
            activity.showInAppNotice(p.optString("title", activity.getTitle().toString()),
                    p.optString("body", ""), p.optString("clickUrl", p.optString("click_url", "")),
                    p.optString("tag", ""), p.optInt("progress", -1));
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            activity.askPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, show,
                    () -> ok(cb, "true"));
        } else {
            show.run();
        }
    }

    private static int notificationId(String tag) {
        return 900000 + Math.abs((tag == null ? "" : tag).hashCode() % 90000);
    }

    private void cancelNotification(String tag) {
        try {
            NotificationManager nm = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(notificationId(tag));
        } catch (Throwable ignored) {
        }
    }

    private void requestNotificationPermission(String cb) {
        if (Build.VERSION.SDK_INT < 33) {
            ok(cb, "true");
            return;
        }
        activity.askPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                () -> ok(cb, "true"), () -> fail(cb, "通知权限被拒绝"));
    }

    private void speak(String text, float rate, float pitch, String cb) {
        if (text == null || text.trim().isEmpty()) {
            fail(cb, "朗读内容为空");
            return;
        }
        ui(() -> {
            try {
                if (tts == null) {
                    tts = new TextToSpeech(activity, status -> {
                        if (status == TextToSpeech.SUCCESS && tts != null) {
                            tts.setSpeechRate(Math.max(0.4f, Math.min(2.5f, rate)));
                            tts.setPitch(Math.max(0.4f, Math.min(2.5f, pitch)));
                            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "qf-tts");
                        }
                    });
                } else {
                    tts.setSpeechRate(Math.max(0.4f, Math.min(2.5f, rate)));
                    tts.setPitch(Math.max(0.4f, Math.min(2.5f, pitch)));
                    tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "qf-tts");
                }
                ok(cb, "true");
            } catch (Throwable t) {
                fail(cb, "系统朗读不可用");
            }
        });
    }

    private void stopTts() {
        try {
            if (tts != null) tts.stop();
        } catch (Throwable ignored) {
        }
    }

    private void copyCurrentUrl(String cb) {
        try {
            String url = web == null ? "" : web.getUrl();
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("网页链接", url == null ? "" : url));
            ok(cb, url == null ? "" : url);
        } catch (Throwable t) {
            fail(cb, "复制失败");
        }
    }

    private void network(String cb) {
        try {
            ConnectivityManager cm = (ConnectivityManager) activity.getSystemService(Context.CONNECTIVITY_SERVICE);
            JSONObject o = new JSONObject();
            o.put("connected", false);
            o.put("type", "none");
            o.put("metered", false);
            if (cm != null) {
                android.net.Network n = cm.getActiveNetwork();
                NetworkCapabilities cap = n == null ? null : cm.getNetworkCapabilities(n);
                if (cap != null) {
                    o.put("connected", true);
                    if (cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) o.put("type", "wifi");
                    else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) o.put("type", "cellular");
                    else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) o.put("type", "ethernet");
                    else o.put("type", "other");
                    o.put("metered", !cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
                }
            }
            ok(cb, o.toString());
        } catch (Throwable t) {
            fail(cb, "读取网络状态失败");
        }
    }

    private void systemInfo(String cb) {
        try {
            JSONObject o = new JSONObject();
            o.put("sdk", Build.VERSION.SDK_INT);
            o.put("release", Build.VERSION.RELEASE);
            o.put("brand", Build.BRAND);
            o.put("manufacturer", Build.MANUFACTURER);
            o.put("model", Build.MODEL);
            o.put("package", activity.getPackageName());
            o.put("versionName", activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionName);
            PowerManager pm = (PowerManager) activity.getSystemService(Context.POWER_SERVICE);
            o.put("powerSave", pm != null && pm.isPowerSaveMode());
            ok(cb, o.toString());
        } catch (Throwable t) {
            fail(cb, "读取系统信息失败");
        }
    }

    private void setPageStyle(JSONObject p) {
        try {
            int margin = Math.max(0, Math.min(64, p.optInt("margin", 0)));
            String font = p.optString("fontFamily", "");
            boolean contrast = p.optBoolean("contrast", false);
            String css = "html{--qf-margin:" + margin + "px;}"
                    + "body{padding-left:var(--qf-margin)!important;padding-right:var(--qf-margin)!important;}";
            if (!font.isEmpty()) {
                String safe = font.replace("\\", "").replace("'", "").replace("\"", "")
                        .replace("<", "").replace(">", "").replace(";", "").replace("{", "").replace("}", "");
                css += "body,body *{font-family:'" + safe + "',system-ui,sans-serif!important;}";
            }
            if (contrast) {
                css += "html{filter:contrast(1.18) saturate(1.04)!important;}";
            }
            web.evaluateJavascript("(function(){try{var s=document.getElementById('qf-page-style');"
                    + "if(s)s.remove();s=document.createElement('style');s.id='qf-page-style';"
                    + "s.textContent=" + JSONObject.quote(css) + ";"
                    + "(document.head||document.documentElement).appendChild(s);}catch(e){}})()", null);
        } catch (Throwable ignored) {
        }
    }

    private void openBatterySettings() {
        ui(() -> {
            try {
                Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                activity.startActivity(i);
            } catch (Throwable t) {
                try {
                    activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void location(String cb) {
        String[] perms = new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
        activity.askPermissions(perms, () -> {
            try {
                LocationManager lm = (LocationManager) activity.getSystemService(Context.LOCATION_SERVICE);
                if (lm == null) {
                    fail(cb, "设备不支持定位");
                    return;
                }
                Location last = null;
                for (String p : lm.getProviders(true)) {
                    try {
                        Location l = lm.getLastKnownLocation(p);
                        if (l != null && (last == null || l.getTime() > last.getTime())) last = l;
                    } catch (Throwable ignored) {
                    }
                }
                if (last != null) ok(cb, locJson(last));
                String provider = null;
                try {
                    if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) provider = LocationManager.GPS_PROVIDER;
                    else if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) provider = LocationManager.NETWORK_PROVIDER;
                } catch (Throwable ignored) {
                }
                if (provider == null) {
                    if (last == null) fail(cb, "定位服务未开启");
                    return;
                }
                final boolean[] done = {false};
                final String fProvider = provider;
                final Location fLast = last;
                Handler h = new Handler(Looper.getMainLooper());
                android.location.LocationListener listener = new android.location.LocationListener() {
                    @Override
                    public void onLocationChanged(Location location) {
                        if (done[0]) return;
                        done[0] = true;
                        ok(cb, locJson(location));
                    }

                    @Override
                    public void onProviderDisabled(String provider) {
                    }

                    @Override
                    public void onProviderEnabled(String provider) {
                    }

                    @Override
                    public void onStatusChanged(String provider, int status, android.os.Bundle extras) {
                    }
                };
                try {
                    lm.requestSingleUpdate(fProvider, listener, Looper.getMainLooper());
                } catch (Throwable t) {
                    lm.requestLocationUpdates(fProvider, 0, 0, listener, Looper.getMainLooper());
                }
                h.postDelayed(() -> {
                    if (!done[0]) {
                        done[0] = true;
                        try {
                            lm.removeUpdates(listener);
                        } catch (Throwable ignored) {
                        }
                        if (fLast != null) ok(cb, locJson(fLast));
                        else fail(cb, "定位超时");
                    }
                }, 15000);
            } catch (Throwable t) {
                fail(cb, "定位失败");
            }
        }, () -> fail(cb, "定位权限被拒绝"));
    }

    private String locJson(Location l) {
        try {
            JSONObject o = new JSONObject();
            o.put("latitude", l.getLatitude());
            o.put("longitude", l.getLongitude());
            o.put("accuracy", l.getAccuracy());
            o.put("provider", l.getProvider() == null ? "" : l.getProvider());
            o.put("time", l.getTime());
            return o.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }

    private void pickImage(String cb) {
        activity.askPermissions(mediaPermissions(), () -> {
            pendingCallback = cb;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("image/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startForResult(i, REQ_GALLERY, cb);
        }, () -> fail(cb, "相册权限被拒绝"));
    }

    private void takePhoto(String cb) {
        activity.askPermissions(new String[]{Manifest.permission.CAMERA}, () -> {
            try {
                pendingCallback = cb;
                File dir = new File(activity.getCacheDir(), "qf_camera");
                if (!dir.exists()) dir.mkdirs();
                pendingCameraFile = new File(dir, "IMG_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".jpg");
                Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", pendingCameraFile);
                Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
                i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startForResult(i, REQ_CAMERA, cb);
            } catch (Throwable t) {
                fail(cb, "无法调用相机");
            }
        }, () -> fail(cb, "相机权限被拒绝"));
    }

    private void pickFile(String cb) {
        pendingCallback = cb;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startForResult(i, REQ_FILE, cb);
    }

    private void startForResult(Intent i, int req, String cb) {
        Runnable work = () -> {
            try {
                activity.startActivityForResult(i, req);
            } catch (Throwable t) {
                pendingCallback = null;
                fail(cb, "无法打开系统选择器");
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) work.run();
        else activity.runOnUiThread(work);
    }

    void onActivityResult(int requestCode, int resultCode, Intent data) {
        String cb = pendingCallback;
        pendingCallback = null;
        if (requestCode == REQ_SAVE) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null
                    || pendingSaveBytes == null) {
                pendingSaveBytes = null;
                activity.finishDownloadPanel("已取消保存");
                fail(cb, "已取消保存");
                return;
            }
            String savedName = pendingSaveName == null ? "" : pendingSaveName;
            String savedMime = pendingSaveMime == null ? "" : pendingSaveMime;
            try (OutputStream os = activity.getContentResolver().openOutputStream(data.getData())) {
                if (os == null) throw new IOException("无法写入");
                os.write(pendingSaveBytes);
            } catch (Throwable t) {
                fail(cb, "保存文件失败");
                return;
            } finally {
                pendingSaveBytes = null;
            }
            try {
                JSONObject o = new JSONObject();
                o.put("uri", data.getData().toString());
                o.put("name", savedName);
                o.put("mime", savedMime);
                activity.notifySavedFile(savedName, data.getData(), savedMime, "");
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "保存成功但返回信息失败");
            }
            return;
        }
        if (requestCode == REQ_CONTACT) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
                fail(cb, "已取消选择联系人");
                return;
            }
            Cursor c = null;
            try {
                Uri uri = data.getData();
                c = activity.getContentResolver().query(uri, new String[]{
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                }, null, null, null);
                JSONObject o = new JSONObject();
                if (c != null && c.moveToFirst()) {
                    o.put("name", c.getString(0) == null ? "" : c.getString(0));
                    o.put("phone", c.getString(1) == null ? "" : c.getString(1));
                }
                o.put("uri", uri.toString());
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "读取联系人失败");
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) {}
            }
            return;
        }
        if (requestCode == REQ_CAMERA) {
            if (resultCode != Activity.RESULT_OK || pendingCameraFile == null || !pendingCameraFile.exists()) {
                fail(cb, "已取消拍照");
                return;
            }
            try {
                byte[] bytes = readAll(new FileInputStream(pendingCameraFile));
                JSONObject o = new JSONObject();
                o.put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
                o.put("mime", "image/jpeg");
                o.put("name", pendingCameraFile.getName());
                o.put("size", bytes.length);
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "读取照片失败");
            } finally {
                try {
                    pendingCameraFile.delete();
                } catch (Throwable ignored) {
                }
                pendingCameraFile = null;
            }
            return;
        }
        if (requestCode == REQ_GALLERY || requestCode == REQ_FILE) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
                fail(cb, "已取消选择");
                return;
            }
            Uri uri = data.getData();
            try {
                ContentResolver cr = activity.getContentResolver();
                String name = "file";
                long size = 0;
                try (Cursor c = cr.query(uri, null, null, null, null)) {
                    if (c != null && c.moveToFirst()) {
                        int ni = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                        int si = c.getColumnIndex(android.provider.OpenableColumns.SIZE);
                        if (ni >= 0) name = c.getString(ni);
                        if (si >= 0) size = c.getLong(si);
                    }
                }
                if (size > 12L * 1024 * 1024) {
                    JSONObject o = new JSONObject();
                    o.put("name", name);
                    o.put("size", size);
                    o.put("mime", cr.getType(uri));
                    o.put("tooLarge", true);
                    ok(cb, o.toString());
                    return;
                }
                try (InputStream in = cr.openInputStream(uri)) {
                    byte[] bytes = readAll(in);
                    JSONObject o = new JSONObject();
                    o.put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
                    o.put("name", name);
                    o.put("size", bytes.length);
                    o.put("mime", cr.getType(uri) == null ? "application/octet-stream" : cr.getType(uri));
                    ok(cb, o.toString());
                }
            } catch (Throwable t) {
                fail(cb, "读取文件失败");
            }
        }
    }

    /** Blob/网页生成的二进制文件：系统下载、应用私有或每次由用户选择位置。 */
    private void saveFile(String b64, String name, String mime, String cb) {
        if (b64 == null || b64.isEmpty()) {
            fail(cb, "文件内容为空");
            return;
        }
        byte[] bytes;
        try {
            String clean = b64.startsWith("data:") ? b64.substring(b64.indexOf(',') + 1) : b64;
            bytes = Base64.decode(clean, Base64.DEFAULT);
        } catch (Throwable t) {
            fail(cb, "文件内容不是有效的 Base64");
            return;
        }
        String fileName = name == null || name.trim().isEmpty()
                ? "QF_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".bin"
                : name.trim().replace('/', '_').replace('\\', '_');
        String type = TextUtils.isEmpty(mime) ? "application/octet-stream" : mime;
        activity.showDownloadPanel("正在保存  " + fileName);
        if ("ask".equals(activity.downloadLocation())) {
            pendingSaveBytes = bytes;
            pendingSaveName = fileName;
            pendingSaveMime = type;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(type);
            i.putExtra(Intent.EXTRA_TITLE, fileName);
            startForResult(i, REQ_SAVE, cb);
            return;
        }
        Runnable save = () -> {
            String fPath = "";
            try {
                Uri out;
                if ("app".equals(activity.downloadLocation())) {
                    File dir = new File(activity.getFilesDir(), "downloads");
                    if (!dir.exists()) dir.mkdirs();
                    File f = new File(dir, fileName);
                    try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); }
                    out = Uri.fromFile(f);
                    fPath = f.getAbsolutePath();
                } else if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                    v.put(MediaStore.Downloads.MIME_TYPE, type);
                    v.put(MediaStore.Downloads.IS_PENDING, 1);
                    ContentResolver cr = activity.getContentResolver();
                    out = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (out == null) throw new RuntimeException("insert failed");
                    try (OutputStream os = cr.openOutputStream(out)) { os.write(bytes); }
                    v.clear();
                    v.put(MediaStore.Downloads.IS_PENDING, 0);
                    cr.update(out, v, null, null);
                    fPath = activity.pathFromUri(out);
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "QingFeng");
                    if (!dir.exists()) dir.mkdirs();
                    File f = new File(dir, fileName);
                    try (FileOutputStream os = new FileOutputStream(f)) { os.write(bytes); }
                    out = Uri.fromFile(f);
                    fPath = f.getAbsolutePath();
                    activity.sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, out));
                }
                JSONObject o = new JSONObject();
                o.put("uri", out.toString());
                o.put("name", fileName);
                o.put("size", bytes.length);
                o.put("mime", type);
                // 先发完成通知，再回 JS；避免网页在 saveFile 回调里跳转导致通知被跳过。
                activity.notifySavedFile(fileName, out, type, fPath);
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "保存文件失败");
            }
        };
        if (Build.VERSION.SDK_INT < 29 && !"app".equals(activity.downloadLocation())) {
            activity.askPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, save,
                    () -> fail(cb, "存储权限被拒绝"));
        } else {
            save.run();
        }
    }

    /** 防盗链图片修复：用当前网页地址作为 Referer 重新取图，返回 data URI 所需 base64。 */
    private void imageFetch(String url, String referer, String cb) {
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                URL u = new URL(url);
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(18000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", activity.prepareUa(""));
                if (!TextUtils.isEmpty(referer)) c.setRequestProperty("Referer", referer);
                String cookie = android.webkit.CookieManager.getInstance().getCookie(url);
                if (!TextUtils.isEmpty(cookie)) c.setRequestProperty("Cookie", cookie);
                int code = c.getResponseCode();
                if (code < 200 || code >= 400) throw new IOException("HTTP " + code);
                String mime = c.getContentType() == null ? "image/jpeg" : c.getContentType();
                InputStream in = c.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                long total = 0;
                while ((n = in.read(b)) > 0) {
                    total += n;
                    if (total > 12L * 1024 * 1024) throw new IOException("image too large");
                    out.write(b, 0, n);
                }
                JSONObject o = new JSONObject();
                o.put("mime", mime);
                o.put("base64", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP));
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "图片修复失败");
            } finally {
                if (c != null) c.disconnect();
            }
        }, "qf-image").start();
    }

    /** 可选的 CORS 绕过：网页 fetch 跨域时经原生 HTTP 代理取回，再在页面里构造 Response。 */
    private void corsFetch(JSONObject p, String cb) {
        new Thread(() -> {
            HttpURLConnection c = null;
            try {
                URL u = new URL(p.optString("url", ""));
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(12000);
                c.setReadTimeout(25000);
                c.setInstanceFollowRedirects(true);
                c.setRequestMethod(p.optString("method", "GET").toUpperCase(Locale.US));
                JSONObject hs = p.optJSONObject("headers");
                if (hs != null) {
                    java.util.Iterator<String> it = hs.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        try { c.setRequestProperty(k, hs.optString(k, "")); } catch (Throwable ignored) {}
                    }
                }
                String body = p.optString("body", "");
                if (!TextUtils.isEmpty(body) && !"GET".equals(c.getRequestMethod())) {
                    c.setDoOutput(true);
                    try (OutputStream os = c.getOutputStream()) { os.write(body.getBytes("UTF-8")); }
                }
                int code = c.getResponseCode();
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] tmp = new byte[8192];
                int n;
                long total = 0;
                while (in != null && (n = in.read(tmp)) > 0) {
                    total += n;
                    if (total > 16L * 1024 * 1024) throw new IOException("response too large");
                    buf.write(tmp, 0, n);
                }
                String mime = c.getContentType() == null ? "" : c.getContentType();
                JSONObject headers = new JSONObject();
                for (java.util.Map.Entry<String, java.util.List<String>> e : c.getHeaderFields().entrySet()) {
                    if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty())
                        headers.put(e.getKey(), e.getValue().get(0));
                }
                JSONObject o = new JSONObject();
                o.put("status", code);
                o.put("mime", mime);
                o.put("headers", headers);
                boolean text = mime.contains("text") || mime.contains("json") || mime.contains("xml")
                        || mime.contains("javascript") || mime.contains("x-www-form-urlencoded");
                o.put("base64", !text);
                o.put("body", text ? buf.toString("UTF-8")
                        : Base64.encodeToString(buf.toByteArray(), Base64.NO_WRAP));
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "跨域请求失败: " + (t.getMessage() == null ? "" : t.getMessage()));
            } finally {
                if (c != null) c.disconnect();
            }
        }, "qf-cors").start();
    }

    private void saveImage(String b64, String name, String cb) {
        if (b64 == null || b64.isEmpty()) {
            fail(cb, "图片内容为空");
            return;
        }
        Runnable save = () -> {
            try {
                String clean = b64;
                if (clean.startsWith("data:")) clean = clean.substring(clean.indexOf(',') + 1);
                byte[] bytes = Base64.decode(clean, Base64.DEFAULT);
                String fileName = name == null || name.trim().isEmpty()
                        ? "QF_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png"
                        : name.trim();
                Uri out;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Images.Media.DISPLAY_NAME, fileName);
                    v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/QingFeng");
                    v.put(MediaStore.Images.Media.IS_PENDING, 1);
                    ContentResolver cr = activity.getContentResolver();
                    out = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                    if (out == null) throw new RuntimeException("insert failed");
                    try (OutputStream os = cr.openOutputStream(out)) {
                        os.write(bytes);
                    }
                    v.clear();
                    v.put(MediaStore.Images.Media.IS_PENDING, 0);
                    cr.update(out, v, null, null);
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "QingFeng");
                    if (!dir.exists()) dir.mkdirs();
                    File f = new File(dir, fileName);
                    try (FileOutputStream os = new FileOutputStream(f)) {
                        os.write(bytes);
                    }
                    out = Uri.fromFile(f);
                    activity.sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, out));
                }
                JSONObject o = new JSONObject();
                o.put("uri", out.toString());
                o.put("name", fileName);
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "保存图片失败");
            }
        };
        if (Build.VERSION.SDK_INT < 29) {
            activity.askPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, save,
                    () -> fail(cb, "存储权限被拒绝"));
        } else {
            save.run();
        }
    }

    private String[] mediaPermissions() {
        if (Build.VERSION.SDK_INT >= 33) return new String[]{Manifest.permission.READ_MEDIA_IMAGES};
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    private void startRecord(String cb) {
        activity.askPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, () -> {
            try {
                if (recorder != null) {
                    fail(cb, "已经在录音");
                    return;
                }
                File dir = new File(activity.getCacheDir(), "qf_record");
                if (!dir.exists()) dir.mkdirs();
                recordFile = new File(dir, "REC_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".m4a");
                MediaRecorder r = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(activity) : new MediaRecorder();
                r.setAudioSource(MediaRecorder.AudioSource.MIC);
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                r.setAudioEncodingBitRate(128000);
                r.setAudioSamplingRate(44100);
                r.setOutputFile(recordFile.getAbsolutePath());
                r.prepare();
                r.start();
                recorder = r;
                recordStartedAt = System.currentTimeMillis();
                ok(cb, "true");
            } catch (Throwable t) {
                recorder = null;
                fail(cb, "无法开始录音");
            }
        }, () -> fail(cb, "麦克风权限被拒绝"));
    }

    private void stopRecord(String cb) {
        try {
            if (recorder == null) {
                fail(cb, "当前没有录音");
                return;
            }
            recorder.stop();
            recorder.release();
            recorder = null;
            byte[] bytes = recordFile == null ? new byte[0] : readAll(new FileInputStream(recordFile));
            JSONObject o = new JSONObject();
            o.put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
            o.put("name", recordFile == null ? "record.m4a" : recordFile.getName());
            o.put("size", bytes.length);
            o.put("mime", "audio/mp4");
            o.put("duration", System.currentTimeMillis() - recordStartedAt);
            ok(cb, o.toString());
            if (recordFile != null) recordFile.delete();
            recordFile = null;
        } catch (Throwable t) {
            try {
                if (recorder != null) recorder.release();
            } catch (Throwable ignored) {
            }
            recorder = null;
            fail(cb, "结束录音失败");
        }
    }

    private SQLiteDatabase db() {
        File f = new File(activity.getFilesDir(), "qf_web.db");
        return SQLiteDatabase.openOrCreateDatabase(f, null);
    }

    private void sqliteExec(String sql, String cb) {
        if (sql == null || sql.trim().isEmpty()) {
            fail(cb, "SQL 为空");
            return;
        }
        try (SQLiteDatabase d = db()) {
            d.execSQL(sql);
            ok(cb, "true");
        } catch (Throwable t) {
            fail(cb, "SQL 执行失败: " + t.getMessage());
        }
    }

    private void sqliteQuery(String sql, String cb) {
        if (sql == null || sql.trim().isEmpty()) {
            fail(cb, "SQL 为空");
            return;
        }
        try (SQLiteDatabase d = db(); Cursor c = d.rawQuery(sql, null)) {
            JSONArray rows = new JSONArray();
            String[] cols = c.getColumnNames();
            while (c.moveToNext()) {
                JSONObject row = new JSONObject();
                for (int i = 0; i < cols.length; i++) {
                    switch (c.getType(i)) {
                        case Cursor.FIELD_TYPE_NULL:
                            row.put(cols[i], JSONObject.NULL);
                            break;
                        case Cursor.FIELD_TYPE_INTEGER:
                            row.put(cols[i], c.getLong(i));
                            break;
                        case Cursor.FIELD_TYPE_FLOAT:
                            row.put(cols[i], c.getDouble(i));
                            break;
                        case Cursor.FIELD_TYPE_BLOB:
                            row.put(cols[i], Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP));
                            break;
                        default:
                            row.put(cols[i], c.getString(i));
                    }
                }
                rows.put(row);
            }
            ok(cb, rows.toString());
        } catch (Throwable t) {
            fail(cb, "SQL 查询失败: " + t.getMessage());
        }
    }

    private File safeFile(String path) throws Exception {
        String p = path == null ? "" : path.trim();
        if (p.isEmpty()) throw new Exception("路径为空");
        File dir = new File(activity.getFilesDir(), "webdata");
        if (!dir.exists()) dir.mkdirs();
        File f = p.startsWith("/") ? new File(p) : new File(dir, p);
        String base = dir.getCanonicalPath();
        String target = f.getCanonicalPath();
        if (!target.equals(base) && !target.startsWith(base + File.separator)) {
            throw new Exception("只能访问应用私有 webdata 目录");
        }
        return f;
    }

    private void fileRead(String path, String cb) {
        try {
            File f = safeFile(path);
            if (!f.exists()) {
                fail(cb, "文件不存在");
                return;
            }
            byte[] bytes = readAll(new FileInputStream(f));
            JSONObject o = new JSONObject();
            o.put("base64", Base64.encodeToString(bytes, Base64.NO_WRAP));
            o.put("size", bytes.length);
            o.put("name", f.getName());
            ok(cb, o.toString());
        } catch (Throwable t) {
            fail(cb, "读取文件失败: " + t.getMessage());
        }
    }

    private void fileWrite(String path, String content, String cb) {
        try {
            File f = safeFile(path);
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            byte[] bytes = Base64.decode(content == null ? "" : content, Base64.DEFAULT);
            try (FileOutputStream os = new FileOutputStream(f)) {
                os.write(bytes);
            }
            JSONObject o = new JSONObject();
            o.put("path", f.getAbsolutePath());
            o.put("size", bytes.length);
            ok(cb, o.toString());
        } catch (Throwable t) {
            fail(cb, "写入文件失败: " + t.getMessage());
        }
    }

    private void installApk(String path, String cb) {
        try {
            File f = new File(path == null ? "" : path);
            if (!f.exists()) {
                fail(cb, "安装包不存在");
                return;
            }
            if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                Intent s = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                s.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(s);
                fail(cb, "请先允许本应用安装未知来源应用");
                return;
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
            ok(cb, "true");
        } catch (Throwable t) {
            fail(cb, "打开安装器失败");
        }
    }

    private void pickContact(String cb) {
        activity.askPermissions(new String[]{Manifest.permission.READ_CONTACTS}, () -> {
            pendingCallback = cb;
            try {
                Intent i = new Intent(Intent.ACTION_PICK,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startForResult(i, REQ_CONTACT, cb);
            } catch (Throwable t) {
                pendingCallback = null;
                fail(cb, "无法打开通讯录");
            }
        }, () -> fail(cb, "联系人权限被拒绝"));
    }

    private void contacts(String cb) {
        activity.askPermissions(new String[]{Manifest.permission.READ_CONTACTS}, () -> {
            new Thread(() -> {
                JSONArray arr = new JSONArray();
                Cursor c = null;
                try {
                    c = activity.getContentResolver().query(
                            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            new String[]{
                                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                                    ContactsContract.CommonDataKinds.Phone.TYPE,
                            },
                            null, null,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
                    if (c != null) {
                        while (c.moveToNext() && arr.length() < 200) {
                            JSONObject o = new JSONObject();
                            o.put("name", c.getString(0) == null ? "" : c.getString(0));
                            o.put("phone", c.getString(1) == null ? "" : c.getString(1));
                            o.put("type", c.getInt(2));
                            arr.put(o);
                        }
                    }
                    ok(cb, arr.toString());
                } catch (Throwable t) {
                    fail(cb, "读取通讯录失败");
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) {}
                }
            }).start();
        }, () -> fail(cb, "联系人权限被拒绝"));
    }

    private void sendSms(String phone, String text, String cb) {
        if (TextUtils.isEmpty(phone) || TextUtils.isEmpty(text)) {
            fail(cb, "手机号或短信内容为空");
            return;
        }
        activity.askPermissions(new String[]{Manifest.permission.SEND_SMS}, () -> {
            new Thread(() -> {
                try {
                    SmsManager sm = SmsManager.getDefault();
                    ArrayList<String> parts = sm.divideMessage(text);
                    if (parts.size() > 1) sm.sendMultipartTextMessage(phone, null, parts, null, null);
                    else sm.sendTextMessage(phone, null, text, null, null);
                    JSONObject o = new JSONObject();
                    o.put("phone", phone);
                    o.put("parts", parts.size());
                    ok(cb, o.toString());
                } catch (Throwable t) {
                    fail(cb, "发送短信失败");
                }
            }).start();
        }, () -> fail(cb, "短信权限被拒绝"));
    }

    private void readSms(int limit, String cb) {
        activity.askPermissions(new String[]{Manifest.permission.READ_SMS}, () -> {
            new Thread(() -> {
                int max = Math.max(1, Math.min(limit, 100));
                JSONArray arr = new JSONArray();
                Cursor c = null;
                try {
                    c = activity.getContentResolver().query(
                            Telephony.Sms.Inbox.CONTENT_URI,
                            new String[]{Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE},
                            null, null, Telephony.Sms.DATE + " DESC");
                    if (c != null) {
                        while (c.moveToNext() && arr.length() < max) {
                            JSONObject o = new JSONObject();
                            o.put("address", c.getString(0) == null ? "" : c.getString(0));
                            o.put("body", c.getString(1) == null ? "" : c.getString(1));
                            o.put("date", c.getLong(2));
                            arr.put(o);
                        }
                    }
                    ok(cb, arr.toString());
                } catch (Throwable t) {
                    fail(cb, "读取短信失败");
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) {}
                }
            }).start();
        }, () -> fail(cb, "短信权限被拒绝"));
    }

    private void call(String phone, String cb) {
        // 打包壳默认不允许网页调起拨号：普通业务按钮误写 QF.call 会直接跳电话 App。
        fail(cb, "已阻止网页拨号");
        return;
    }


    private void addCalendar(JSONObject p, String cb) {
        activity.askPermissions(new String[]{Manifest.permission.WRITE_CALENDAR}, () -> {
            try {
                long begin = p.optLong("begin", 0L);
                long end = p.optLong("end", 0L);
                if (begin <= 0) begin = System.currentTimeMillis() + 3600_000L;
                if (end <= begin) end = begin + 3600_000L;
                Intent i = new Intent(Intent.ACTION_INSERT)
                        .setData(CalendarContract.Events.CONTENT_URI)
                        .putExtra(CalendarContract.Events.TITLE, p.optString("title", "新日程"))
                        .putExtra(CalendarContract.Events.DESCRIPTION, p.optString("description", ""))
                        .putExtra(CalendarContract.Events.EVENT_LOCATION, p.optString("location", ""))
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end);
                activity.startActivity(i);
                ok(cb, "true");
            } catch (Throwable t) {
                fail(cb, "无法打开日历");
            }
        }, () -> fail(cb, "日历权限被拒绝"));
    }

    private void calendars(String cb) {
        activity.askPermissions(new String[]{Manifest.permission.READ_CALENDAR}, () -> {
            new Thread(() -> {
                JSONArray arr = new JSONArray();
                Cursor c = null;
                try {
                    c = activity.getContentResolver().query(
                            CalendarContract.Calendars.CONTENT_URI,
                            new String[]{CalendarContract.Calendars._ID,
                                    CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                                    CalendarContract.Calendars.ACCOUNT_NAME},
                            null, null, null);
                    if (c != null) {
                        while (c.moveToNext() && arr.length() < 50) {
                            JSONObject o = new JSONObject();
                            o.put("id", c.getLong(0));
                            o.put("name", c.getString(1) == null ? "" : c.getString(1));
                            o.put("account", c.getString(2) == null ? "" : c.getString(2));
                            arr.put(o);
                        }
                    }
                    ok(cb, arr.toString());
                } catch (Throwable t) {
                    fail(cb, "读取日历失败");
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) {}
                }
            }).start();
        }, () -> fail(cb, "日历权限被拒绝"));
    }

    private void sensors(String cb) {
        try {
            SensorManager sm = (SensorManager) activity.getSystemService(Context.SENSOR_SERVICE);
            JSONArray arr = new JSONArray();
            if (sm != null) {
                for (Sensor sensor : sm.getSensorList(Sensor.TYPE_ALL)) {
                    JSONObject o = new JSONObject();
                    o.put("name", sensor.getName());
                    o.put("type", sensor.getType());
                    o.put("vendor", sensor.getVendor());
                    o.put("version", sensor.getVersion());
                    o.put("maxRange", sensor.getMaximumRange());
                    o.put("resolution", sensor.getResolution());
                    arr.put(o);
                }
            }
            ok(cb, arr.toString());
        } catch (Throwable t) {
            fail(cb, "读取传感器失败");
        }
    }

    private void bluetooth(String cb) {
        Runnable read = () -> {
            try {
                BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (adapter == null) {
                    ok(cb, "{\"supported\":false}");
                    return;
                }
                JSONObject o = new JSONObject();
                o.put("supported", true);
                o.put("enabled", adapter.isEnabled());
                o.put("name", adapter.getName() == null ? "" : adapter.getName());
                JSONArray devices = new JSONArray();
                for (BluetoothDevice d : adapter.getBondedDevices()) {
                    JSONObject x = new JSONObject();
                    try {
                        x.put("name", d.getName() == null ? "" : d.getName());
                        x.put("address", d.getAddress());
                    } catch (SecurityException ignored) {
                    }
                    devices.put(x);
                }
                o.put("bonded", devices);
                ok(cb, o.toString());
            } catch (Throwable t) {
                fail(cb, "读取蓝牙失败");
            }
        };
        if (Build.VERSION.SDK_INT >= 31) {
            activity.askPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, read,
                    () -> fail(cb, "蓝牙权限被拒绝"));
        } else {
            read.run();
        }
    }

    private void nfc(String cb) {
        try {
            NfcAdapter adapter = NfcAdapter.getDefaultAdapter(activity);
            JSONObject o = new JSONObject();
            o.put("supported", adapter != null);
            o.put("enabled", adapter != null && adapter.isEnabled());
            ok(cb, o.toString());
        } catch (Throwable t) {
            fail(cb, "读取 NFC 状态失败");
        }
    }

    private void accounts(String cb) {
        activity.askPermissions(new String[]{Manifest.permission.GET_ACCOUNTS}, () -> {
            try {
                AccountManager am = AccountManager.get(activity);
                Account[] list = am.getAccounts();
                JSONArray arr = new JSONArray();
                for (Account a : list) {
                    JSONObject o = new JSONObject();
                    o.put("name", a.name);
                    o.put("type", a.type);
                    arr.put(o);
                }
                ok(cb, arr.toString());
            } catch (Throwable t) {
                fail(cb, "读取账户失败");
            }
        }, () -> fail(cb, "账户权限被拒绝"));
    }

    private void requestPermissions(JSONArray arr, String cb) {
        if (arr == null || arr.length() == 0) {
            ok(cb, "true");
            return;
        }
        String[] perms = new String[arr.length()];
        for (int i = 0; i < arr.length(); i++) perms[i] = arr.optString(i);
        activity.askPermissions(perms, () -> ok(cb, "true"), () -> fail(cb, "权限被拒绝"));
    }

    void resolve(String cb, boolean success, String data) { post(cb, success, data); }

    private void ok(String cb, String data) {
        post(cb, true, data);
    }

    private void fail(String cb, String msg) {
        post(cb, false, JSONObject.quote(msg == null ? "未知错误" : msg));
    }

    private void post(String cb, boolean ok, String data) {
        if (cb == null || cb.isEmpty()) return;
        final String js = "window.__qfCallback&&window.__qfCallback(" + JSONObject.quote(cb) + ","
                + (ok ? "true" : "false") + "," + (data == null ? "null" : JSONObject.quote(data)) + ")";
        activity.runOnUiThread(() -> {
            try {
                web.evaluateJavascript(js, null);
            } catch (Throwable ignored) {
            }
        });
    }

    void release() {
        try { if (tts != null) { tts.stop(); tts.shutdown(); tts = null; } } catch (Throwable ignored) {}
        try {
            if (recorder != null) recorder.release();
        } catch (Throwable ignored) {
        }
        recorder = null;
        pendingCallback = null;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try (InputStream i = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
