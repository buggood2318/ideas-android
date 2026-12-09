package com.buggood2318.ideavault;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * 桌面小组件：打开就记。
 * 三个按钮分别唤醒语音输入、输入框、对话页。
 */
public class QuickWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager mgr, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_quick);
            v.setOnClickPendingIntent(R.id.widget_voice, pi(context, "voice", 101));
            v.setOnClickPendingIntent(R.id.widget_note, pi(context, "note", 102));
            v.setOnClickPendingIntent(R.id.widget_chat, pi(context, "chat", 103));
            mgr.updateAppWidget(id, v);
        }
    }

    private static PendingIntent pi(Context ctx, String action, int code) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setAction(Intent.ACTION_MAIN);
        i.putExtra(LaunchActionPlugin.EXTRA_ACTION, action);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(ctx, code, i, flags);
    }
}
