package com.qingfeng.packer.shell;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;

public class ShellApp extends Application {
    public static final String CHANNEL_WEB = "qf_web";
    public static final String CHANNEL_AGENT = "qf_agent";
    public static final String CHANNEL_TASK = "qf_task";
    public static final String CHANNEL_MESSAGE = "qf_message";
    public static final String CHANNEL_MEDIA = "qf_media";

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
            NotificationChannel web = new NotificationChannel(
                    CHANNEL_WEB, "网页通知", NotificationManager.IMPORTANCE_DEFAULT);
            web.setDescription("网页通过原生桥接发出的普通通知");
            nm.createNotificationChannel(web);

            NotificationChannel agent = new NotificationChannel(
                    CHANNEL_AGENT, "AI 对话通知", NotificationManager.IMPORTANCE_HIGH);
            agent.setDescription("AI 任务完成、回答生成等需要及时看到的通知");
            agent.enableVibration(true);
            nm.createNotificationChannel(agent);

            NotificationChannel task = new NotificationChannel(
                    CHANNEL_TASK, "任务与进度", NotificationManager.IMPORTANCE_LOW);
            task.setDescription("下载、上传、文件处理等进度通知");
            task.setShowBadge(false);
            nm.createNotificationChannel(task);

            NotificationChannel message = new NotificationChannel(
                    CHANNEL_MESSAGE, "消息提醒", NotificationManager.IMPORTANCE_DEFAULT);
            message.setDescription("聊天、评论、站内消息等通知");
            message.enableVibration(true);
            nm.createNotificationChannel(message);

            NotificationChannel media = new NotificationChannel(
                    CHANNEL_MEDIA, "媒体播放", NotificationManager.IMPORTANCE_LOW);
            media.setDescription("锁屏播放控制与后台音频");
            media.setShowBadge(false);
            nm.createNotificationChannel(media);
        }
    }
}
