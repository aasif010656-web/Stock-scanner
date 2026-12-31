package com.abdulasif.pdtstockscanner.widgets;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.abdulasif.pdtstockscanner.R;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** Picks the brand shown by one Brand stock widget. */
public class BrandConfigActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setResult(RESULT_CANCELED);
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        boolean ours = false;
        for (int own : manager.getAppWidgetIds(new ComponentName(this, BrandWidget.class))) {
            if (own == id) ours = true;
        }
        if (!ours) {
            finish();
            return;
        }
        setContentView(R.layout.widget_brand_config);
        List<String> names = new ArrayList<>();
        JSONObject d = Widgets.data(this);
        JSONObject brands = d == null ? null : d.optJSONObject("brands");
        if (brands != null) {
            for (Iterator<String> it = brands.keys(); it.hasNext(); ) names.add(it.next());
            Collections.sort(names);
        }
        TextView hint = findViewById(R.id.w_hint);
        if (names.isEmpty()) {
            // Keep the widget; it shows GTRON once the app has sent its data.
            hint.setText("Open the app and log in first. Tap to close.");
            hint.setOnClickListener(x -> done(manager, id, null));
            return;
        }
        hint.setText("Choose a brand");
        ListView list = findViewById(R.id.w_list);
        list.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, names));
        list.setOnItemClickListener((parent, view, position, row) -> done(manager, id, names.get(position)));
    }

    private void done(AppWidgetManager manager, int id, String brand) {
        if (brand != null) Widgets.prefs(this).edit().putString(BrandWidget.key(id), brand).apply();
        BrandWidget.update(this, manager, id);
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        finish();
    }
}
