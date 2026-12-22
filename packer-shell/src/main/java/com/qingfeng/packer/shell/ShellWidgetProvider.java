package com.qingfeng.packer.shell;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** 生成的网页应用自带一个 4x2 桌面小组件，点击直接打开主页。 */
public class ShellWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        QfConfig cfg = QfConfig.load(context);
        for (int id : appWidgetIds) {
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.qf_widget);
            views.setTextViewText(R.id.qf_widget_name, cfg.appName);
            views.setTextViewText(R.id.qf_widget_tip, "青枫网页应用");
            try {
                views.setImageViewResource(R.id.qf_widget_icon, R.mipmap.ic_launcher);
            } catch (Throwable ignored) {
            }
            Intent launch = new Intent(context, ShellActivity.class);
            launch.setAction(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(context, id, launch,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.qf_widget_root, pi);
            manager.updateAppWidget(id, views);
        }
    }
}
