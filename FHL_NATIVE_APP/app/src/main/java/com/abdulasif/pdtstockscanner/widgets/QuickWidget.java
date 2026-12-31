package com.abdulasif.pdtstockscanner.widgets;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import com.abdulasif.pdtstockscanner.R;

public class QuickWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_quick);
            v.setOnClickPendingIntent(R.id.w_a7, Widgets.open(context, "a7"));
            v.setOnClickPendingIntent(R.id.w_a4, Widgets.open(context, "a4"));
            v.setOnClickPendingIntent(R.id.w_excel, Widgets.open(context, "excel"));
            v.setOnClickPendingIntent(R.id.w_brands, Widgets.open(context, "brands"));
            manager.updateAppWidget(id, v);
        }
    }
}
