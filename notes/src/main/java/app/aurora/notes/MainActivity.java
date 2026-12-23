package app.aurora.notes;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONObject;

/** Один экран: заметки и события хранятся на телефоне и уходят на ТВ при первой возможности. */
public final class MainActivity extends Activity {
    private WebView web;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        w.setStatusBarColor(0xff040608);
        w.setNavigationBarColor(0xff040608);
        web = new WebView(this);
        web.setBackgroundColor(0xff040608);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(false);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(), "Aurora");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncNow();
    }

    private void syncNow() {
        Sync.status(this, "Ищу телевизор…");
        refresh();
        new Thread(
                        () -> {
                            boolean ok = Sync.run(getApplicationContext());
                            if (!ok) Sync.schedule(getApplicationContext());
                            ui.post(this::refresh);
                        })
                .start();
    }

    private void refresh() {
        if (web != null) web.evaluateJavascript("window.refresh&&refresh()", null);
    }

    private final class Bridge {
        @JavascriptInterface
        public String state() {
            try {
                JSONObject o = new JSONObject(Sync.prefs(MainActivity.this).getString("local", Sync.EMPTY));
                o.put("key", Sync.prefs(MainActivity.this).getString("key", ""));
                o.put("status", Sync.prefs(MainActivity.this).getString("status", ""));
                return o.toString();
            } catch (Exception e) {
                return Sync.EMPTY;
            }
        }

        @JavascriptInterface
        public void save(String json) {
            try {
                JSONObject o = new JSONObject(json);
                JSONObject clean = new JSONObject();
                clean.put("notes", o.getJSONArray("notes"));
                clean.put("events", o.getJSONArray("events"));
                Sync.prefs(MainActivity.this).edit().putString("local", clean.toString()).commit();
                ui.post(MainActivity.this::syncNow);
            } catch (Exception ignored) {
            }
        }

        @JavascriptInterface
        public void key(String key) {
            if (!key.matches("\\d{8}")) return;
            Sync.prefs(MainActivity.this).edit().putString("key", key).commit();
            ui.post(MainActivity.this::syncNow);
        }

        @JavascriptInterface
        public void sync() {
            ui.post(MainActivity.this::syncNow);
        }
    }
}
