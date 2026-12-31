package com.abdulasif.pdtstockscanner.widgets;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import com.abdulasif.pdtstockscanner.R;

public class PriceCheckWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_price_check);
            v.setOnClickPendingIntent(R.id.w_root, Widgets.open(context, "scan"));
            manager.updateAppWidget(id, v);
        }
    }
}
