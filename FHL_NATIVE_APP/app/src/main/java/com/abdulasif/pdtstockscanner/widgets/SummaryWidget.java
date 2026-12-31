package com.abdulasif.pdtstockscanner.widgets;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.widget.RemoteViews;

import com.abdulasif.pdtstockscanner.R;

import org.json.JSONObject;

public class SummaryWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_summary);
            JSONObject d = Widgets.data(context);
            v.setTextViewText(R.id.w_main, d == null ? "—" : d.optString("totalQty") + " pcs");
            v.setTextViewText(R.id.w_sub, d == null ? "Open the app and log in" : d.optString("value"));
            v.setTextViewText(R.id.w_update, d == null ? "" : "Excel: " + d.optString("excelAt", "—"));
            v.setTextViewText(R.id.w_foot, d == null ? "" : "As of " + d.optString("asOf"));
            v.setOnClickPendingIntent(R.id.w_root, Widgets.open(context, "home"));
            manager.updateAppWidget(id, v);
        }
    }
}
