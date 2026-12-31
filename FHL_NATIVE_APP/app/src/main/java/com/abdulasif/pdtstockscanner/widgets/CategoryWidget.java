package com.abdulasif.pdtstockscanner.widgets;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import com.abdulasif.pdtstockscanner.R;

import org.json.JSONObject;

public class CategoryWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_category);
            JSONObject d = Widgets.data(context);
            v.setTextViewText(R.id.w_electronics, d == null ? "—" : d.optString("electronics"));
            v.setTextViewText(R.id.w_appliances, d == null ? "—" : d.optString("appliances"));
            v.setTextViewText(R.id.w_foot, d == null ? "Open the app and log in" : "As of " + d.optString("asOf"));
            v.setOnClickPendingIntent(R.id.w_root, Widgets.open(context, "home"));
            manager.updateAppWidget(id, v);
        }
    }
}
