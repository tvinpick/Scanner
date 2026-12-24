package app.aurora.notes;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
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
                            boolean ok = Sync.run(getApplicationContext(), true);
                            if (!ok) Sync.schedule(getApplicationContext(), false);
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
                o.put("copy", Sync.prefs(MainActivity.this).getString("settingsDate", ""));
                return o.toString();
            } catch (Exception e) {
                return Sync.EMPTY;
            }
        }

        /** Одна запись за раз, а не весь список: страница могла отстать от обмена с ТВ. */
        @JavascriptInterface
        public boolean put(String list, String item) {
            if (!list.equals("notes") && !list.equals("events")) return false;
            boolean done =
                    Sync.edit(
                            MainActivity.this,
                            plan -> {
                                JSONArray all = plan.getJSONArray(list);
                                JSONObject one = new JSONObject(item);
                                for (int i = 0; i < all.length(); i++)
                                    if (one.getString("id").equals(all.getJSONObject(i).optString("id"))) {
                                        all.put(i, one);
                                        return plan;
                                    }
                                if (all.length() >= 200) return null;
                                all.put(one);
                                return plan;
                            });
            if (done) ui.post(MainActivity.this::syncNow);
            return done;
        }

        @JavascriptInterface
        public void remove(String list, String id) {
            if (!list.equals("notes") && !list.equals("events")) return;
            boolean done =
                    Sync.edit(
                            MainActivity.this,
                            plan -> {
                                JSONArray all = plan.getJSONArray(list), kept = new JSONArray();
                                for (int i = 0; i < all.length(); i++)
                                    if (!id.equals(all.getJSONObject(i).optString("id"))) kept.put(all.get(i));
                                return plan.put(list, kept);
                            });
            if (done) ui.post(MainActivity.this::syncNow);
        }

        @JavascriptInterface
        public void key(String key) {
            if (!key.matches("\\d{8}")) return;
            Sync.key(MainActivity.this, key);
            ui.post(MainActivity.this::syncNow);
        }

        @JavascriptInterface
        public void settings(boolean restore) {
            new Thread(
                            () -> {
                                String text = Sync.settings(getApplicationContext(), restore);
                                ui.post(
                                        () -> {
                                            if (web == null) return;
                                            web.evaluateJavascript("copied(" + JSONObject.quote(text) + ")", null);
                                            refresh();
                                        });
                            })
                    .start();
        }

        @JavascriptInterface
        public void sync() {
            ui.post(MainActivity.this::syncNow);
        }
    }
}
