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
import android.graphics.Color;
import android.graphics.Shader;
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
import android.os.SystemClock;
import android.app.SearchManager;
import android.net.Uri;
import android.text.Html;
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
import android.view.animation.OvershootInterpolator;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RenderEffect;
import android.os.Build;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.pm.ApplicationInfo;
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
import java.util.HashMap;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
    // премиум-вид
    private LinearLayout heroBox;
    private TextView heroKicker, heroTitle, heroSub, dockHint;
    private FrameLayout dockWrap;
    private View ambient, vignette;
    private GradientDrawable ambientG;
    private int ambientColor;
    private ValueAnimator ambientAnim;
    private final List<Premium.Sheen> sheens = new ArrayList<>();
    private final List<View> selBorders = new ArrayList<>();
    private final List<View> refls = new ArrayList<>();
    private final Map<String, Integer> tileColors = new HashMap<>();
    private Premium.Intro introView;
    private Premium.Glass panelGlass, dockGlass;
    private int heroFor = -1;
    private boolean dockHidden;
    // темы, живой фон, арт-режим
    private Themes.Def themeDef;
    private Themes.Fx themeFx;
    private ValueAnimator bgAnim;
    private boolean bgMoves; // фон уже сам двигается (Волна, Шёлк) — арт-режим его не трогает
    private LinearLayout artBox;
    private TextView artTime, artDate, artWeather;
    private boolean artOn;
    static final String[] SCROLLS = {"spring", "cover", "wheel", "deck", "dock", "orbit", "cinema", "tilt", "flip"};
    static final String[] SCROLL_NAMES = {"Пружина", "Cover Flow", "Барабан", "Колода", "Лупа", "Орбита", "Кино", "Наклон", "Перелистывание"};
    // функции (все выключены по умолчанию, включаются в «Вид → Функции»)
    static final int REQ_AUDIO = 2;
    private PhoneRemote remote;
    private Music music;
    private List<File> musicScan;
    private LinearLayout newsBox, nowBox;
    private TextView newsView, nowView;
    private Views.EqBars eq;
    private long lastLevelAt;
    private boolean okPending;
    private long screenOnAt;
    private final Map<String, Integer> inputStates = new HashMap<>();
    private TvInputManager.TvInputCallback inputCb;
    private final List<String> chipIds = new ArrayList<>();
    private final Random rnd = new Random();
    private final Runnable newsRun = new Runnable() {
        @Override public void run() {
            loadNews(true);
            ui.postDelayed(this, 30 * 60_000);
        }
    };
    private final Runnable eqRun = new Runnable() {
        @Override public void run() {
            if (music == null || !music.playing) { eq.setLevel(0f); return; }
            // без разрешения на звук — просто живые столбики
            if (SystemClock.uptimeMillis() - lastLevelAt > 500) eq.setLevel(0.25f + rnd.nextFloat() * 0.6f);
            ui.postDelayed(this, 140);
        }
    };
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (!Intent.ACTION_SCREEN_ON.equals(i.getAction()) || !feat("intro")) return;
            screenOnAt = SystemClock.elapsedRealtime();
            if (started) playIntro();
        }
    };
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
        themeDef = Themes.apply(prefs.getString("theme", "neon"));
        sfx = new Sfx(this);
        sfx.enabled = prefs.getBoolean("sound", true);
        buildUi();
        setContentView(root);
        lay.applyAll(false);
        root.post(() -> { if (!editing && !saver) lay.applyAll(false); }); // после раскладки — с правильным центром масштаба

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
        setupFeatures();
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
        if (feat("news")) {
            loadNews(false);
            ui.removeCallbacks(newsRun);
            ui.postDelayed(newsRun, 30 * 60_000);
        }
        if (feat("intro") && screenOnAt > 0 && SystemClock.elapsedRealtime() - screenOnAt < 15_000) playIntro();
    }

    @Override
    protected void onStop() {
        if (editing) stopEdit(); // ушли с экрана посреди правки — сохраняем как есть
        started = false;
        ui.removeCallbacks(tick);
        ui.removeCallbacks(saverRun);
        ui.removeCallbacks(weatherRun);
        ui.removeCallbacks(newsRun);
        if (music != null && music.playing) music.stop(); // музыка играет только на главном экране
        if (introView != null) introView.cancel();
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
        try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
        if (remote != null) remote.stop();
        if (music != null) music.stop();
        TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (tim != null && inputCb != null) try { tim.unregisterCallback(inputCb); } catch (Exception ignored) {}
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

        themeFx = new Themes.Fx(this);
        root.addView(themeFx, new FrameLayout.LayoutParams(-1, -1));

        gridView = new ImageView(this);
        gridView.setImageResource(R.drawable.grid);
        gridView.setScaleType(ImageView.ScaleType.FIT_XY);
        gridView.setAlpha(0.55f);
        root.addView(gridView, new FrameLayout.LayoutParams(-1, px(300), Gravity.BOTTOM));

        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x66000006, 0x00000000, 0x00000000, 0x8C000006}));
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        ambient = new View(this);
        ambientG = new GradientDrawable();
        ambientG.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        ambientG.setGradientCenter(0.28f, 0.66f);
        ambientG.setGradientRadius(px(600));
        ambientG.setColors(new int[]{0, 0, 0});
        ambient.setBackground(ambientG);
        root.addView(ambient, new FrameLayout.LayoutParams(-1, -1));
        vignette = new View(this);
        GradientDrawable vg = new GradientDrawable();
        vg.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        vg.setGradientCenter(0.5f, 0.45f);
        vg.setGradientRadius(px(620));
        vg.setColors(new int[]{0x00000000, 0x00000000, 0xA6000000});
        vignette.setBackground(vg);
        vignette.setVisibility(premium() ? View.VISIBLE : View.GONE);
        root.addView(vignette, new FrameLayout.LayoutParams(-1, -1));

        // интерфейс в безопасных полях ТВ
        uiBox = new FrameLayout(this);
        uiBox.setClipChildren(false);
        uiBox.setClipToPadding(false);
        uiBox.setPadding(px(48), px(27), px(48), px(27));
        root.addView(uiBox, new FrameLayout.LayoutParams(-1, -1));

        artBox = new LinearLayout(this);
        artBox.setOrientation(LinearLayout.VERTICAL);
        artTime = text(100, 0xFFEEF4FA);
        artTime.setTypeface(clockFace());
        artTime.setIncludeFontPadding(false);
        artTime.setShadowLayer(px(22), 0, 0, Views.a(0x59, Views.CYAN));
        LinearLayout artRow = new LinearLayout(this);
        artRow.setOrientation(LinearLayout.HORIZONTAL);
        artRow.setGravity(Gravity.CENTER_VERTICAL);
        artRow.setPadding(0, px(14), 0, 0);
        artDate = text(17, 0xD9EEF4FA);
        View bar = new View(this);
        bar.setBackgroundColor(0x80EEF4FA);
        LinearLayout.LayoutParams bpl = new LinearLayout.LayoutParams(px(1), px(18));
        bpl.setMargins(px(16), 0, px(16), 0);
        artWeather = text(17, 0xD9EEF4FA);
        artWeather.setCompoundDrawablePadding(px(6));
        artRow.addView(artDate);
        artRow.addView(bar, bpl);
        artRow.addView(artWeather);
        artBox.addView(artTime);
        artBox.addView(artRow);
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        al.leftMargin = px(96);
        al.bottomMargin = px(84);
        artBox.setVisibility(View.GONE);
        root.addView(artBox, al);

        // часы
        clockBox = new LinearLayout(this);
        clockBox.setOrientation(LinearLayout.HORIZONTAL);
        clockBox.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        timeView = text(62, 0xFFFFFFFF);
        timeView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        timeView.setLetterSpacing(0.03f);
        timeView.setShadowLayer(px(14), 0, 0, Views.a(0x59, Views.CYAN));
        dateView = text(13, DIM);
        dateView.setLetterSpacing(0.22f);
        dateView.setAllCaps(true);
        dateView.setPadding(0, px(8), 0, 0);
        col.addView(timeView);
        col.addView(dateView);
        if (premium()) {
            timeView.setTextSize(70);
            timeView.setTypeface(clockFace());
            timeView.setLetterSpacing(-0.01f);
            timeView.setShadowLayer(0, 0, 0, 0);
            dateView.setTextSize(11);
            dateView.setLetterSpacing(0.3f);
            dateView.setTextColor(0x8CEEF4FA);
            dateView.setPadding(0, px(10), 0, 0);
        }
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
        focusName = text(13, Views.LIGHT);
        focusName.setLetterSpacing(0.45f);
        focusName.setAllCaps(true);
        focusName.setGravity(Gravity.CENTER);
        focusName.setShadowLayer(px(6), 0, 0, Views.a(0x80, Views.CYAN));
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        fl.topMargin = px(168);
        uiBox.addView(focusName, fl);

        heroBox = new LinearLayout(this);
        heroBox.setOrientation(LinearLayout.VERTICAL);
        heroKicker = text(11, Views.CYAN);
        heroKicker.setLetterSpacing(0.3f);
        heroKicker.setAllCaps(true);
        heroKicker.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heroTitle = text(38, 0xFFEEF4FA);
        heroTitle.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        heroTitle.setLetterSpacing(-0.01f);
        heroTitle.setSingleLine(true);
        heroTitle.setPadding(0, px(4), 0, 0);
        heroSub = text(14, 0x8CEEF4FA);
        heroSub.setSingleLine(true);
        heroSub.setPadding(0, px(4), 0, 0);
        heroBox.addView(heroKicker);
        heroBox.addView(heroTitle);
        heroBox.addView(heroSub);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(px(560), -2, Gravity.TOP | Gravity.START);
        hl.topMargin = px(123);
        uiBox.addView(heroBox, hl);
        if (premium()) focusName.setVisibility(View.GONE); else heroBox.setVisibility(View.GONE);

        // карусель
        stage = new FrameLayout(this);
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        FrameLayout.LayoutParams stl = new FrameLayout.LayoutParams(-1, px(200), Gravity.TOP);
        stl.topMargin = px(premium() ? 198 : 200);
        uiBox.addView(stage, stl);

        // док
        dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setPadding(px(6), px(6), px(6), px(6));
        dock.setBackground(rounded(0x8C0A0E1C, 18, 0x2E8CC8FF));
        buildDock();
        dockWrap = new FrameLayout(this);
        dockWrap.setClipChildren(false);
        dockWrap.setClipToPadding(false);
        dockWrap.addView(dock, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        dockHint = text(10, 0x66EEF4FA);
        dockHint.setText("▼   МЕНЮ");
        dockHint.setLetterSpacing(0.3f);
        dockHint.setAlpha(0f);
        dockWrap.addView(dockHint, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        FrameLayout.LayoutParams dwl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        if (premium() && feat("news")) dwl.bottomMargin = px(34); // над строкой новостей
        uiBox.addView(dockWrap, dwl);
        if (premium() && opt("glass")) {
            dockGlass = new Premium.Glass(dock, root, px(16), dp);
            dock.setBackground(dockGlass);
        }

        // панель справа
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(22), px(24), px(22), px(16));
        GradientDrawable pg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xEB141A32, 0xF2080A16});
        pg.setCornerRadius(px(20));
        pg.setStroke(px(1), 0x388CC8FF);
        if (premium() && opt("glass")) {
            panelGlass = new Premium.Glass(panel, root, px(20), dp);
            panel.setBackground(panelGlass);
        } else panel.setBackground(pg);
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

        // новости «Байройт 24» — бегущая строка над меню
        newsBox = new LinearLayout(this);
        newsBox.setOrientation(LinearLayout.HORIZONTAL);
        newsBox.setGravity(Gravity.CENTER_VERTICAL);
        newsBox.setBackground(rounded(0xB3080E1E, 12, Views.a(0x59, Views.VIOLET)));
        newsBox.setPadding(px(4), px(4), px(12), px(4));
        TextView badge = text(10, 0xFF04050C);
        badge.setText("БАЙРОЙТ 24");
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setLetterSpacing(0.12f);
        badge.setPadding(px(10), px(5), px(10), px(5));
        GradientDrawable nbg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{Views.VIOLET, Views.PINK});
        nbg.setCornerRadius(px(9));
        badge.setBackground(nbg);
        newsView = text(13, TEXT);
        newsView.setSingleLine(true);
        newsView.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        newsView.setMarqueeRepeatLimit(-1);
        newsView.setHorizontallyScrolling(true);
        newsView.setPadding(px(12), 0, 0, 0);
        newsView.setText(prefs.getString("newsText", "Загружаю новости…"));
        newsView.setSelected(true);
        newsBox.addView(badge, new LinearLayout.LayoutParams(-2, -2));
        newsBox.addView(newsView, new LinearLayout.LayoutParams(0, -2, 1f));
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        nl.bottomMargin = px(premium() ? 0 : 66); // в премиум-виде меню спрятано, новости — по нижнему краю
        newsBox.setVisibility(feat("news") ? View.VISIBLE : View.GONE);
        uiBox.addView(newsBox, nl);

        // «сейчас играет» — под статусом справа
        nowBox = new LinearLayout(this);
        nowBox.setOrientation(LinearLayout.HORIZONTAL);
        nowBox.setGravity(Gravity.CENTER_VERTICAL);
        nowBox.setPadding(px(10), px(6), px(12), px(6));
        nowBox.setBackground(rounded(0x590A0E1C, 20, Views.a(0x40, Views.CYAN)));
        eq = new Views.EqBars(this);
        nowView = text(11, TEXT);
        nowView.setSingleLine(true);
        nowView.setEllipsize(TextUtils.TruncateAt.END);
        nowView.setMaxWidth(px(260));
        nowView.setPadding(px(8), 0, 0, 0);
        nowView.setText("♪ Музыка");
        nowBox.addView(eq, new LinearLayout.LayoutParams(px(16), px(14)));
        nowBox.addView(nowView);
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        wl.topMargin = px(46);
        nowBox.setVisibility(feat("music") ? View.VISIBLE : View.GONE);
        uiBox.addView(nowBox, wl);

        buildEditor();

        warpView = new WarpView(this);
        root.addView(warpView, new FrameLayout.LayoutParams(-1, -1));
        introView = new Premium.Intro(this);
        root.addView(introView, new FrameLayout.LayoutParams(-1, -1));

        // всплывающая подсказка
        toastView = text(13, TEXT);
        toastView.setPadding(px(16), px(8), px(16), px(8));
        toastView.setBackground(rounded(0xD9080C1A, 12, Views.a(0x66, Views.CYAN)));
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
        if (premium()) {
            t.setBackground(null);
            t.setLetterSpacing(0.24f);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        } else t.setBackground(rounded(0x590A0E1C, 20, stroke));
        return t;
    }

    private void buildDock() {
        dock.removeAllViews();
        chips.clear();
        chipIds.clear();
        addChip("apps", "Приложения", R.drawable.ic_apps);
        if (feat("music")) addChip("music", "Музыка", R.drawable.ic_music);
        addChip("bg", "Фон", R.drawable.ic_image);
        addChip("look", "Вид", R.drawable.ic_tune);
        addChip("settings", "Настройки ТВ", R.drawable.ic_settings);
        dockI = Math.min(dockI, chips.size() - 1);
        refreshChips();
    }

    private void addChip(String id, String label, int icon) {
        chipIds.add(id);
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
        sheens.clear();
        selBorders.clear();
        refls.clear();
        heroFor = -1;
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

        Premium.Sheen sheen = new Premium.Sheen(this);
        card.addView(sheen, new FrameLayout.LayoutParams(-1, -1));
        sheens.add(sheen);
        View border = new View(this);
        GradientDrawable bd = new GradientDrawable();
        bd.setCornerRadius(px(18));
        bd.setStroke(px(2), 0xE6FFFFFF);
        border.setBackground(bd);
        border.setVisibility(View.INVISIBLE);
        holder.addView(border, new FrameLayout.LayoutParams(-1, -1));
        selBorders.add(border);
        Premium.Reflection refl = new Premium.Reflection(this, card);
        FrameLayout.LayoutParams rfl = new FrameLayout.LayoutParams(w, Math.round(h * 0.45f), Gravity.TOP | Gravity.START);
        rfl.leftMargin = m;
        rfl.topMargin = m + h + px(8);
        refl.setVisibility(premium() && opt("reflect") ? View.VISIBLE : View.GONE);
        box.addView(refl, rfl);
        refls.add(refl);
        return box;
    }

    private void layoutTiles(boolean animate) {
        if (premium()) { layoutTilesPremium(animate); return; }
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

    /** Выбранная плитка крупно у левого края, остальные в ряд справа; нижние края на одной линии — «полу». */
    private void layoutTilesPremium(boolean animate) {
        String st = scrollStyle();
        if (!"spring".equals(st)) { layoutStyle(st, animate); return; }
        for (View t : tiles) {
            t.setPivotX(t.getWidth() / 2f);
            t.setPivotY(t.getHeight() / 2f);
            t.setRotationX(0);
            if (Build.VERSION.SDK_INT >= 31) t.setRenderEffect(null);
        }
        float boxW = px(208) + 2 * px(3), boxH = px(117) + 2 * px(3), gap = px(22);
        float selS = 1.25f * sizeK, othS = 0.8f * sizeK;
        float selW = boxW * selS, othW = boxW * othS;
        float stageW = stage.getWidth() > 0 ? stage.getWidth() : getResources().getDisplayMetrics().widthPixels - px(96);
        for (int i = 0; i < tiles.size(); i++) {
            View t = tiles.get(i);
            int d = i - cur;
            float cx;
            if (d == 0) cx = selW / 2;
            else if (d > 0) cx = selW + gap + (d - 1) * (othW + gap) + othW / 2;
            else cx = d * (othW + gap) - othW / 2;
            float sc = d == 0 ? selS : othS;
            float x = cx - stageW / 2, y = (boxH * selS - boxH * sc) / 2;
            float alpha = d < 0 || cx - othW / 2 > stageW ? 0f : 1f;
            t.setTranslationZ(d == 0 ? 10 : 0);
            t.setRotationY(0);
            if (animate) {
                t.animate().translationX(x).translationY(y).scaleX(sc).scaleY(sc).alpha(alpha)
                        .setDuration(520).setInterpolator(new OvershootInterpolator(1.1f)).start();
            } else {
                t.setTranslationX(x);
                t.setTranslationY(y);
                t.setScaleX(sc);
                t.setScaleY(sc);
                t.setAlpha(alpha);
            }
        }
    }

    private boolean premium() {
        return !"classic".equals(prefs.getString("style", "premium"));
    }

    private boolean opt(String key) {
        return prefs.getBoolean(key, true);
    }

    private int tileColor(String id) {
        Integer c = tileColors.get(id);
        if (c != null) return c;
        int col;
        if (HDMI.equals(id)) col = 0xFF40D660;
        else if (USB.equals(id)) col = 0xFFFFC650;
        else if (ADD.equals(id)) col = Views.CYAN;
        else {
            AppInfo a = app(id);
            col = a == null ? Views.CYAN : Premium.vibrant(a.banner != null ? a.banner : a.icon, Views.CYAN);
        }
        tileColors.put(id, col);
        return col;
    }

    private String kickerOf(String id) {
        if (HDMI.equals(id)) return "Вход HDMI";
        if (USB.equals(id)) return "USB-накопитель";
        if (ADD.equals(id)) return "Избранное";
        String known = KNOWN_KICKERS.get(id);
        if (known != null) return known;
        String low = id.toLowerCase(Locale.ROOT);
        if (low.contains("youtube")) return "Видео";
        if (low.contains("sendfiles")) return "Передача файлов";
        if (low.contains("videocaster") || low.contains("webvideo")) return "Трансляция";
        if (low.contains("lernzeit")) return "Учебная игра";
        try {
            switch (getPackageManager().getApplicationInfo(id, 0).category) {
                case ApplicationInfo.CATEGORY_VIDEO: return "Видео";
                case ApplicationInfo.CATEGORY_AUDIO: return "Музыка";
                case ApplicationInfo.CATEGORY_GAME: return "Игры";
                case ApplicationInfo.CATEGORY_IMAGE: return "Фото";
                case ApplicationInfo.CATEGORY_SOCIAL: return "Общение";
                case ApplicationInfo.CATEGORY_NEWS: return "Новости";
                case ApplicationInfo.CATEGORY_PRODUCTIVITY: return "Инструменты";
                default: return "Приложение";
            }
        } catch (Exception e) {
            return "Приложение";
        }
    }

    private static final Map<String, String> KNOWN_KICKERS = new HashMap<>();
    static {
        KNOWN_KICKERS.put("com.google.android.youtube.tv", "Видео");
        KNOWN_KICKERS.put("com.instantbits.cast.webvideo", "Трансляция");
    }

    private String subOf(String id) {
        if (HDMI.equals(id)) {
            TvInputInfo t = hdmiTarget();
            if (t == null) return "Выбери вход: Вид → Плитка HDMI";
            return inputConnected(t) ? "Приставка подключена" : "Нет сигнала на входе";
        }
        if (USB.equals(id)) return usbMounted ? "Флешка вставлена · фильмы и фото" : "Вставь флешку";
        if (ADD.equals(id)) return "Добавить приложение на главный экран";
        long last = prefs.getLong("last_" + id, 0);
        if (last == 0) return "Нажми OK, чтобы открыть";
        Locale ru = new Locale("ru");
        java.util.Calendar now = java.util.Calendar.getInstance(), then = java.util.Calendar.getInstance();
        then.setTimeInMillis(last);
        String hm = new SimpleDateFormat("HH:mm", ru).format(new Date(last));
        int dd = now.get(java.util.Calendar.DAY_OF_YEAR) - then.get(java.util.Calendar.DAY_OF_YEAR);
        boolean sameYear = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR);
        if (sameYear && dd == 0) return "Открывалось сегодня в " + hm;
        if (sameYear && dd == 1) return "Открывалось вчера в " + hm;
        return "Открывалось " + new SimpleDateFormat("d MMMM", ru).format(new Date(last));
    }

    private void updateHero() {
        if (!premium() || cur >= tileIds.size()) return;
        String id = tileIds.get(cur);
        int col = tileColor(id);
        boolean first = heroFor < 0;
        boolean changed = heroFor != cur;
        heroFor = cur;
        if (changed && !first) {
            heroTitle.animate().cancel();
            heroTitle.animate().alpha(0f).translationY(px(8)).setDuration(130).withEndAction(() -> {
                heroKicker.setText(kickerOf(id));
                heroKicker.setTextColor(col);
                heroTitle.setText(labelOf(id));
                heroSub.setText(subOf(id));
                heroTitle.animate().alpha(1f).translationY(0).setDuration(450).setInterpolator(new OvershootInterpolator(1.4f)).start();
                heroSub.setAlpha(0f);
                heroSub.animate().alpha(1f).setStartDelay(60).setDuration(300).start();
            }).start();
            if (cur < sheens.size()) sheens.get(cur).run();
        } else {
            heroKicker.setText(kickerOf(id));
            heroKicker.setTextColor(col);
            heroTitle.setText(labelOf(id));
            heroSub.setText(subOf(id));
        }
        if (changed) updateAmbient(col);
    }

    private void updateAmbient(int col) {
        int target = premium() && opt("ambient") ? col : 0;
        if (ambientAnim != null) ambientAnim.cancel();
        int from = ambientColor;
        ambientAnim = ValueAnimator.ofObject(new ArgbEvaluator(), from, target);
        ambientAnim.setDuration(1100);
        ambientAnim.addUpdateListener(a -> {
            ambientColor = (int) a.getAnimatedValue();
            int c = ambientColor;
            float k = Color.alpha(c) / 255f;
            ambientG.setColors(new int[]{Views.a(Math.round(0x52 * k), c), Views.a(Math.round(0x18 * k), c), 0});
        });
        ambientAnim.start();
    }

    /** Меню появляется, только когда до него доходишь. */
    private void updateDock() {
        boolean hide = premium() && opt("dockHide") && !inDock && !editing && panelKind == null;
        if (hide == dockHidden && dock.getTag() != null) return;
        dock.setTag(Boolean.TRUE);
        dockHidden = hide;
        if (!hide && dockGlass != null) dockGlass.setSnapshot(snap());
        dock.animate().cancel();
        dock.animate().alpha(hide ? 0f : 1f).translationY(hide ? px(24) : 0).setDuration(hide ? 250 : 450)
                .setInterpolator(new OvershootInterpolator(1.2f))
                .setUpdateListener(dockGlass != null ? a -> dock.invalidate() : null).start();
        dockHint.animate().alpha(hide && premium() && opt("dockHide") ? 1f : 0f).setDuration(300).start();
    }

    private android.graphics.Bitmap snap() {
        android.graphics.Bitmap vf = null;
        if (video.getVisibility() == View.VISIBLE && video.isAvailable()) {
            try { vf = video.getBitmap(Math.max(1, video.getWidth() / 10), Math.max(1, video.getHeight() / 10)); } catch (Exception ignored) {}
        }
        return Premium.snapshot(root, video, vf);
    }

    private void refreshFocus() {
        boolean prem = premium();
        for (int i = 0; i < rings.size(); i++) {
            rings.get(i).setVisibility(!prem && i == cur && !inDock && panelKind == null ? View.VISIBLE : View.INVISIBLE);
        }
        for (int i = 0; i < selBorders.size(); i++) {
            selBorders.get(i).setVisibility(prem && i == cur && !inDock && panelKind == null ? View.VISIBLE : View.INVISIBLE);
        }
        updateHero();
        updateDock();
        refreshChips();
        focusName.setText(cur < tileIds.size() ? labelOf(tileIds.get(cur)) : "");
    }

    private void refreshChips() {
        for (int i = 0; i < chips.size(); i++) {
            boolean on = inDock && i == dockI && panelKind == null;
            TextView c = chips.get(i);
            c.setBackground(on ? rounded(Views.a(0x1F, Views.CYAN), 13, Views.a(0x80, Views.CYAN)) : null);
            c.setTextColor(on ? 0xFFFFFFFF : 0xFFB9CBE6);
        }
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
        if (ok && feat("quick") && !inDock && panelKind == null) {
            // короткое нажатие открывает плитку при отпускании, удержание — быстрое меню
            if (e.getAction() == KeyEvent.ACTION_DOWN) {
                if (e.getRepeatCount() == 0) okPending = true;
                else if (okPending) { okPending = false; openQuick(); }
            } else if (e.getAction() == KeyEvent.ACTION_UP && okPending) {
                okPending = false;
                onKey(k, true, false);
            }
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
        String id = chipIds.get(i);
        if ("settings".equals(id)) start(new Intent(Settings.ACTION_SETTINGS), "Настройки не открылись");
        else openPanel(id);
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
        if (!id.startsWith("#")) prefs.edit().putLong("last_" + id, System.currentTimeMillis()).apply();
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
            if (panelGlass != null) panelGlass.setSnapshot(snap());
            panel.setVisibility(View.VISIBLE);
            panel.setTranslationX(px(380));
            panel.animate().translationX(0).setDuration(premium() ? 480 : 220)
                    .setInterpolator(premium() ? new OvershootInterpolator(0.9f) : new DecelerateInterpolator(2f))
                    .setUpdateListener(panelGlass != null ? a -> panel.invalidate() : null).start();
        }
        refreshFocus();
    }

    private void closePanel() {
        panelKind = null;
        panel.animate().translationX(px(380)).setDuration(180).setInterpolator(new DecelerateInterpolator(2f))
                .setUpdateListener(panelGlass != null ? a -> panel.invalidate() : null)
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
            case "feat": buildFeatPanel(); break;
            case "quick": buildQuickPanel(); break;
            case "music": buildMusicPanel(); break;
            case "logo": buildLogoPanel(); break;
            case "themes": buildThemesPanel(); break;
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
            items.get(i).row.setBackground(on ? rounded(Views.a(0x1A, Views.CYAN), 12, Views.a(0x8C, Views.CYAN)) : rounded(0x09FFFFFF, 12, 0));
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
            case "theme":
                return themeDef != null ? k : "aurora";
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
        item("Функции", "новости, музыка, пульт…", () -> openPanel("feat"));
        group("// Оформление");
        item("Тема", themeName(), () -> openPanel("themes"));
        if (themeDef != null) toggle("Живой фон темы", "themeFx", this::applyBackground);
        item("Стиль экрана", premium() ? "Премиум" : "Классика", () -> {
            prefs.edit().putString("style", premium() ? "classic" : "premium").apply();
            recreate();
        });
        if (premium()) {
            toggle("Цвет от приложения", "ambient", () -> { heroFor = -1; ambientColor = 0; refreshFocus(); });
            toggle("Матовое стекло", "glass", this::recreate);
            toggle("Отражение плиток", "reflect", () -> {
                for (View v : refls) v.setVisibility(opt("reflect") ? View.VISIBLE : View.GONE);
            });
            toggle("Меню прячется само", "dockHide", this::refreshFocus);
            int sc = scrollIndex();
            item("Прокрутка плиток", SCROLL_NAMES[sc], () -> {
                prefs.edit().putString("scroll", SCROLLS[(sc + 1) % SCROLLS.length]).apply();
                layoutTiles(true);
                rebuildPanel(panelI);
            });
        }
        group("// Эффекты");
        toggle("Гиперпрыжок при запуске", "warp", null);
        toggle("Звёзды следуют за пультом", "steer", null);
        toggle("Звуки интерфейса", "sound", () -> sfx.enabled = prefs.getBoolean("sound", true));
        item("Вид заставки", prefs.getBoolean("saverArt", true) ? "Арт-режим" : "Часы по центру", () -> {
            prefs.edit().putBoolean("saverArt", !prefs.getBoolean("saverArt", true)).apply();
            rebuildPanel(panelI);
        });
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
        if (code == REQ_FILES && "music".equals(panelKind)) { musicScan = null; rebuildPanel(panelI); }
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
        themeFx.setRunning(false);
        if (bgAnim != null) { bgAnim.cancel(); bgAnim = null; }
        bgMoves = false;
        bgImage.setColorFilter(null);
        bgImage.animate().cancel();
        bgImage.setScaleX(1f);
        bgImage.setScaleY(1f);
        bgImage.setTranslationX(0);
        bgImage.setTranslationY(0);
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
        themeFx.setFx(null);
        switch (kind) {
            case "theme":
                bgImage.setImageResource(themeDef.bg);
                if (opt("themeFx")) {
                    themeFx.setFx(themeDef.fx);
                    themeFx.setRunning(started);
                    startBgAnim(themeDef.fx);
                }
                break;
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
                if ("bg".equals(panelKind) || "logo".equals(panelKind)) rebuildPanel(panelI);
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
        dateView.setText(new SimpleDateFormat(premium() ? "EEEE  ·  d MMMM" : "EEEE, d MMMM", ru).format(now));
        if (artTime != null) {
            artTime.setText(timeView.getText());
            String dd = new SimpleDateFormat("EEEE, d MMMM", ru).format(now);
            artDate.setText(dd.isEmpty() ? dd : Character.toUpperCase(dd.charAt(0)) + dd.substring(1));
        }
    }

    // ---------- функции ----------

    private boolean feat(String k) {
        return prefs.getBoolean("f_" + k, false);
    }

    private void setFeat(String k, boolean on) {
        prefs.edit().putBoolean("f_" + k, on).apply();
    }

    private void setupFeatures() {
        music = new Music(new Music.Listener() {
            @Override public void onTrack(String title, boolean playing) {
                ui.post(() -> {
                    nowView.setText(title == null ? "♪ Музыка" : (playing ? "♪ " : "❚❚ ") + title);
                    ui.removeCallbacks(eqRun);
                    if (playing) ui.post(eqRun); else eq.setLevel(0f);
                    if ("music".equals(panelKind)) rebuildPanel(panelI);
                });
            }

            @Override public void onLevel(float level) {
                ui.post(() -> {
                    lastLevelAt = SystemClock.uptimeMillis();
                    eq.setLevel(level);
                    space.pulse(level);
                });
            }
        });
        if (feat("remote")) startRemote();

        // включение ТВ
        IntentFilter scr = new IntentFilter(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenReceiver, scr);
        if (feat("intro") && SystemClock.elapsedRealtime() < 3 * 60_000) screenOnAt = SystemClock.elapsedRealtime(); // только что загрузился

        // вход HDMI: следим, когда Xbox появляется на входе
        TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
        if (tim != null) {
            for (TvInputInfo in : hdmiInputs()) inputStates.put(in.getId(), tim.getInputState(in.getId()));
            inputCb = new TvInputManager.TvInputCallback() {
                @Override
                public void onInputStateChanged(String id, int state) {
                    Integer was = inputStates.put(id, state);
                    if (!feat("xbox") || state != TvInputManager.INPUT_STATE_CONNECTED) return;
                    if (was != null && was == TvInputManager.INPUT_STATE_CONNECTED) return;
                    String target = prefs.getString("hdmi", null);
                    if (target != null && target.equals(id)) autoSwitch(id);
                }
            };
            try { tim.registerCallback(inputCb, ui); } catch (Exception ignored) {}
        }
    }

    private void autoSwitch(String inputId) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(inputId));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception ignored) {
            // система не дала переключить из фона
        }
    }

    private void buildFeatPanel() {
        panelTitle.setText("Функции");
        panelSub.setText("По умолчанию всё выключено. Новые элементы двигаются в редакторе экрана");

        group("// Xbox");
        String target = prefs.getString("hdmi", null);
        item("Автопереключение на Xbox", onOff("xbox"), () -> {
            setFeat("xbox", !feat("xbox"));
            if (feat("xbox") && prefs.getString("hdmi", null) == null) toast("Выбери вход Xbox в «Плитка HDMI»");
            rebuildPanel(panelI);
        });
        if (feat("xbox")) item("Вход", target == null ? "не выбран" : hdmiLabel(), () -> openPanel("hdmi"));

        group("// Телефон вместо пульта");
        item("Телефон вместо пульта", onOff("remote"), () -> {
            setFeat("remote", !feat("remote"));
            if (feat("remote")) startRemote(); else if (remote != null) { remote.stop(); remote = null; }
            rebuildPanel(panelI);
        });
        if (feat("remote")) {
            String ip = PhoneRemote.localIp();
            item(ip == null ? "Нет сети" : "http://" + ip + ":" + PhoneRemote.PORT, "код " + remoteCode(), null);
        }

        group("// Экран");
        item("Быстрое меню (удержать OK)", onOff("quick"), () -> { setFeat("quick", !feat("quick")); rebuildPanel(panelI); });
        item("Новости «Байройт 24»", onOff("news"), () -> {
            setFeat("news", !feat("news"));
            newsBox.setVisibility(feat("news") ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams dw = (FrameLayout.LayoutParams) dockWrap.getLayoutParams();
            dw.bottomMargin = premium() && feat("news") ? px(34) : 0;
            dockWrap.setLayoutParams(dw);
            if (feat("news")) { loadNews(true); ui.removeCallbacks(newsRun); ui.postDelayed(newsRun, 30 * 60_000); }
            else ui.removeCallbacks(newsRun);
            lay.applyAll(false);
            rebuildPanel(panelI);
        });
        item("Музыкальный режим", onOff("music"), () -> {
            setFeat("music", !feat("music"));
            boolean on = feat("music");
            nowBox.setVisibility(on ? View.VISIBLE : View.GONE);
            if (!on && music != null) music.stop();
            if (on && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO); // для пульсации фона в такт
            buildDock();
            lay.applyAll(false);
            rebuildPanel(panelI);
            if (on) toast("В меню снизу появилась кнопка «Музыка»");
        });
        item("Тема оформления", themeName(), () -> openPanel("themes"));
        item("Анимированное включение", onOff("intro"), () -> { setFeat("intro", !feat("intro")); rebuildPanel(panelI); });
        if (feat("intro")) {
            item("Логотип", new File(getFilesDir(), "logo.png").exists() ? "своя картинка" : "кольцо света", () -> openPanel("logo"));
            item("Показать сейчас", "", () -> { closePanel(); playIntro(); });
        }
    }

    private String onOff(String k) {
        return feat(k) ? "вкл" : "выкл";
    }

    private int themeIndex() {
        String t = prefs.getString("theme", "neon");
        for (int i = 0; i < Views.THEMES.length; i++) if (Views.THEMES[i].equals(t)) return i;
        return 0;
    }

    // --- анимированное включение

    private void playIntro() {
        screenOnAt = 0;
        if (editing || saver) return;
        if (panelKind != null) closePanel();
        uiBox.animate().cancel();
        uiBox.setAlpha(0f);
        sfx.ok();
        introView.play(loadLogo(), () -> uiBox.animate().alpha(1f).setDuration(800).start(), null);
    }

    private void buildLogoPanel() {
        panelTitle.setText("Логотип");
        panelSub.setText("Что показывать при включении ТВ. Свою картинку пришли через Send Files");
        File logo = new File(getFilesDir(), "logo.png");
        item("Кольцо света", logo.exists() ? "" : "✓", () -> { logo.delete(); rebuildPanel(panelI); toast("Логотип: кольцо света"); });
        group("// Твои картинки");
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            item("Разрешить доступ к файлам", "нужно один раз", () ->
                    requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_FILES));
            return;
        }
        if (media == null) { item("Ищу картинки…", "", null); scanMedia(); return; }
        boolean any = false;
        for (File f : media) {
            if (isVideo(f.getName())) continue;
            any = true;
            item(f.getName(), where(f), () -> pickLogo(f));
        }
        if (!any) item("Картинок не найдено", "пришли PNG через Send Files", null);
    }

    /** Уменьшает картинку до размера логотипа и хранит у себя. */
    private void pickLogo(File src) {
        toast("Сохраняю логотип…");
        worker.execute(() -> {
            boolean ok = false;
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(src.getAbsolutePath(), o);
                o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 1024);
                o.inJustDecodeBounds = false;
                Bitmap b = BitmapFactory.decodeFile(src.getAbsolutePath(), o);
                if (b != null) {
                    float k = Math.min(px(320) / (float) b.getWidth(), px(180) / (float) b.getHeight());
                    Bitmap s = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
                    try (OutputStream out = new FileOutputStream(new File(getFilesDir(), "logo.png"))) {
                        ok = s.compress(Bitmap.CompressFormat.PNG, 100, out);
                    }
                }
            } catch (Exception ignored) {}
            final boolean done = ok;
            ui.post(() -> {
                toast(done ? "Логотип сохранён" : "Не удалось открыть картинку");
                if ("logo".equals(panelKind)) rebuildPanel(panelI);
            });
        });
    }

    private Bitmap loadLogo() {
        File f = new File(getFilesDir(), "logo.png");
        return f.exists() ? BitmapFactory.decodeFile(f.getAbsolutePath()) : null;
    }

    // --- быстрое меню

    private void openQuick() {
        if (cur >= tileIds.size()) return;
        if (ADD.equals(tileIds.get(cur))) { openPanel("apps"); return; }
        sfx.ok();
        openPanel("quick");
    }

    private void buildQuickPanel() {
        String id = cur < tileIds.size() ? tileIds.get(cur) : null;
        if (id == null) return;
        panelTitle.setText(labelOf(id));
        panelSub.setText("Быстрое меню плитки");
        item("Открыть", "", () -> { closePanel(); open(id); });
        item("Сдвинуть влево", "◀", () -> moveFav(id, -1));
        item("Сдвинуть вправо", "▶", () -> moveFav(id, 1));
        item("Убрать с главного экрана", "", () -> {
            List<String> f = favs();
            f.remove(id);
            saveFavs(f);
            renderTiles();
            closePanel();
            toast("Убрано. Вернуть: Приложения");
        });
        if (!id.startsWith("#")) {
            item("О приложении", "настройки Android", () -> {
                closePanel();
                start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + id)), "Не открылось");
            });
        }
    }

    private void moveFav(String id, int dir) {
        List<String> f = favs();
        int i = f.indexOf(id), j = i + dir;
        if (i < 0 || j < 0 || j >= f.size()) { sfx.back(); return; }
        Collections.swap(f, i, j);
        saveFavs(f);
        renderTiles();
        cur = Math.max(0, tileIds.indexOf(id));
        layoutTiles(true);
        refreshFocus();
        rebuildPanel(panelI);
    }

    // --- новости «Байройт 24» (открытая веб-версия канала)

    private void loadNews(boolean force) {
        if (!feat("news")) return;
        long age = System.currentTimeMillis() - prefs.getLong("newsTime", 0);
        if (!force && age < 30 * 60_000 && prefs.contains("newsText")) return;
        try {
            worker.execute(() -> {
                HttpURLConnection h = null;
                try {
                    h = (HttpURLConnection) new URL("https://t.me/s/Bayreuth24").openConnection();
                    h.setConnectTimeout(8000);
                    h.setReadTimeout(10000);
                    h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12) TvLauncher");
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), "UTF-8"))) {
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line).append('\n');
                    }
                    List<String> heads = parseNews(sb.toString());
                    if (heads.isEmpty()) return;
                    String text = TextUtils.join("        ◆        ", heads);
                    prefs.edit().putString("newsText", text).putLong("newsTime", System.currentTimeMillis()).apply();
                    ui.post(() -> {
                        newsView.setText(text);
                        newsView.setSelected(true);
                    });
                } catch (Exception ignored) {
                    // нет сети — остаются прошлые заголовки
                } finally {
                    if (h != null) h.disconnect();
                }
            });
        } catch (Exception ignored) {}
    }

    /** Первая строка каждого поста — заголовок. Свежие сначала, не больше шести. */
    static List<String> parseNews(String html) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("class=\"tgme_widget_message_text[^\"]*\"[^>]*>(.*?)</div>", Pattern.DOTALL).matcher(html);
        while (m.find()) {
            String body = m.group(1);
            int br = body.indexOf("<br");
            String first = br >= 0 ? body.substring(0, br) : body;
            String t = Html.fromHtml(first, Html.FROM_HTML_MODE_LEGACY).toString().replaceAll("\\s+", " ").trim();
            if (t.length() > 140) t = t.substring(0, 137) + "…";
            if (!t.isEmpty()) out.add(t);
        }
        Collections.reverse(out);
        return out.size() > 6 ? new ArrayList<>(out.subList(0, 6)) : out;
    }

    // --- музыка

    private void buildMusicPanel() {
        panelTitle.setText("Музыка");
        panelSub.setText("Файлы с флешки и из «Загрузок». Играет, пока открыт главный экран");
        String now = music.current();
        if (now != null) item(now, music.playing ? "играет" : "пауза", null);
        item(music.playing ? "Пауза" : "Играть", "", () -> { musicAction("toggle"); });
        item("Следующий трек", "⏭", () -> musicAction("next"));
        item("Предыдущий трек", "⏮", () -> musicAction("prev"));
        group("// Треки");
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            item("Разрешить доступ к файлам", "нужно один раз", () ->
                    requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_FILES));
            return;
        }
        if (musicScan == null) {
            item("Ищу музыку…", "", null);
            scanMusic(null);
            return;
        }
        if (musicScan.isEmpty()) {
            item("Музыки не найдено", "пришли mp3 через Send Files", null);
            return;
        }
        for (int i = 0; i < musicScan.size(); i++) {
            final int n = i;
            File f = musicScan.get(i);
            item(Music.title(f), i == music.index && music.playing ? "♪" : where(f), () -> {
                syncTracks();
                music.play(n);
            });
        }
    }

    private void scanMusic(Runnable then) {
        try {
            worker.execute(() -> {
                List<File> roots = new ArrayList<>(usbRoots());
                roots.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS));
                roots.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC));
                List<File> found = Music.scan(roots);
                ui.post(() -> {
                    musicScan = found;
                    if ("music".equals(panelKind)) rebuildPanel(panelI);
                    if (then != null) then.run();
                });
            });
        } catch (Exception ignored) {}
    }

    private void syncTracks() {
        if (musicScan != null && music.tracks.size() != musicScan.size()) {
            music.tracks.clear();
            music.tracks.addAll(musicScan);
        }
    }

    /** Общая точка для кнопок на ТВ и на телефоне. */
    private String musicAction(String a) {
        if (!feat("music")) return "Музыкальный режим выключен";
        if (!started) return "Музыка играет только на главном экране";
        if (musicScan == null) {
            scanMusic(() -> { if (musicScan != null && !musicScan.isEmpty()) musicAction(a); else toast("Музыки не найдено"); });
            return "Ищу музыку…";
        }
        if (musicScan.isEmpty()) return "Музыки не найдено";
        syncTracks();
        if ("next".equals(a)) music.next();
        else if ("prev".equals(a)) music.prev();
        else music.toggle();
        return null;
    }

    // --- телефон вместо пульта

    private String remoteCode() {
        String c = prefs.getString("remoteCode", null);
        if (c == null) {
            c = String.format(Locale.ROOT, "%04d", new Random().nextInt(10000));
            prefs.edit().putString("remoteCode", c).apply();
        }
        return c;
    }

    private void startRemote() {
        if (remote != null) return;
        String page;
        try (InputStream in = getAssets().open("remote.html")) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            page = b.toString("UTF-8");
        } catch (Exception e) {
            return;
        }
        remote = new PhoneRemote(this::remoteCommand, page, remoteCode());
        remote.start();
    }

    private String remoteCommand(String cmd, Map<String, String> q) {
        switch (cmd) {
            case "state": {
                StringBuilder b = new StringBuilder("{\"ok\":true,\"home\":").append(started).append(",\"tiles\":[");
                for (int i = 0; i < tileIds.size(); i++) {
                    String id = tileIds.get(i);
                    if (ADD.equals(id)) continue;
                    if (b.charAt(b.length() - 1) != '[') b.append(',');
                    b.append("{\"id\":").append(PhoneRemote.json(id)).append(",\"name\":").append(PhoneRemote.json(labelOf(id))).append('}');
                }
                b.append("],\"music\":{\"on\":").append(feat("music"))
                        .append(",\"title\":").append(PhoneRemote.json(music.current()))
                        .append(",\"playing\":").append(music.playing).append("}}");
                return b.toString();
            }
            case "key": {
                String k = q.get("k");
                if ("home".equals(k)) {
                    if (started) onNewIntent(getIntent());
                    else start(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), "Не получилось");
                    return ok(null);
                }
                if (!started) return ok("Стрелки работают на главном экране. Нажми «Домой»");
                int code;
                switch (k == null ? "" : k) {
                    case "left": code = KeyEvent.KEYCODE_DPAD_LEFT; break;
                    case "right": code = KeyEvent.KEYCODE_DPAD_RIGHT; break;
                    case "up": code = KeyEvent.KEYCODE_DPAD_UP; break;
                    case "down": code = KeyEvent.KEYCODE_DPAD_DOWN; break;
                    case "ok": code = KeyEvent.KEYCODE_DPAD_CENTER; break;
                    case "back": code = KeyEvent.KEYCODE_BACK; break;
                    default: return ok("Неизвестная кнопка");
                }
                dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
                dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
                return ok(null);
            }
            case "open": {
                String id = q.get("id");
                if (id == null || !tileIds.contains(id)) return ok("Нет такой плитки");
                if (started && !editing && panelKind == null) open(id);
                else doOpen(id);
                return ok(null);
            }
            case "yt": {
                String text = q.get("q");
                if (text == null || text.trim().isEmpty()) return ok("Пустой запрос");
                Intent i = new Intent(Intent.ACTION_SEARCH).setPackage(YT).putExtra(SearchManager.QUERY, text);
                if (!quietStart(i)) quietStart(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(text))).setPackage(YT));
                return ok("Ищу на YouTube…");
            }
            case "link": {
                String u = q.get("u");
                if (u == null || !(u.startsWith("http://") || u.startsWith("https://"))) return ok("Нужна ссылка, начинающаяся с https://");
                Uri uri = Uri.parse(u);
                String host = uri.getHost() == null ? "" : uri.getHost();
                boolean yt = host.endsWith("youtube.com") || host.endsWith("youtu.be");
                Intent i = new Intent(Intent.ACTION_VIEW, uri);
                if (yt) i.setPackage(YT);
                return ok(quietStart(i) ? "Открываю на ТВ" : "На ТВ нет приложения для этой ссылки");
            }
            case "music": {
                String msg = musicAction(q.get("a") == null ? "toggle" : q.get("a"));
                return ok(msg);
            }
            default:
                return ok("Неизвестная команда");
        }
    }

    private static final String YT = "com.google.android.youtube.tv";

    private boolean quietStart(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String ok(String msg) {
        return msg == null ? "{\"ok\":true}" : "{\"ok\":true,\"msg\":" + PhoneRemote.json(msg) + "}";
    }


    // ---------- редактор экрана ----------

    private void buildEditor() {
        lay = new ScreenLayout(prefs, dp);
        ScreenLayout.El clock = lay.add("clock", "Часы", true, clockBox);
        if (!prefs.contains("lay_clock") && !prefs.getBoolean("clock", true)) clock.v = false; // настройка из прошлых версий
        lay.add("weather", "Погода", true, weatherPill);
        lay.add("status", "Сеть и флешка", true, usbPill, netPill);
        lay.add("news", "Новости", true, newsBox);
        lay.add("music", "Сейчас играет", true, nowBox);
        lay.add("hero", "Название приложения", true, heroBox);
        lay.add("tiles", "Плитки", false, focusName, stage);
        lay.add("dock", "Меню", false, dockWrap);

        guideX = new View(this);
        guideX.setBackgroundColor(Views.a(0x59, Views.PINK));
        guideX.setVisibility(View.GONE);
        root.addView(guideX, new FrameLayout.LayoutParams(px(1), -1, Gravity.CENTER_HORIZONTAL));
        guideY = new View(this);
        guideY.setBackgroundColor(Views.a(0x59, Views.PINK));
        guideY.setVisibility(View.GONE);
        root.addView(guideY, new FrameLayout.LayoutParams(-1, px(1), Gravity.CENTER_VERTICAL));

        editFrame = new View(this);
        GradientDrawable fr = new GradientDrawable();
        fr.setCornerRadius(px(10));
        fr.setStroke(px(2), Views.CYAN);
        fr.setColor(Views.a(0x14, Views.CYAN));
        editFrame.setBackground(fr);
        editFrame.setVisibility(View.GONE);
        uiBox.addView(editFrame, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.START));

        editBar = text(13, TEXT);
        editBar.setPadding(px(16), px(9), px(16), px(9));
        editBar.setBackground(rounded(0xEB060A16, 14, Views.a(0x99, Views.CYAN)));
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

    // ---------- темы ----------

    private Typeface clockFace() {
        return themeDef != null && themeDef.condensed
                ? Typeface.create("sans-serif-condensed", Typeface.BOLD)
                : Typeface.create("sans-serif-thin", Typeface.NORMAL);
    }

    /** Медленное движение самой картинки: плывёт, дышит или пульсирует светом. */
    private void startBgAnim(String fx) {
        if (fx == null) return;
        if ("drift".equals(fx) || "breathe".equals(fx)) {
            boolean drift = "drift".equals(fx);
            bgMoves = true;
            bgAnim = ValueAnimator.ofFloat(0f, 1f);
            bgAnim.setDuration(drift ? 22_000 : 26_000);
            bgAnim.setRepeatMode(ValueAnimator.REVERSE);
            bgAnim.setRepeatCount(ValueAnimator.INFINITE);
            bgAnim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            bgAnim.addUpdateListener(a -> {
                float k = (float) a.getAnimatedValue(), w = bgImage.getWidth(), h = bgImage.getHeight();
                float sc = drift ? 1.05f + 0.04f * k : 1f + 0.07f * k;
                bgImage.setScaleX(sc);
                bgImage.setScaleY(sc);
                bgImage.setTranslationX(-(drift ? 0.03f : 0.015f) * w * k);
                bgImage.setTranslationY((drift ? 0.015f : -0.01f) * h * k);
            });
            bgAnim.start();
        } else if ("embers".equals(fx) || "pulsedust".equals(fx)) {
            boolean magma = "embers".equals(fx);
            float lo = magma ? 0.8f : 0.9f, hi = magma ? 1.25f : 1.18f;
            ColorMatrix cm = new ColorMatrix();
            bgAnim = ValueAnimator.ofFloat(lo, hi);
            bgAnim.setDuration(magma ? 5000 : 4000);
            bgAnim.setRepeatMode(ValueAnimator.REVERSE);
            bgAnim.setRepeatCount(ValueAnimator.INFINITE);
            bgAnim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
            bgAnim.addUpdateListener(a -> {
                float b = (float) a.getAnimatedValue();
                cm.setScale(b, b, b, 1f);
                bgImage.setColorFilter(new ColorMatrixColorFilter(cm));
            });
            bgAnim.start();
        }
    }

    private String themeName() {
        return themeDef != null ? themeDef.name : "Космос";
    }

    private void buildThemesPanel() {
        panelTitle.setText("Темы");
        panelSub.setText("Фон, цвета и шрифт часов. Живое движение фона — в «Вид → Оформление»");
        String cur = prefs.getString("theme", "neon");
        for (Themes.Def d : Themes.ALL) {
            item(d.name, d.id.equals(cur) && "theme".equals(prefs.getString("bg", "")) ? "✓" : "", () -> {
                prefs.edit().putString("theme", d.id).putString("bg", "theme").apply();
                recreate(); // экран перестраивается в цветах темы
            });
        }
        group("// Прежний вид");
        item("Космос", themeDef == null ? "✓" : "фоны из меню «Фон»", () -> {
            prefs.edit().putString("theme", "neon").putString("bg", "aurora").apply();
            recreate();
        });
    }

    // ---------- арт-режим: остаются фон, крупные часы и погода ----------

    private void enterArt() {
        saver = true;
        artOn = true;
        updateClock();
        for (View v : new View[]{stage, dockWrap, focusName, heroBox, statusBox, clockBox, newsBox, nowBox})
            v.animate().alpha(0f).setDuration(1000).start();
        ambient.animate().alpha(0f).setDuration(1000).start();
        artBox.setVisibility(View.VISIBLE);
        artBox.setAlpha(0f);
        artBox.setTranslationY(px(16));
        artBox.animate().alpha(1f).translationY(0).setStartDelay(300).setDuration(1200)
                .setInterpolator(new DecelerateInterpolator(2f)).start();
        if (!bgMoves) { // медленное «дыхание» фона
            bgImage.animate().scaleX(1.07f).scaleY(1.07f).translationX(-0.015f * bgImage.getWidth())
                    .translationY(-0.01f * bgImage.getHeight()).setDuration(40_000)
                    .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).start();
        }
    }

    private void exitArt(boolean animate) {
        artOn = false;
        long d = animate ? 450 : 0;
        artBox.animate().cancel();
        if (d == 0) artBox.setVisibility(View.GONE);
        else artBox.animate().alpha(0f).setStartDelay(0).setDuration(d).withEndAction(() -> { if (!artOn) artBox.setVisibility(View.GONE); }).start();
        ambient.animate().alpha(1f).setDuration(Math.max(1, d)).start();
        for (View v : new View[]{newsBox, nowBox}) {
            v.animate().cancel();
            if (d == 0) v.setAlpha(lay.alphaOf(v)); else v.animate().alpha(lay.alphaOf(v)).setDuration(d).start();
        }
        if (!bgMoves) {
            bgImage.animate().cancel();
            bgImage.animate().scaleX(1f).scaleY(1f).translationX(0).translationY(0).setDuration(Math.max(1, d * 2)).start();
        }
    }

    // ---------- стили прокрутки ----------

    private String scrollStyle() {
        String s = prefs.getString("scroll", "spring");
        for (String x : SCROLLS) if (x.equals(s)) return s;
        return "spring";
    }

    private int scrollIndex() {
        String s = scrollStyle();
        for (int i = 0; i < SCROLLS.length; i++) if (SCROLLS[i].equals(s)) return i;
        return 0;
    }

    /**
     * Плитки в координатах экрана 960×540 (как в превью): x — центр плитки, y — сдвиг вниз,
     * ry/rx — поворот, s — масштаб, op — прозрачность, zi — кто сверху, blur — размытие.
     */
    private void layoutStyle(String st, boolean animate) {
        float base = 0.93f * sizeK; // плитка 214 dp против 200 в превью
        for (int i = 0; i < tiles.size(); i++) {
            View t = tiles.get(i);
            int d = i - cur, a = Math.abs(d), sg = Integer.signum(d);
            boolean sel = d == 0;
            float x, y = 0, ry = 0, rx = 0, s = 1, op = 1, zi = 20 - a, blur = 0;
            switch (st) {
                case "cover":
                    x = 480 + d * 105 + sg * 115; ry = -sg * 58; op = a > 4 ? 0 : 1;
                    zi = sel ? 30 : 20 - a;
                    break;
                case "wheel": {
                    double th = Math.toRadians(d * 26);
                    x = 480 + (float) (620 * Math.sin(th)); ry = d * 26; s = 1 - (float) (1 - Math.cos(th)) * 0.9f;
                    op = a > 3 ? 0 : 1 - a * 0.12f;
                    break;
                }
                case "deck":
                    if (d < 0) { x = 120; y = -10; ry = -25; s = 0.9f; op = 0; }
                    else { x = 300 + d * 44; y = -d * 16; s = 1.15f - d * 0.05f; op = d > 4 ? 0 : 1 - d * 0.16f; blur = d * 0.6f; }
                    break;
                case "dock": {
                    float acc = 0;
                    if (d > 0) for (int j = cur; j < i; j++) acc += (mag(j) + mag(j + 1)) / 2 * 120;
                    else for (int j = i; j < cur; j++) acc -= (mag(j) + mag(j + 1)) / 2 * 120;
                    x = 480 + acc; s = 0.52f * mag(i); y = -(mag(i) - 1) * 34; op = Math.abs(acc) > 520 ? 0 : 1;
                    break;
                }
                case "orbit": {
                    double an = d * 0.78; float c = (float) Math.cos(an);
                    x = 480 + (float) (460 * Math.sin(an)); y = 50 - 70 * c + 10; s = 0.5f + 0.6f * (c + 1) / 2;
                    op = c < 0 ? 0 : 0.25f + 0.75f * c; zi = Math.round(c * 20) + 20; blur = sel ? 0 : (1 - c) * 3;
                    break;
                }
                case "cinema":
                    x = 480; y = sel ? 30 : 0; s = sel ? 1.55f : (d < 0 ? 2.1f : 1f); op = sel ? 1 : 0; blur = sel ? 0 : 10;
                    break;
                case "tilt":
                    x = 150 + d * 230; y = sel ? -18 : 0; ry = sel ? 0 : -d * 14; rx = sel ? 6 : 0; s = sel ? 1.12f : 0.92f;
                    op = d < 0 || d > 3 ? 0 : 1;
                    break;
                case "flip":
                    if (d < 0) { x = 60 + d * 20; ry = -105; op = 0; zi = 30; }
                    else { x = 150 + d * 230 + (d > 0 ? 40 : 0); s = sel ? 1.15f : 0.9f; op = d > 3 ? 0 : 1; }
                    break;
                default:
                    x = 480;
            }
            float tx = (x - 480) * dp, ty = y * dp, sc = s * base;
            t.setPivotX("flip".equals(st) ? 0 : t.getWidth() / 2f);
            t.setPivotY(t.getHeight() / 2f);
            t.setTranslationZ(zi);
            if (Build.VERSION.SDK_INT >= 31) {
                t.setRenderEffect(blur > 0.3f ? RenderEffect.createBlurEffect(blur * dp, blur * dp, Shader.TileMode.DECAL) : null);
            }
            if (animate) {
                t.animate().translationX(tx).translationY(ty).rotationY(ry).rotationX(rx).scaleX(sc).scaleY(sc).alpha(op)
                        .setDuration(560).setInterpolator(new OvershootInterpolator("cinema".equals(st) || "deck".equals(st) ? 0.6f : 1.0f)).start();
            } else {
                t.setTranslationX(tx);
                t.setTranslationY(ty);
                t.setRotationY(ry);
                t.setRotationX(rx);
                t.setScaleX(sc);
                t.setScaleY(sc);
                t.setAlpha(op);
            }
        }
    }

    /** Увеличение «лупы»: выбранная плитка и соседи плавно крупнее. */
    private float mag(int j) {
        float dd = j - cur;
        return 1f + 0.55f * (float) Math.exp(-dd * dd / 1.4f);
    }

    /** Плитки и меню растворяются, часы выезжают в центр. Фон продолжает жить. */
    private void enterSaver() {
        if (saver || editing || panelKind != null || !started) return;
        if (prefs.getBoolean("saverArt", true)) { enterArt(); return; }
        saver = true;
        for (View v : new View[]{stage, dockWrap, focusName, heroBox, statusBox}) v.animate().alpha(0f).setDuration(800).start();
        clockBox.animate().alpha(1f).setDuration(800).start(); // в заставке часы видны, даже если скрыты на экране
        float dx = (uiBox.getWidth() - uiBox.getPaddingLeft() - uiBox.getPaddingRight() - clockBox.getWidth()) / 2f;
        float dy = (uiBox.getHeight() - uiBox.getPaddingTop() - uiBox.getPaddingBottom()) * 0.42f - clockBox.getHeight() / 2f;
        clockBox.animate().translationX(dx).translationY(dy).scaleX(1.45f).scaleY(1.45f).alpha(1f).setDuration(800).start();
    }

    private void exitSaver(boolean animate) {
        if (artOn) exitArt(animate);
        boolean was = saver;
        saver = false;
        long d = animate ? 400 : 0;
        for (View v : new View[]{stage, dockWrap, focusName, heroBox, statusBox}) {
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
        if (artWeather != null) {
            Drawable ad = getDrawable(icon);
            if (ad != null) {
                ad = ad.mutate();
                ad.setBounds(0, 0, px(18), px(18));
                ad.setTintList(ColorStateList.valueOf(0xD9EEF4FA));
            }
            artWeather.setCompoundDrawables(ad, null, null, null);
            artWeather.setText((t > 0 ? "+" : "") + t + "°");
        }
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
