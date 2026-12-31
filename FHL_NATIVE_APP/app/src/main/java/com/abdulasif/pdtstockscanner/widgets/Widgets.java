package com.abdulasif.pdtstockscanner.widgets;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import com.abdulasif.pdtstockscanner.MainActivity;

import org.json.JSONObject;

/** Shared storage and helpers. The web app pushes one JSON summary; widgets only display it. */
public final class Widgets {
    public static final String EXTRA_ACTION = "fhl_widget_action";
    static final String PREFS = "fhl_widgets";
    private static final String KEY_DATA = "data";

    private Widgets() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The last summary from the app, or null when nobody is logged in. */
    static JSONObject data(Context c) {
        try {
            JSONObject d = new JSONObject(prefs(c).getString(KEY_DATA, ""));
            return d.optBoolean("loggedIn") ? d : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static void save(Context c, String json) {
        if (json == null || json.equals(prefs(c).getString(KEY_DATA, ""))) return;
        prefs(c).edit().putString(KEY_DATA, json).apply();
        refreshAll(c);
    }

    static void refreshAll(Context c) {
        AppWidgetProvider[] all = {new BrandWidget(), new CategoryWidget(), new SummaryWidget()};
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        for (AppWidgetProvider p : all) {
            int[] ids = manager.getAppWidgetIds(new ComponentName(c, p.getClass()));
            if (ids.length > 0) p.onUpdate(c, manager, ids);
        }
    }

    /** Opens the app on one of: scan, a7, a4, excel, brands, home. */
    static PendingIntent open(Context c, String action) {
        Intent i = new Intent(c, MainActivity.class)
                .setData(Uri.parse("fhlwidget://open/" + action))
                .putExtra(EXTRA_ACTION, action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
