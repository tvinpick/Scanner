package com.tvinpick.launcher;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Лёгкая оболочка для ТВ: избранные приложения в 3D-карусели, часы, свой фон.
 * Ничего не грузит из сети. Когда открыто другое приложение, всё остановлено.
 */
public class HomeActivity extends Activity {
    static final String HDMI = "#hdmi", USB = "#usb", ADD = "#add";
    static final String DEFAULT_FAVS = "com.google.android.youtube.tv,com.yablio.sendfilestotv,app.lernzeit.tv," + HDMI + "," + USB;
    static final String[] MEDIA_PLAYERS = {"com.mediatek.wwtv.mediaplayer", "com.sony.dtv.mediaplayer"};
    static final int REQ_FILES = 1;
    static final int TEXT = 0xFFEAF6FF, DIM = 0xFF9FB4D6, MUTED = 0xFF7D90AE;

    static final class AppInfo {
        String pkg, label;
        Drawable banner, icon;
    }

    static final class Item {
        View row;
        TextView right;
        Runnable action;
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private float dp;

    // экран
    private FrameLayout root, stage, uiBox;
    private ImageView bgImage, gridView;
    private TextureView video;
    private SpaceView space;
    private WarpView warpView;
    private Sfx sfx;
    private LinearLayout clockBox, statusBox, dock, panel, panelList;
    private ScrollView panelScroll;
    private TextView timeView, dateView, weatherPill, usbPill, netPill, focusName, toastView, panelTitle, panelSub;
    private final List<TextView> chips = new ArrayList<>();
    private final List<FrameLayout> tiles = new ArrayList<>();
    private final List<View> rings = new ArrayList<>();
    private final List<String> tileIds = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();

    // состояние
    private List<AppInfo> apps = new ArrayList<>();
    private boolean appsLoaded, usbMounted, started;
    private int cur, dockI, panelI;
    private boolean inDock, saver;
    // редактор экрана
    private ScreenLayout lay;
    private boolean editing;
    private int editI, editMode; // режим: 0 выбор, 1 двигать, 2 размер, 3 прозрачность
    private View editFrame, guideX, guideY;
    private TextView editBar;
    private String panelKind;
    private float sizeK;
    private List<File> media;
    private boolean scanning;
    private MediaPlayer player;
    private Surface videoSurface;
    private String imagePath;
    private Bitmap imageBitmap;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateClock();
            ui.postDelayed(this, 60_000 - (System.currentTimeMillis() % 60_000) + 50);
        }
    };
    private final Runnable saverRun = this::enterSaver;
    private final Runnable weatherRun = new Runnable() {
        @Override public void run() {
            loadWeather(true);
            ui.postDelayed(this, 60 * 60_000);
        }
    };
    private final Runnable hideToast = () -> toastView.animate().alpha(0f).setDuration(200).start();

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            ui.postDelayed(HomeActivity.this::updateUsb, 600);
            media = null;
        }
    };
    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    };

    // ---------- жизненный цикл ----------

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        dp = getResources().getDisplayMetrics().density;
        sizeK = prefs.getFloat("size", 1f);
        sfx = new Sfx(this);
        sfx.enabled = prefs.getBoolean("sound", true);
        buildUi();
        setContentView(root);
        lay.applyAll(false);

        IntentFilter usb = new IntentFilter();
        usb.addAction(Intent.ACTION_MEDIA_MOUNTED);
        usb.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        usb.addAction(Intent.ACTION_MEDIA_REMOVED);
        usb.addAction(Intent.ACTION_MEDIA_EJECT);
        usb.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        usb.addDataScheme("file");
        registerReceiver(usbReceiver, usb);
        IntentFilter pkg = new IntentFilter();
        pkg.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkg.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkg.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkg.addDataScheme("package");
        registerReceiver(pkgReceiver, pkg);
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            try { cm.registerDefaultNetworkCallback(netCallback); } catch (Exception ignored) {}
        }

        loadApps();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        applyBackground();
        ui.removeCallbacks(tick);
        ui.post(tick);
        updateUsb();
        updateNet();
        warpView.reset();
        uiBox.setAlpha(1f);
        exitSaver(false);
        resetIdle();
        loadWeather(false);
        ui.removeCallbacks(weatherRun);
        ui.postDelayed(weatherRun, 60 * 60_000);
    }

    @Override
    protected void onStop() {
        if (editing) stopEdit(); // ушли с экрана посреди правки — сохраняем как есть
        started = false;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(saverRun);
        ui.removeCallbacks(weatherRun);
        stopLive();
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // повторное нажатие Home на главном экране: закрыть панели, вернуться к плиткам
        if (panelKind != null) closePanel();
        inDock = false;
        refreshFocus();
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(usbReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm != null) {
            try { cm.unregisterNetworkCallback(netCallback); } catch (Exception ignored) {}
        }
        stopLive();
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---------- построение экрана ----------

    private int px(float v) { return Math.round(v * dp); }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    private GradientDrawable rounded(int fill, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(px(radiusDp));
        if (strokeColor != 0) g.setStroke(Math.max(1, px(1)), strokeColor);
        return g;
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF02030A);

        bgImage = new ImageView(this);
        bgImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(bgImage, new FrameLayout.LayoutParams(-1, -1));

        video = new TextureView(this);
        video.setVisibility(View.GONE);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));

        space = new SpaceView(this);
        space.setVisibility(View.GONE);
        root.addView(space, new FrameLayout.LayoutParams(-1, -1));

        gridView = new ImageView(this);
        gridView.setImageResource(R.drawable.grid);
        gridView.setScaleType(ImageView.ScaleType.FIT_XY);
        gridView.setAlpha(0.55f);
        root.addView(gridView, new FrameLayout.LayoutParams(-1, px(300), Gravity.BOTTOM));

        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x66000006, 0x00000000, 0x00000000, 0x8C000006}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        // интерфейс в безопасных полях ТВ
        uiBox = new FrameLayout(this);
        uiBox.setClipChildren(false);
        uiBox.setClipToPadding(false);
        uiBox.setPadding(px(48), px(27), px(48), px(27));
        root.addView(uiBox, new FrameLayout.LayoutParams(-1, -1));

        // часы
        clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.HORIZONTAL);
        clockBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        timeView = text(62, 0xFFFFFFFF);
        timeView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        timeView.setLetterSpacing(0.03f);
        timeView.setShadowLayer(px(14), 0, 0, 0x593EF2FF);
        dateView = text(13, DIM);
        dateView.setLetterSpacing(0.22f);
        dateView.setAllCaps(true);
        dateView.setPadding(0, px(8), 0, 0);
        col.addView(timeView);
        col.addView(dateView);
        clockBox.addView(col, new LinearLayout.LayoutParams(-2, -2));
        uiBox.addView(clockBox, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));

        // статус справа
        LinearLayout status = new LinearLayout(this);
        statusBox = status;
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setClipChildren(false);
        status.setClipToPadding(false);
        weatherPill = pill("Bayreuth", 0xFFFFD36B, 0x2E8CC8FF);
        weatherPill.setVisibility(View.GONE);
        weatherPill.setCompoundDrawablePadding(px(6));
        usbPill = pill("◆ USB подключён", 0xFFFFD36B, 0x66FFD36B);
        usbPill.setVisibility(View.GONE);
        netPill = pill("Wi-Fi", 0xFF8FB0D8, 0x2E8CC8FF);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
        pl.leftMargin = px(10);
        status.addView(weatherPill, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams pl0 = new LinearLayout.LayoutParams(-2, -2);
        pl0.leftMargin = px(10);
        status.addView(usbPill, pl0);
        status.addView(netPill, pl);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        sl.topMargin = px(6);
        uiBox.addView(status, sl);

        // название выбранного
        focusName = text(13, 0xFF9FD8FF);
        focusName.setLetterSpacing(0.45f);
        focusName.setAllCaps(true);
        focusName.setGravity(Gravity.CENTER);
        focusName.setShadowLayer(px(6), 0, 0, 0x803EF2FF);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        fl.topMargin = px(168);
        uiBox.addView(focusName, fl);

        // карусель
        stage = new FrameLayout(this);
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        FrameLayout.LayoutParams stl = new FrameLayout.LayoutParams(-1, px(200), Gravity.TOP);
        stl.topMargin = px(200);
        uiBox.addView(stage, stl);

        // док
        dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setPadding(px(6), px(6), px(6), px(6));
        dock.setBackground(rounded(0x8C0A0E1C, 18, 0x2E8CC8FF));
        addChip("Приложения", R.drawable.ic_apps);
        addChip("Фон", R.drawable.ic_image);
        addChip("Вид", R.drawable.ic_tune);
        addChip("Настройки ТВ", R.drawable.ic_settings);
        uiBox.addView(dock, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        // панель справа
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(22), px(24), px(22), px(16));
        GradientDrawable pg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xEB141A32, 0xF2080A16});
        pg.setCornerRadius(px(20));
        pg.setStroke(px(1), 0x388CC8FF);
        panel.setBackground(pg);
        panelTitle = text(20, 0xFFDFF6FF);
        panelTitle.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        panelTitle.setLetterSpacing(0.2f);
        panelTitle.setAllCaps(true);
        panelSub = text(11, MUTED);
        panelSub.setPadding(0, px(8), 0, px(8));
        panelScroll = new ScrollView(this);
        panelScroll.setVerticalScrollBarEnabled(false);
        panelScroll.setFocusable(false);
        panelList = new LinearLayout(this);
        panelList.setOrientation(LinearLayout.VERTICAL);
        panelScroll.addView(panelList);
        panel.addView(panelTitle);
        panel.addView(panelSub);
        panel.addView(panelScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        FrameLayout.LayoutParams pnl = new FrameLayout.LayoutParams(px(360), -1, Gravity.END);
        pnl.setMargins(px(14), px(14), px(14), px(14));
        panel.setVisibility(View.GONE);
        root.addView(panel, pnl);

        buildEditor();

        warpView = new WarpView(this);
        root.addView(warpView, new FrameLayout.LayoutParams(-1, -1));

        // всплывающая подсказка
        toastView = text(13, TEXT);
        toastView.setPadding(px(16), px(8), px(16), px(8));
        toastView.setBackground(rounded(0xD9080C1A, 12, 0x663EF2FF));
        toastView.setAlpha(0f);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tl.topMargin = px(22);
        root.addView(toastView, tl);
    }

    private TextView pill(String s, int color, int stroke) {
        TextView t = text(11, color);
        t.setText(s);
        t.setTypeface(Typeface.MONOSPACE);
        t.setLetterSpacing(0.12f);
        t.setAllCaps(true);
        t.setPadding(px(10), px(6), px(10), px(6));
        t.setBackground(rounded(0x590A0E1C, 20, stroke));
        return t;
    }

    private void addChip(String label, int icon) {
        TextView c = text(13, 0xFFB9CBE6);
        c.setText(label);
        c.setSingleLine(true);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(px(16), px(9), px(16), px(9));
        Drawable d = getDrawable(icon);
        if (d != null) {
            d = d.mutate();
            d.setBounds(0, 0, px(16), px(16));
            d.setTintList(ColorStateList.valueOf(0xFFB9CBE6));
            c.setCompoundDrawables(d, null, null, null);
            c.setCompoundDrawablePadding(px(8));
        }
        chips.add(c);
        dock.addView(c);
    }

    // ---------- плитки ----------

    private List<String> favs() {
        String s = prefs.getString("favs", DEFAULT_FAVS);
        List<String> out = new ArrayList<>();
        for (String x : s.split(",")) if (!x.isEmpty()) out.add(x);
        return out;
    }

    private void saveFavs(List<String> f) { prefs.edit().putString("favs", TextUtils.join(",", f)).apply(); }

    private AppInfo app(String pkg) {
        for (AppInfo a : apps) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    private String labelOf(String id) {
        if (HDMI.equals(id)) return hdmiLabel();
        if (USB.equals(id)) return "Флешка";
        if (ADD.equals(id)) return "Добавить";
        AppInfo a = app(id);
        return a != null ? a.label : id;
    }

    private void renderTiles() {
        stage.removeAllViews();
        tiles.clear();
        rings.clear();
        tileIds.clear();
        for (String id : favs()) {
            if (id.startsWith("#") || app(id) != null) tileIds.add(id);
        }
        tileIds.add(ADD);
        for (String id : tileIds) {
            FrameLayout t = makeTile(id);
            tiles.add(t);
            stage.addView(t);
        }
        cur = Math.max(0, Math.min(cur, tileIds.size() - 1));
        layoutTiles(false);
        refreshFocus();
    }

    private FrameLayout makeTile(String id) {
        int w = px(208), h = px(117), m = px(3);
        FrameLayout box = new FrameLayout(this);
        box.setClipChildren(false);
        box.setClipToPadding(false);
        box.setOutlineProvider(null);
        box.setLayoutParams(new FrameLayout.LayoutParams(w + 2 * m, h + 2 * m, Gravity.CENTER));
        box.setCameraDistance(8000 * dp);

        // Плитка рисуется в отдельный слой с прозрачной каймой: при повороте в 3D
        // края сглаживаются, без «лесенки».
        FrameLayout holder = new FrameLayout(this);
        holder.setPadding(m, m, m, m);
        holder.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        box.addView(holder, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout card = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0x2EFFFFFF, 0x0DFFFFFF});
        g.setCornerRadius(px(18));
        if (ADD.equals(id)) g.setStroke(px(1), 0x66A0DCFF, px(6), px(4));
        else g.setStroke(px(1), 0x29FFFFFF);
        card.setBackground(g);
        card.setClipToOutline(true);
        holder.addView(card, new FrameLayout.LayoutParams(-1, -1));

        AppInfo a = id.startsWith("#") ? null : app(id);
        if (a != null && a.banner != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            ImageView iv = new ImageView(this);
            Drawable icon = null;
            if (a != null) icon = a.icon;
            else if (HDMI.equals(id)) icon = getDrawable(R.drawable.ic_hdmi);
            else if (USB.equals(id)) icon = getDrawable(R.drawable.ic_usb);
            else if (ADD.equals(id)) icon = getDrawable(R.drawable.ic_plus);
            if (icon != null && a == null) {
                icon = icon.mutate();
                icon.setTintList(ColorStateList.valueOf(0xFFDFEEFF));
            }
            iv.setImageDrawable(icon);
            col.addView(iv, new LinearLayout.LayoutParams(px(a != null ? 44 : 34), px(a != null ? 44 : 34)));
            TextView name = text(13, 0xFFDFEEFF);
            name.setText(labelOf(id));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(px(8), px(8), px(8), 0);
            col.addView(name);
            card.addView(col, new FrameLayout.LayoutParams(-1, -1));
        }
        if (USB.equals(id) && usbMounted) {
            TextView badge = text(10, 0xFF000000);
            badge.setText("USB");
            badge.setTypeface(Typeface.MONOSPACE);
            badge.setPadding(px(6), px(2), px(6), px(2));
            badge.setBackground(rounded(0xFFFFD36B, 6, 0));
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            bl.setMargins(0, px(8), px(10), 0);
            card.addView(badge, bl);
        }

        float inset = px(14);
        Views.NeonFrame ringView = new Views.NeonFrame(this, inset, px(18));
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(w + 2 * (int) inset, h + 2 * (int) inset);
        rl.leftMargin = m - (int) inset;
        rl.topMargin = m - (int) inset;
        ringView.setVisibility(View.INVISIBLE);
        box.addView(ringView, rl);
        rings.add(ringView);
        return box;
    }

    private void layoutTiles(boolean animate) {
        for (int i = 0; i < tiles.size(); i++) {
            View t = tiles.get(i);
            int d = i - cur, ad = Math.abs(d);
            float x = (d * 175f * sizeK + Math.signum(d) * 30f) * dp;
            float rot = Math.max(-40f, Math.min(40f, -d * 28f));
            float sc = (ad == 0 ? 1.22f : Math.max(0.6f, 1f - ad * 0.14f)) * sizeK;
            float alpha = ad > 3 ? 0f : (ad == 0 ? 1f : 1f - ad * 0.22f);
            t.setTranslationZ(100 - ad);
            if (animate) {
                t.animate().translationX(x).scaleX(sc).scaleY(sc).rotationY(rot).alpha(alpha)
                        .setDuration(280).setInterpolator(new DecelerateInterpolator(2f)).start();
            } else {
                t.setTranslationX(x);
                t.setScaleX(sc);
                t.setScaleY(sc);
                t.setRotationY(rot);
                t.setAlpha(alpha);
            }
        }
    }

    private void refreshFocus() {
        for (int i = 0; i < rings.size(); i++) {
            rings.get(i).setVisibility(i == cur && !inDock && panelKind == null ? View.VISIBLE : View.INVISIBLE);
        }
        for (int i = 0; i < chips.size(); i++) {
            boolean on = inDock && i == dockI && panelKind == null;
            TextView c = chips.get(i);
            c.setBackground(on ? rounded(0x1F3EF2FF, 13, 0x803EF2FF) : null);
            c.setTextColor(on ? 0xFFFFFFFF : 0xFFB9CBE6);
        }
        focusName.setText(cur < tileIds.size() ? labelOf(tileIds.get(cur)) : "");
    }

    // ---------- пульт ----------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A;
        boolean back = k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B || k == KeyEvent.KEYCODE_ESCAPE;
        boolean arrow = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN;
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            resetIdle();
            if (saver) {
                exitSaver(true);
                if (ok || back || arrow) return true; // кнопки навигации только будят экран; громкость работает как обычно
            }
        }
        if (!ok && !back && !arrow) return super.dispatchKeyEvent(e);
        if (editing) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && !(ok && e.getRepeatCount() > 0)) editKey(k, ok, back, e.getRepeatCount());
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (ok && e.getRepeatCount() > 0) return true;
            onKey(k, ok, back);
        }
        return true;
    }

    private void onKey(int k, boolean ok, boolean back) {
        if (panelKind != null) {
            if (back) { sfx.back(); closePanel(); return; }
            int n = items.size();
            if (n == 0) return;
            int was = panelI;
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) panelI = Math.min(n - 1, panelI + 1);
            if (k == KeyEvent.KEYCODE_DPAD_UP) panelI = Math.max(0, panelI - 1);
            if (panelI != was) sfx.move();
            if (ok) {
                Item it = items.get(panelI);
                if (it.action != null) { sfx.ok(); it.action.run(); }
            }
            markPanel();
            return;
        }
        if (back) return; // на главном экране «Назад» ничего не делает
        boolean steer = prefs.getBoolean("steer", true);
        if (!inDock) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT && cur > 0) { cur--; sfx.move(); if (steer) space.steer(-1f); }
            else if (k == KeyEvent.KEYCODE_DPAD_RIGHT && cur < tiles.size() - 1) { cur++; sfx.move(); if (steer) space.steer(1f); }
            else if (k == KeyEvent.KEYCODE_DPAD_DOWN) { inDock = true; sfx.move(); }
            else if (ok && cur < tileIds.size()) open(tileIds.get(cur));
            layoutTiles(true);
        } else {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT && dockI > 0) { dockI--; sfx.move(); }
            else if (k == KeyEvent.KEYCODE_DPAD_RIGHT && dockI < chips.size() - 1) { dockI++; sfx.move(); }
            else if (k == KeyEvent.KEYCODE_DPAD_UP) { inDock = false; sfx.move(); }
            else if (ok) { sfx.ok(); dockAction(dockI); }
        }
        refreshFocus();
    }

    private void dockAction(int i) {
        if (i == 0) openPanel("apps");
        else if (i == 1) openPanel("bg");
        else if (i == 2) openPanel("look");
        else start(new Intent(Settings.ACTION_SETTINGS), "Настройки не открылись");
    }

    // ---------- запуск ----------

    private void open(String id) {
        if (ADD.equals(id)) { sfx.ok(); openPanel("apps"); return; }
        if (USB.equals(id) && !usbMounted) { sfx.back(); toast("Флешка не вставлена"); return; }
        if (HDMI.equals(id) && hdmiTarget() == null) { sfx.ok(); openPanel("hdmi"); return; }
        if (!HDMI.equals(id) && !USB.equals(id) && launchIntent(id) == null) { sfx.back(); toast("Приложение не найдено"); return; }
        if (prefs.getBoolean("warp", true)) {
            sfx.warp();
            space.boost();
            uiBox.animate().alpha(0f).setDuration(400).start();
            warpView.start(() -> {
                if (!doOpen(id)) { uiBox.setAlpha(1f); warpView.reset(); }
            });
        } else {
            sfx.ok();
            doOpen(id);
        }
    }

    private boolean doOpen(String id) {
        if (HDMI.equals(id)) return switchHdmi();
        if (USB.equals(id)) return openUsb();
        Intent i = launchIntent(id);
        return i != null && start(i, "Не удалось открыть");
    }

    private Intent launchIntent(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i;
    }

    private boolean start(Intent i, String err) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            toast(err);
            return false;
        }
    }

    private boolean openUsb() {
        if (!usbMounted) { toast("Флешка не вставлена"); return false; }
        for (String p : MEDIA_PLAYERS) {
            Intent i = launchIntent(p);
            if (i != null) return start(i, "Медиаплеер не открылся");
        }
        toast("Медиаплеер не найден");
        return false;
    }

    // ---------- HDMI ----------

    private List<TvInputInfo> hdmiInputs() {
        List<TvInputInfo> out = new ArrayList<>();
        TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) return out;
        for (TvInputInfo in : tim.getTvInputList())
            if (in.isPassthroughInput() && in.getType() == TvInputInfo.TYPE_HDMI) out.add(in);
        return out;
    }

    private String inputLabel(TvInputInfo in) {
        CharSequence c = in.loadCustomLabel(this);
        if (c != null && c.length() > 0) return c.toString();
        CharSequence l = in.loadLabel(this);
        return l != null ? l.toString() : "HDMI";
    }

    private boolean inputConnected(TvInputInfo in) {
        TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        return tim != null && tim.getInputState(in.getId()) == TvInputManager.INPUT_STATE_CONNECTED;
    }

    private String hdmiLabel() {
        String id = prefs.getString("hdmi", null);
        if (id != null) for (TvInputInfo in : hdmiInputs()) if (in.getId().equals(id)) return inputLabel(in);
        return "HDMI";
    }

    private TvInputInfo hdmiTarget() {
        List<TvInputInfo> ins = hdmiInputs();
        String saved = prefs.getString("hdmi", null);
        for (TvInputInfo in : ins) if (in.getId().equals(saved)) return in;
        List<TvInputInfo> conn = new ArrayList<>();
        for (TvInputInfo in : ins) if (inputConnected(in)) conn.add(in);
        return conn.size() == 1 ? conn.get(0) : null;
    }

    private boolean switchHdmi() {
        TvInputInfo target = hdmiTarget();
        if (target == null) { openPanel("hdmi"); return false; }
        return start(new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(target.getId())),
                "Не удалось переключить вход");
    }

    // ---------- панели ----------

    private void openPanel(String kind) {
        panelKind = kind;
        rebuildPanel(0);
        if (panel.getVisibility() != View.VISIBLE) {
            panel.setVisibility(View.VISIBLE);
            panel.setTranslationX(px(380));
            panel.animate().translationX(0).setDuration(220).setInterpolator(new DecelerateInterpolator(2f)).start();
        }
        refreshFocus();
    }

    private void closePanel() {
        panelKind = null;
        panel.animate().translationX(px(380)).setDuration(180)
                .withEndAction(() -> { if (panelKind == null) panel.setVisibility(View.GONE); }).start();
        refreshFocus();
    }

    private void rebuildPanel(int keepIndex) {
        items.clear();
        panelList.removeAllViews();
        switch (panelKind) {
            case "apps": buildAppsPanel(); break;
            case "bg": buildBgPanel(); break;
            case "look": buildLookPanel(); break;
            case "hdmi": buildHdmiPanel(); break;
        }
        panelI = Math.max(0, Math.min(keepIndex, items.size() - 1));
        markPanel();
    }

    private void group(String s) {
        TextView g = text(10, Views.CYAN);
        g.setText(s);
        g.setTypeface(Typeface.MONOSPACE);
        g.setLetterSpacing(0.15f);
        g.setAllCaps(true);
        g.setAlpha(0.85f);
        g.setPadding(px(2), px(12), 0, px(6));
        panelList.addView(g);
    }

    private Item item(String left, String right, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(12), px(10), px(12), px(10));
        TextView l = text(14, TEXT);
        l.setText(left);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        TextView r = text(11, MUTED);
        r.setText(right);
        r.setSingleLine(true);
        r.setPadding(px(8), 0, 0, 0);
        row.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(r, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = px(6);
        panelList.addView(row, lp);
        Item it = new Item();
        it.row = row;
        it.right = r;
        it.action = action;
        items.add(it);
        return it;
    }

    private void markPanel() {
        for (int i = 0; i < items.size(); i++) {
            boolean on = i == panelI;
            items.get(i).row.setBackground(on ? rounded(0x1A3EF2FF, 12, 0x8C3EF2FF) : rounded(0x09FFFFFF, 12, 0));
        }
        if (items.isEmpty()) return;
        View r = items.get(panelI).row;
        panelScroll.post(() -> panelScroll.smoothScrollTo(0, Math.max(0, r.getTop() - panelScroll.getHeight() / 3)));
    }

    private void buildAppsPanel() {
        panelTitle.setText("Приложения");
        panelSub.setText("OK — добавить в избранное или убрать");
        group("// Специальные плитки");
        favItem(HDMI, "HDMI".equals(hdmiLabel()) ? "Вход HDMI" : "Вход HDMI · " + hdmiLabel());
        favItem(USB, "Флешка");
        group("// Установленные");
        if (!appsLoaded) item("Загружаю список…", "", null);
        for (AppInfo a : apps) favItem(a.pkg, a.label);
    }

    private void favItem(String id, String label) {
        final Item[] holder = new Item[1];
        holder[0] = item(label, favs().contains(id) ? "★ избранное" : "☆", () -> {
            List<String> f = favs();
            if (f.contains(id)) f.remove(id); else f.add(id);
            saveFavs(f);
            holder[0].right.setText(f.contains(id) ? "★ избранное" : "☆");
            renderTiles();
        });
    }

    private void buildBgPanel() {
        String kind = bgKind();
        panelTitle.setText("Фон");
        panelSub.setText("Статичные почти не нагружают ТВ, живые — анимация 30 кадров/с");
        group("// Статичные");
        item("Северное сияние", mark(kind.equals("aurora"), "по умолчанию"), () -> setBg("aurora"));
        item("Сияние и метеоры", mark(kind.equals("meteors"), "изредка"), () -> setBg("meteors"));
        item("Чёрный", mark(kind.equals("black"), "без нагрузки"), () -> setBg("black"));
        group("// Живые");
        item("Звёздный поток", mark(kind.equals("stars"), "полёт"), () -> setBg("stars"));
        item("Synthwave", mark(kind.equals("synth"), "ретро-солнце"), () -> setBg("synth"));
        item("Туманность", mark(kind.equals("nebula"), "галактика"), () -> setBg("nebula"));
        item("Чёрная дыра", mark(kind.equals("hole"), "диск"), () -> setBg("hole"));
        group("// Твои файлы");
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            item("Разрешить доступ к файлам", "нужно один раз", () ->
                    requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_FILES));
            return;
        }
        if (media == null) {
            item("Ищу фото и видео…", "", null);
            scanMedia();
            return;
        }
        if (media.isEmpty()) {
            item("Файлов не найдено", "пришли через Send Files", null);
            return;
        }
        String curFile = prefs.getString("bgSource", "");
        for (File f : media) {
            String right = (isVideo(f.getName()) ? "видео" : "фото") + " · " + where(f);
            item(f.getName(), kind.equals("file") && f.getAbsolutePath().equals(curFile) ? "✓ " + right : right,
                    () -> pickFile(f));
        }
    }

    /** Старые значения фона из прошлых версий приводятся к нынешним. */
    private String bgKind() {
        String k = prefs.getString("bg", "aurora");
        switch (k) {
            case "aurora": case "meteors": case "black": case "stars": case "synth": case "nebula": case "hole": case "file":
                return k;
            default:
                return "aurora";
        }
    }

    private static String mark(boolean on, String s) { return on ? "✓ " + s : s; }

    private static final int[] SAVER_MS = {0, 60_000, 300_000, 600_000};
    private static final String[] SAVER_NAMES = {"выкл", "1 мин", "5 мин", "10 мин"};

    private void toggle(String label, String key, Runnable after) {
        item(label, prefs.getBoolean(key, true) ? "вкл" : "выкл", () -> {
            prefs.edit().putBoolean(key, !prefs.getBoolean(key, true)).apply();
            if (after != null) after.run();
            rebuildPanel(panelI);
        });
    }

    private void buildLookPanel() {
        panelTitle.setText("Вид");
        panelSub.setText("Настройки главного экрана");
        group("// Эффекты");
        toggle("Гиперпрыжок при запуске", "warp", null);
        toggle("Звёзды следуют за пультом", "steer", null);
        toggle("Звуки интерфейса", "sound", () -> sfx.enabled = prefs.getBoolean("sound", true));
        int si = saverIndex();
        item("Заставка без нажатий", SAVER_NAMES[si], () -> {
            prefs.edit().putInt("saver", (saverIndex() + 1) % SAVER_MS.length).apply();
            resetIdle();
            rebuildPanel(panelI);
        });
        toggle("Погода в Байройте", "weather", () -> loadWeather(false));
        group("// Размер плиток");
        float[] sizes = {0.85f, 1f, 1.18f};
        String[] names = {"Компактные", "Стандарт", "Крупные"};
        for (int i = 0; i < sizes.length; i++) {
            final float sz = sizes[i];
            item(names[i], Math.abs(sizeK - sz) < 0.01f ? "✓" : "", () -> {
                sizeK = sz;
                prefs.edit().putFloat("size", sz).apply();
                layoutTiles(true);
                rebuildPanel(panelI);
            });
        }
        group("// Экран");
        item("Редактор экрана", "двигать, размер, прозрачность", () -> { closePanel(); startEdit(); });
        item("Сбросить расположение", "как было", () -> { lay.reset(); lay.applyAll(false); toast("Расположение сброшено"); });
        toggle("Неоновая сетка (у сияния)", "grid", this::applyBackground);
        group("// Плитка HDMI");
        item("Какой вход открывать", hdmiLabel(), () -> openPanel("hdmi"));
    }

    private int saverIndex() {
        int i = prefs.getInt("saver", 2);
        return i >= 0 && i < SAVER_MS.length ? i : 2;
    }

    private void buildHdmiPanel() {
        panelTitle.setText("Вход HDMI");
        panelSub.setText("Какой вход открывает плитка HDMI");
        String saved = prefs.getString("hdmi", null);
        group("// Автоматически");
        item("Тот, что подключён", saved == null ? "✓" : "", () -> {
            prefs.edit().remove("hdmi").apply();
            renderTiles();
            rebuildPanel(panelI);
        });
        group("// Входы");
        List<TvInputInfo> ins = hdmiInputs();
        if (ins.isEmpty()) item("Входы HDMI не найдены", "", null);
        for (TvInputInfo in : ins) {
            String st = inputConnected(in) ? "подключён" : "пусто";
            item(inputLabel(in), (in.getId().equals(saved) ? "✓ " : "") + st, () -> {
                prefs.edit().putString("hdmi", in.getId()).apply();
                renderTiles();
                closePanel();
                toast("Плитка HDMI: " + inputLabel(in));
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_FILES && "bg".equals(panelKind)) {
            media = null;
            rebuildPanel(panelI);
        }
    }

    // ---------- фон ----------

    private void setBg(String kind) {
        prefs.edit().putString("bg", kind).apply();
        applyBackground();
        if ("bg".equals(panelKind)) rebuildPanel(panelI);
        toast("Фон изменён");
    }

    private void stopLive() {
        space.setRunning(false);
        if (player != null) {
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        if (videoSurface != null) {
            videoSurface.release();
            videoSurface = null;
        }
    }

    private void applyBackground() {
        stopLive();
        video.setVisibility(View.GONE);
        String kind = bgKind();
        boolean grid = prefs.getBoolean("grid", true);
        gridView.setVisibility(View.GONE);
        space.setMode("none");
        switch (kind) {
            case "black":
                bgImage.setImageDrawable(new ColorDrawable(0xFF02030A));
                break;
            case "stars": case "synth": case "nebula": case "hole":
                bgImage.setImageDrawable(new ColorDrawable(0xFF02030A));
                space.setMode(kind);
                space.setRunning(started);
                break;
            case "meteors":
                bgImage.setImageResource(R.drawable.aurora);
                gridView.setVisibility(grid ? View.VISIBLE : View.GONE);
                space.setMode("meteors");
                space.setRunning(started);
                break;
            case "file":
                File f = new File(prefs.getString("bgFile", ""));
                if (!f.exists()) {
                    bgImage.setImageResource(R.drawable.aurora);
                } else if (isVideo(f.getName())) {
                    bgImage.setImageDrawable(new ColorDrawable(0xFF02030A));
                    if (started) playVideo(f);
                } else {
                    showImage(f);
                }
                break;
            default:
                bgImage.setImageResource(R.drawable.aurora);
                gridView.setVisibility(grid ? View.VISIBLE : View.GONE);
        }
    }

    private void showImage(File f) {
        String path = f.getAbsolutePath() + ":" + f.lastModified();
        if (path.equals(imagePath) && imageBitmap != null) {
            bgImage.setImageBitmap(imageBitmap);
            return;
        }
        worker.execute(() -> {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 1920 || o.outHeight / (sample * 2) >= 1080) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            ui.post(() -> {
                if (b == null) { toast("Картинку не удалось открыть"); return; }
                imagePath = path;
                imageBitmap = b;
                if ("file".equals(prefs.getString("bg", ""))) bgImage.setImageBitmap(b);
            });
        });
    }

    private void playVideo(File f) {
        video.setVisibility(View.VISIBLE);
        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { startPlayer(f); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                if (player != null) { try { player.release(); } catch (Exception ignored) {} player = null; }
                if (videoSurface != null) { videoSurface.release(); videoSurface = null; }
                return true;
            }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        if (video.isAvailable()) startPlayer(f);
    }

    private void startPlayer(File f) {
        if (player != null || !started) return;
        try {
            videoSurface = new Surface(video.getSurfaceTexture());
            player = new MediaPlayer();
            player.setSurface(videoSurface);
            player.setDataSource(f.getAbsolutePath());
            player.setLooping(true);
            player.setVolume(0f, 0f);
            player.setOnPreparedListener(mp -> {
                cropVideo(mp.getVideoWidth(), mp.getVideoHeight());
                mp.start();
            });
            player.setOnErrorListener((mp, what, extra) -> {
                toast("Видео не воспроизводится");
                return true;
            });
            player.prepareAsync();
        } catch (Exception e) {
            toast("Видео не воспроизводится");
            stopLive();
        }
    }

    /** Растянуть видео на весь экран без полос (обрезать края). */
    private void cropVideo(int vw, int vh) {
        float w = video.getWidth(), h = video.getHeight();
        if (vw <= 0 || vh <= 0 || w <= 0 || h <= 0) return;
        float s = Math.max(w / vw, h / vh);
        Matrix m = new Matrix();
        m.setScale(vw * s / w, vh * s / h, w / 2f, h / 2f);
        video.setTransform(m);
    }

    private static boolean isVideo(String n) {
        String s = n.toLowerCase(Locale.ROOT);
        return s.endsWith(".mp4") || s.endsWith(".mkv") || s.endsWith(".webm") || s.endsWith(".mov") || s.endsWith(".3gp");
    }

    private static boolean isMedia(String n) {
        String s = n.toLowerCase(Locale.ROOT);
        return isVideo(s) || s.endsWith(".jpg") || s.endsWith(".jpeg") || s.endsWith(".png") || s.endsWith(".webp");
    }

    private String where(File f) {
        String p = f.getAbsolutePath();
        if (!p.startsWith("/storage/emulated/")) return "флешка";
        if (p.contains("/Download/")) return "Download";
        File parent = f.getParentFile();
        return parent != null ? parent.getName() : "";
    }

    private void scanMedia() {
        if (scanning) return;
        scanning = true;
        worker.execute(() -> {
            List<File> roots = new ArrayList<>(Arrays.asList(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM)));
            roots.addAll(usbRoots());
            List<File> found = new ArrayList<>();
            for (File r : roots) walk(r, 0, found);
            Collections.sort(found, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            List<File> res = found.size() > 80 ? new ArrayList<>(found.subList(0, 80)) : found;
            ui.post(() -> {
                scanning = false;
                media = res;
                if ("bg".equals(panelKind)) rebuildPanel(panelI);
            });
        });
    }

    private void walk(File dir, int depth, List<File> out) {
        if (dir == null || depth > 4 || out.size() > 400) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) walk(f, depth + 1, out);
            else if (isMedia(f.getName()) && f.length() > 0) out.add(f);
        }
    }

    private List<File> usbRoots() {
        List<File> out = new ArrayList<>();
        StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
        if (sm == null) return out;
        for (StorageVolume v : sm.getStorageVolumes()) {
            if (!v.isRemovable() || !Environment.MEDIA_MOUNTED.equals(v.getState())) continue;
            File d = Build.VERSION.SDK_INT >= 30 ? v.getDirectory() : null;
            if (d != null) out.add(d);
        }
        return out;
    }

    /** Копирует файл к себе: фон останется, даже если оригинал удалят или вынут флешку. */
    private void pickFile(File src) {
        toast("Ставлю фон…");
        worker.execute(() -> {
            String name = src.getName();
            String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT) : "";
            File dst = new File(getFilesDir(), "wallpaper" + ext);
            boolean ok = true;
            try {
                File[] old = getFilesDir().listFiles();
                if (old != null) for (File o : old) if (o.getName().startsWith("wallpaper")) o.delete();
                try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
            } catch (Exception e) {
                ok = false;
            }
            final boolean done = ok;
            ui.post(() -> {
                if (!done) { toast("Не удалось скопировать файл"); return; }
                imagePath = null;
                imageBitmap = null;
                prefs.edit().putString("bg", "file").putString("bgFile", dst.getAbsolutePath())
                        .putString("bgSource", src.getAbsolutePath()).apply();
                applyBackground();
                if ("bg".equals(panelKind)) rebuildPanel(panelI);
                toast("Фон изменён");
            });
        });
    }

    // ---------- часы, флешка, сеть ----------

    private void updateClock() {
        Date now = new Date();
        Locale ru = new Locale("ru");
        timeView.setText(new SimpleDateFormat("HH:mm", ru).format(now));
        dateView.setText(new SimpleDateFormat("EEEE, d MMMM", ru).format(now));
    }

    // ---------- редактор экрана ----------

    private void buildEditor() {
        lay = new ScreenLayout(prefs, dp);
        ScreenLayout.El clock = lay.add("clock", "Часы", true, clockBox);
        if (!prefs.contains("lay_clock") && !prefs.getBoolean("clock", true)) clock.v = false; // настройка из прошлых версий
        lay.add("weather", "Погода", true, weatherPill);
        lay.add("status", "Сеть и флешка", true, usbPill, netPill);
        lay.add("tiles", "Плитки", false, focusName, stage);
        lay.add("dock", "Меню", false, dock);

        guideX = new View(this);
        guideX.setBackgroundColor(0x59FF4FD8);
        guideX.setVisibility(View.GONE);
        root.addView(guideX, new FrameLayout.LayoutParams(px(1), -1, Gravity.CENTER_HORIZONTAL));
        guideY = new View(this);
        guideY.setBackgroundColor(0x59FF4FD8);
        guideY.setVisibility(View.GONE);
        root.addView(guideY, new FrameLayout.LayoutParams(-1, px(1), Gravity.CENTER_VERTICAL));

        editFrame = new View(this);
        GradientDrawable fr = new GradientDrawable();
        fr.setCornerRadius(px(10));
        fr.setStroke(px(2), Views.CYAN);
        fr.setColor(0x143EF2FF);
        editFrame.setBackground(fr);
        editFrame.setVisibility(View.GONE);
        uiBox.addView(editFrame, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START));

        editBar = text(13, TEXT);
        editBar.setPadding(px(16), px(9), px(16), px(9));
        editBar.setBackground(rounded(0xEB060A16, 14, 0x993EF2FF));
        editBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        bl.topMargin = px(110);
        uiBox.addView(editBar, bl);
    }

    private List<ScreenLayout.El> editEls() {
        List<ScreenLayout.El> r = new ArrayList<>();
        for (ScreenLayout.El e : lay.els) if (e.present()) r.add(e);
        return r;
    }

    private void startEdit() {
        exitSaver(false);
        editing = true;
        editI = 0;
        editMode = 0;
        inDock = false;
        refreshFocus();
        lay.applyAll(true);
        editFrame.setVisibility(View.VISIBLE);
        editBar.setVisibility(View.VISIBLE);
        guideX.setVisibility(View.VISIBLE);
        guideY.setVisibility(View.VISIBLE);
        ui.post(this::editUi);
    }

    private void stopEdit() {
        editing = false;
        for (ScreenLayout.El e : lay.els) lay.save(e);
        lay.applyAll(false);
        editFrame.setVisibility(View.GONE);
        editBar.setVisibility(View.GONE);
        guideX.setVisibility(View.GONE);
        guideY.setVisibility(View.GONE);
        resetIdle();
        toast("Расположение сохранено");
    }

    private void editKey(int k, boolean ok, boolean back, int repeat) {
        List<ScreenLayout.El> list = editEls();
        if (list.isEmpty()) { stopEdit(); return; }
        if (editI >= list.size()) editI = 0;
        ScreenLayout.El e = list.get(editI);
        boolean left = k == KeyEvent.KEYCODE_DPAD_LEFT, right = k == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean up = k == KeyEvent.KEYCODE_DPAD_UP, down = k == KeyEvent.KEYCODE_DPAD_DOWN;
        if (ok) {
            editMode = (editMode + 1) % 4;
            sfx.ok();
        } else if (back) {
            sfx.back();
            if (editMode != 0) editMode = 0;
            else { stopEdit(); return; }
        } else if (editMode == 0) {
            int n = list.size();
            editI = (editI + (left || up ? -1 : 1) + n) % n;
            sfx.move();
        } else if (editMode == 1) {
            float st = repeat > 3 ? 24 : 8; // удержание кнопки двигает быстрее
            if (left) e.dx -= st;
            if (right) e.dx += st;
            if (up) e.dy -= st;
            if (down) e.dy += st;
            float w = uiBox.getWidth() / dp, h = uiBox.getHeight() / dp;
            e.dx = ScreenLayout.clamp(e.dx, -w, w);
            e.dy = ScreenLayout.clamp(e.dy, -h, h);
        } else if (editMode == 2) {
            e.s = Math.round(ScreenLayout.clamp(e.s + (right || up ? 0.05f : -0.05f), 0.5f, 2f) * 100) / 100f;
            sfx.move();
        } else {
            if (left || right) e.a = Math.round(ScreenLayout.clamp(e.a + (right ? 0.1f : -0.1f), 0.1f, 1f) * 10) / 10f;
            else if (down) {
                if (e.canHide) e.v = false;
                else toast(e.name + " скрыть нельзя — без него не попасть в меню");
            } else e.v = true;
            sfx.move();
        }
        lay.apply(e, true);
        editUi();
    }

    private void editUi() {
        if (!editing) return;
        List<ScreenLayout.El> list = editEls();
        if (list.isEmpty()) return;
        if (editI >= list.size()) editI = 0;
        ScreenLayout.El e = list.get(editI);

        // рамка вокруг видимой части элемента
        float l = Float.MAX_VALUE, t = Float.MAX_VALUE, r = -Float.MAX_VALUE, b = -Float.MAX_VALUE;
        for (View v : e.views) {
            if (v.getVisibility() == View.GONE) continue;
            float x = v.getLeft() + v.getTranslationX(), y = v.getTop() + v.getTranslationY();
            for (View p = (View) v.getParent(); p != null && p != uiBox; p = (View) p.getParent()) {
                x += p.getLeft() + p.getTranslationX();
                y += p.getTop() + p.getTranslationY();
            }
            float w = v.getWidth(), h = v.getHeight();
            float vx = x + v.getPivotX() * (1 - v.getScaleX()), vy = y + v.getPivotY() * (1 - v.getScaleY());
            l = Math.min(l, vx);
            t = Math.min(t, vy);
            r = Math.max(r, vx + w * v.getScaleX());
            b = Math.max(b, vy + h * v.getScaleY());
        }
        if (l < r) {
            int pad = px(6);
            ViewGroup.LayoutParams lp = editFrame.getLayoutParams();
            lp.width = Math.round(r - l) + pad * 2;
            lp.height = Math.round(b - t) + pad * 2;
            editFrame.setLayoutParams(lp);
            editFrame.setX(l - pad);
            editFrame.setY(t - pad);
        }

        // плашка: название, режимы, подсказка
        String[] modes = {"ВЫБОР", "ДВИГАТЬ", "РАЗМЕР", "ПРОЗРАЧНОСТЬ"};
        String hint;
        if (editMode == 0) hint = "◀ ▶ какой элемент";
        else if (editMode == 1) hint = "стрелки двигают";
        else if (editMode == 2) hint = Math.round(e.s * 100) + "%  ◀ ▶";
        else hint = (e.v ? Math.round(e.a * 100) + "%" : "скрыт") + "  ◀ ▶" + (e.canHide ? "  ▼ скрыть ▲ показать" : "");
        StringBuilder sb = new StringBuilder();
        sb.append(e.name.toUpperCase()).append("     ");
        int[] at = new int[4];
        for (int i = 0; i < 4; i++) {
            at[i] = sb.length();
            sb.append(modes[i]).append("   ");
        }
        sb.append("  ").append(hint).append("     OK режим · Назад ").append(editMode == 0 ? "сохранить" : "к выбору");
        SpannableString ss = new SpannableString(sb);
        ss.setSpan(new ForegroundColorSpan(Views.CYAN), 0, e.name.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        for (int i = 0; i < 4; i++)
            ss.setSpan(new ForegroundColorSpan(i == editMode ? 0xFFFFD36B : MUTED), at[i], at[i] + modes[i].length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        editBar.setText(ss);
    }

    // ---------- заставка ----------

    private void resetIdle() {
        ui.removeCallbacks(saverRun);
        int ms = SAVER_MS[saverIndex()];
        if (ms > 0 && started) ui.postDelayed(saverRun, ms);
    }

    /** Плитки и меню растворяются, часы выезжают в центр. Фон продолжает жить. */
    private void enterSaver() {
        if (saver || editing || panelKind != null || !started) return;
        saver = true;
        for (View v : new View[]{stage, dock, focusName, statusBox}) v.animate().alpha(0f).setDuration(800).start();
        clockBox.animate().alpha(1f).setDuration(800).start(); // в заставке часы видны, даже если скрыты на экране
        float dx = (uiBox.getWidth() - uiBox.getPaddingLeft() - uiBox.getPaddingRight() - clockBox.getWidth()) / 2f;
        float dy = (uiBox.getHeight() - uiBox.getPaddingTop() - uiBox.getPaddingBottom()) * 0.42f - clockBox.getHeight() / 2f;
        clockBox.animate().translationX(dx).translationY(dy).scaleX(1.45f).scaleY(1.45f).alpha(1f).setDuration(800).start();
    }

    private void exitSaver(boolean animate) {
        boolean was = saver;
        saver = false;
        long d = animate ? 400 : 0;
        for (View v : new View[]{stage, dock, focusName, statusBox}) {
            float to = v == statusBox ? 1f : lay.alphaOf(v);
            v.animate().cancel();
            if (d == 0) v.setAlpha(to); else v.animate().alpha(to).setDuration(d).start();
        }
        ScreenLayout.El c = lay.of(clockBox);
        clockBox.animate().cancel();
        if (d == 0 || !was) {
            lay.apply(c, false);
        } else {
            clockBox.animate().translationX(c.dx * dp).translationY(c.dy * dp).scaleX(c.s).scaleY(c.s)
                    .alpha(c.alpha(false)).setDuration(d).start();
        }
    }

    // ---------- погода (open-meteo, без ключа, раз в час) ----------

    private void loadWeather(boolean force) {
        if (!prefs.getBoolean("weather", true)) {
            weatherPill.setVisibility(View.GONE);
            return;
        }
        if (prefs.contains("wTemp")) showWeather(prefs.getFloat("wTemp", 0f), prefs.getInt("wCode", 3));
        long age = System.currentTimeMillis() - prefs.getLong("wTime", 0);
        if (!force && age < 30 * 60_000) return;
        try {
            worker.execute(() -> {
                HttpURLConnection h = null;
                try {
                    URL u = new URL("https://api.open-meteo.com/v1/forecast?latitude=49.95&longitude=11.58&current=temperature_2m,weather_code");
                    h = (HttpURLConnection) u.openConnection();
                    h.setConnectTimeout(8000);
                    h.setReadTimeout(8000);
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"))) {
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line);
                    }
                    JSONObject cur = new JSONObject(sb.toString()).getJSONObject("current");
                    float temp = (float) cur.getDouble("temperature_2m");
                    int code = cur.getInt("weather_code");
                    prefs.edit().putFloat("wTemp", temp).putInt("wCode", code).putLong("wTime", System.currentTimeMillis()).apply();
                    ui.post(() -> { if (prefs.getBoolean("weather", true)) showWeather(temp, code); });
                } catch (Exception ignored) {
                    // нет сети — остаётся последнее известное значение
                } finally {
                    if (h != null) h.disconnect();
                }
            });
        } catch (Exception ignored) {}
    }

    private void showWeather(float temp, int code) {
        int icon;
        if (code <= 1) icon = R.drawable.w_sun;
        else if (code <= 3) icon = R.drawable.w_cloud;
        else if (code <= 48) icon = R.drawable.w_fog;
        else if (code <= 67 || (code >= 80 && code <= 82)) icon = R.drawable.w_rain;
        else if (code <= 77 || code == 85 || code == 86) icon = R.drawable.w_snow;
        else icon = R.drawable.w_storm;
        Drawable d = getDrawable(icon);
        if (d != null) {
            d = d.mutate();
            d.setBounds(0, 0, px(14), px(14));
            d.setTintList(ColorStateList.valueOf(0xFFFFD36B));
        }
        weatherPill.setCompoundDrawables(d, null, null, null);
        int t = Math.round(temp);
        weatherPill.setText("Bayreuth " + (t > 0 ? "+" : "") + t + "°");
        weatherPill.setVisibility(View.VISIBLE);
    }

    private void updateUsb() {
        boolean m = !usbRoots().isEmpty();
        usbPill.setVisibility(m ? View.VISIBLE : View.GONE);
        if (m != usbMounted) {
            usbMounted = m;
            if (appsLoaded) renderTiles();
            if (m && started) toast("Флешка подключена");
        }
    }

    private void updateNet() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        String label = "Нет сети";
        if (cm != null) {
            Network n = cm.getActiveNetwork();
            NetworkCapabilities c = n != null ? cm.getNetworkCapabilities(n) : null;
            if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) label = "LAN";
            else if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) label = "Wi-Fi";
            else if (c != null) label = "Сеть";
        }
        boolean online = !label.equals("Нет сети");
        SpannableString t = new SpannableString("● " + label);
        t.setSpan(new ForegroundColorSpan(online ? 0xFF39FF9C : 0xFFFF5470), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        netPill.setText(t);
        netPill.setTextColor(online ? 0xFF8FB0D8 : 0xFFFF8FA0);
    }

    /** Значок сети обновляется сам, когда подключение появляется или пропадает. */
    private final ConnectivityManager.NetworkCallback netCallback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { ui.post(HomeActivity.this::updateNet); }
        @Override public void onLost(Network n) { ui.postDelayed(HomeActivity.this::updateNet, 300); }
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { ui.post(HomeActivity.this::updateNet); }
    };

    // ---------- список приложений ----------

    private void loadApps() {
        worker.execute(() -> {
            PackageManager pm = getPackageManager();
            Map<String, AppInfo> map = new LinkedHashMap<>();
            for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || map.containsKey(pkg)) continue;
                    AppInfo a = new AppInfo();
                    a.pkg = pkg;
                    a.label = String.valueOf(ri.loadLabel(pm));
                    try {
                        a.banner = ri.activityInfo.loadBanner(pm);
                        if (a.banner == null) a.banner = ri.activityInfo.applicationInfo.loadBanner(pm);
                    } catch (Exception ignored) {}
                    a.icon = ri.loadIcon(pm);
                    map.put(pkg, a);
                }
            }
            List<AppInfo> list = new ArrayList<>(map.values());
            Collections.sort(list, (x, y) -> x.label.compareToIgnoreCase(y.label));
            ui.post(() -> {
                apps = list;
                appsLoaded = true;
                renderTiles();
                if ("apps".equals(panelKind)) rebuildPanel(panelI);
            });
        });
    }

    // ---------- подсказка ----------

    private void toast(String s) {
        toastView.setText(s);
        toastView.animate().alpha(1f).setDuration(150).start();
        ui.removeCallbacks(hideToast);
        ui.postDelayed(hideToast, 1800);
    }
}
