package com.abdulasif.pdtstockscanner;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.webkit.WebResourceRequest;
import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.util.Base64;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.ValueCallback;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import com.abdulasif.pdtstockscanner.bridge.AndroidNativeBridge;
import com.abdulasif.pdtstockscanner.bridge.UpdateBridge;
import com.abdulasif.pdtstockscanner.widgets.Widgets;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * Main Activity - Capacitor-style WebView host with JS bridges
 * Mirrors the original Capacitor BridgeActivity behavior
 */
public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private ActivityResultLauncher<Intent> scannerLauncher;
    private ActivityResultLauncher<Intent> fileChooserLauncher;
    private ValueCallback<Uri[]> filePathCallback;
    private AndroidNativeBridge nativeBridge;
    private UpdateBridge updateBridge;
    private long lastExitBackPressAt = 0L;
    private static final long EXIT_BACK_PRESS_WINDOW_MS = 2000L;
    private volatile String widgetAction = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Match the first HTML frame so WebView initialization does not expose a white splash
        // or a black handoff before the login/dashboard is ready to render.
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.rgb(11, 13, 20)));
        getWindow().setStatusBarColor(Color.rgb(11, 13, 20));
        getWindow().setNavigationBarColor(Color.rgb(11, 13, 20));
        setContentView(R.layout.activity_main);

        // Register scanner activity launcher
        scannerLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                new ActivityResultCallback<ActivityResult>() {
                    @Override
                    public void onActivityResult(ActivityResult result) {
                        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                            String code = result.getData().getStringExtra("BARCODE");
                            onBarcodeScanned(code);
                        } else if (webView != null) {
                            webView.post(() -> webView.evaluateJavascript("window.onScanCancelled && window.onScanCancelled();", null));
                        }
                    }
                }
        );
        // Android WebView does not open HTML <input type=file> reliably with the
        // default WebChromeClient. Route file inputs through the system picker.
        fileChooserLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (filePathCallback == null) return;
                    Uri[] results = null;
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri data = result.getData().getData();
                        if (data != null) results = new Uri[]{convertHeicIfNeeded(data)};
                    }
                    filePathCallback.onReceiveValue(results);
                    filePathCallback = null;
                }
        );

        // Initialize WebView
        webView = findViewById(R.id.webview);
        webView.setBackgroundColor(Color.rgb(11, 13, 20));
        setupWebView();

        // Create and register JS bridges
        nativeBridge = new AndroidNativeBridge(this, scannerLauncher);
        webView.addJavascriptInterface(nativeBridge, "AndroidNative");

        updateBridge = new UpdateBridge(this);
        webView.addJavascriptInterface(updateBridge, "UpdateBridge");

        readWidgetAction(getIntent());

        // Load the app from assets
        String htmlPath = "file:///android_asset/public/index.html";
        webView.loadUrl(htmlPath);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readWidgetAction(intent);
        if (webView != null && !widgetAction.isEmpty()) {
            webView.evaluateJavascript("window.runWidgetAction && window.runWidgetAction();", null);
        }
    }

    private void readWidgetAction(Intent intent) {
        if (intent == null) return;
        String action = intent.getStringExtra(Widgets.EXTRA_ACTION);
        // Re-opening from the recent apps list must not repeat an old widget tap.
        boolean fromRecents = (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
        if (action != null && !fromRecents) widgetAction = action;
        intent.removeExtra(Widgets.EXTRA_ACTION);
    }

    public synchronized String takeWidgetAction() {
        String action = widgetAction;
        widgetAction = "";
        return action;
    }

    public void showKeyboard() {
        runOnUiThread(() -> {
            if (webView == null) return;
            webView.requestFocus();
            InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null) keyboard.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        settings.setAllowUniversalAccessFromFileURLs(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(false);
        settings.setSupportZoom(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        // Keep non-editable app cards free of native ActionMode overlays, while allowing
        // normal select/copy/cut/paste menus inside every editable HTML control.
        webView.setLongClickable(true);
        webView.setHapticFeedbackEnabled(false);
        // Keep WebView as the only vertical scroller; remove edge glow and scrollbar repaint jitter.
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setVerticalScrollBarEnabled(false);
        webView.setOnLongClickListener(v -> {
            WebView.HitTestResult hit = ((WebView) v).getHitTestResult();
            int type = hit != null ? hit.getType() : WebView.HitTestResult.UNKNOWN_TYPE;
            boolean editable = type == WebView.HitTestResult.EDIT_TEXT_TYPE
                    || type == WebView.HitTestResult.EMAIL_TYPE
                    || type == WebView.HitTestResult.PHONE_TYPE
                    || type == WebView.HitTestResult.GEO_TYPE;
            return !editable;
        });
        // The JavaScript bridges must only ever be reachable by the bundled page, so every
        // other address opens outside the app (browser, WhatsApp, ...).
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                Uri uri = request.getUrl();
                if (uri.toString().startsWith("file:///android_asset/")) return false;
                String scheme = String.valueOf(uri.getScheme()).toLowerCase();
                if (scheme.equals("https") || scheme.equals("http") || scheme.equals("whatsapp")
                        || scheme.equals("tel") || scheme.equals("mailto")) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, uri));
                    } catch (ActivityNotFoundException ignored) {}
                }
                return true;
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            // No grey "play" poster while the start-up video loads.
            @Override
            public Bitmap getDefaultVideoPoster() {
                Bitmap b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.rgb(5, 1, 2));
                return b;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                boolean wantsImages = false;
                String[] accept = params != null ? params.getAcceptTypes() : null;
                if (accept != null) {
                    for (String a : accept) {
                        if (a != null && a.toLowerCase().contains("image")) wantsImages = true;
                    }
                }
                if (wantsImages) {
                    intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                            "image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/heic-sequence", "image/heif-sequence"
                    });
                } else {
                    intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel",
                            "text/csv",
                            "application/pdf"
                    });
                }
                fileChooserLauncher.launch(intent);
                return true;
            }
        });
    }

    // The WebView cannot decode HEIC/HEIF, so convert such pictures to JPEG before the page sees them.
    private Uri convertHeicIfNeeded(Uri uri) {
        try {
            String type = getContentResolver().getType(uri);
            String name = String.valueOf(uri.getLastPathSegment()).toLowerCase();
            boolean heic = (type != null && (type.contains("heic") || type.contains("heif")))
                    || name.endsWith(".heic") || name.endsWith(".heif");
            if (!heic) return uri;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 2;
            Bitmap bmp;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp == null) return uri;
            File out = new File(getCacheDir(), "picked_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream fo = new FileOutputStream(out)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, fo);
            }
            bmp.recycle();
            return Uri.fromFile(out);
        } catch (Throwable t) {
            return uri;
        }
    }

    private void onBarcodeScanned(String code) {
        if (code == null) return;

        String escapedCode = code.replace("\\", "\\\\").replace("'", "\\'");
        String js = "if(typeof window.onBarcodeScanned==='function') window.onBarcodeScanned('" + escapedCode + "'); else if(typeof window.lookupBarcode==='function') window.lookupBarcode('" + escapedCode + "');";
        webView.evaluateJavascript(js, null);

        android.widget.Toast.makeText(this, "Scanned: " + code, android.widget.Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onBackPressed() {
        if (webView == null) {
            super.onBackPressed();
            return;
        }
        webView.evaluateJavascript(
                "(function(){" +
                "if(typeof window.handleNativeBack==='function'){return window.handleNativeBack()?'handled':'exit';}" +
                "if(typeof window.back==='function'){return window.back()?'handled':'exit';}" +
                "return 'exit';" +
                "})()",
                value -> {
                    if (value == null || value.contains("exit")) {
                        runOnUiThread(this::requestExitWithDoubleBack);
                    }
                });
    }

    private void requestExitWithDoubleBack() {
        long now = System.currentTimeMillis();
        if (now - lastExitBackPressAt <= EXIT_BACK_PRESS_WINDOW_MS) {
            superOnBackPressed();
            return;
        }
        lastExitBackPressAt = now;
        Toast.makeText(this, "Press Back again to exit", Toast.LENGTH_SHORT).show();
    }

    private void superOnBackPressed() {
        super.onBackPressed();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            webView.evaluateJavascript("if(typeof window.volumeKeyPressed==='function') window.volumeKeyPressed('up');", null);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            webView.evaluateJavascript("if(typeof window.volumeKeyPressed==='function') window.volumeKeyPressed('down');", null);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (webView != null) {
            webView.destroy();
        }
    }
}
