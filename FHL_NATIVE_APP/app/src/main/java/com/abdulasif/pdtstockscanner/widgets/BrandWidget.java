package com.abdulasif.pdtstockscanner.widgets;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.RemoteViews;

import com.abdulasif.pdtstockscanner.R;

import org.json.JSONObject;

/** Stock of one chosen brand. Tapping it opens the brand list again. */
public class BrandWidget extends AppWidgetProvider {
    static String key(int id) {
        return "brand_" + id;
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) update(context, manager, id);
    }

    static void update(Context context, AppWidgetManager manager, int id) {
        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_brand);
        String brand = Widgets.prefs(context).getString(key(id), "GTRON");
        JSONObject d = Widgets.data(context);
        v.setTextViewText(R.id.w_title, brand);
        if (d == null) {
            v.setTextViewText(R.id.w_main, "—");
            v.setTextViewText(R.id.w_sub, "Open the app and log in");
            v.setTextViewText(R.id.w_foot, "");
        } else {
            JSONObject brands = d.optJSONObject("brands");
            JSONObject b = brands == null ? null : brands.optJSONObject(brand);
            v.setTextViewText(R.id.w_main, b == null ? "0 pcs" : b.optString("qty") + " pcs");
            v.setTextViewText(R.id.w_sub, b == null ? "" : b.optString("value"));
            v.setTextViewText(R.id.w_foot, "As of " + d.optString("asOf"));
        }
        Intent pick = new Intent(context, BrandConfigActivity.class)
                .setData(Uri.parse("fhlwidget://brand/" + id))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(context, id, pick,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        manager.updateAppWidget(id, v);
    }

    @Override
    public void onDeleted(Context context, int[] ids) {
        for (int id : ids) Widgets.prefs(context).edit().remove(key(id)).apply();
    }
}
