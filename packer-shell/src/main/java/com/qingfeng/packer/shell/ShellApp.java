package com.qingfeng.packer.shell;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;
public class ShellApp extends Application {
    public static final String CHANNEL_WEB = "qf_web";

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_WEB, "网页通知", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("网页通过原生桥接发出的通知");
                nm.createNotificationChannel(ch);
            }
        }
    }
}
