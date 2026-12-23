package app.aurora.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.Choreographer;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.text.SimpleDateFormat;
import java.util.*;

@android.annotation.SuppressLint(
        "ViewConstructor") // Created in code with the launcher's preferences.
final class Dashboard extends ViewGroup implements Choreographer.FrameCallback {
    private static final int WHITE = Color.WHITE, MUTED = 0xffc7d4e9;
    private static final RectF FULL = new RectF(0, 0, 960, 540);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final int PAGE_SIZE = 6;
    private static final int PITCH = 104;
    private static final int TILE = 80;
    // At peak focus the spring reaches ~1.12: the edge grows by 4.1 dp and lifts 3.4 dp.
    // Keep that animation inside the View even if Android composites it as a separate layer.
    private static final int FOCUS_PAD_X = 5, FOCUS_PAD_Y = 9;
    private final Bitmap digits = BitmapFactory.decodeResource(getResources(), R.drawable.digits);
    private final Rect glyph = new Rect();
    private final RectF target = new RectF();
    private final android.text.TextPaint p =
            new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Map<Integer, Bitmap> icons = new HashMap<>();
    private final LruCache<String, Bitmap> tiles = new LruCache<>(16);
    final ThemeGallery gallery;
    private final Shader contrast =
            new RadialGradient(480, 195, 320, 0xad010309, 0x00010309, Shader.TileMode.CLAMP);
    private float driftFrom, driftTo;
    private long driftStart;
    private final Shader shade =
            new LinearGradient(
                    0,
                    0,
                    0,
                    540,
                    new int[] {
                        0xc9010407,
                        0xa6010407,
                        0x00010407,
                        0x0004070b,
                        0x7004070b,
                        0xdd030508,
                        0xff020406
                    },
                    new float[] {0, .09f, .26f, .49f, .67f, .87f, 1},
                    Shader.TileMode.CLAMP);
    private final SharedPreferences prefs;
    private final List<Catalog.Item> favorites = new ArrayList<>();
    private final List<String> navigation = new ArrayList<>();
    final Map<String, Widget> parts = new LinkedHashMap<>();
    private final Map<String, Piece> elements = new LinkedHashMap<>();
    String selected = "";
    private ScreenEditor editor;
    private int page, lastTile;
    boolean wifi, usb, video;
    Bitmap photo;
    TextureView movie;
    private String clock = "", date = "", track = "", label = "";
    String temperature = "–°", headlines = "";
    int weatherIcon = R.drawable.cloud;
    /** Время старых данных, если свежих нет: «14:20». Пусто — погода свежая. */
    String weatherTime = "";
    int[] dayIcons = new int[0];
    String[] dayRange = new String[0];
    private List<String[]> board = new java.util.ArrayList<>();
    private List<String[]> events = new java.util.ArrayList<>();
    private long focusTime, lastFrame, startTime;
    private boolean running, scheduled, snapshot;
    private boolean arranging, art, keyPressed, night;
    private final Shader artShade =
            new RadialGradient(170, 463, 440, 0xbc020509, 0x00020509, Shader.TileMode.CLAMP);
    private Shader glow;
    private String previous = "";
    private float ux, uy;

    /** Geometry here is always the default geometry in the TV's 960 × 540 dp space. */
    @android.annotation.SuppressLint("ViewConstructor")
    private final class Piece extends View {
        final String id;
        final float top;
        float left, width, height;

        Piece(String id, float x, float y, float w, float h) {
            super(Dashboard.this.getContext());
            this.id = id;
            left = x;
            top = y;
            width = w;
            height = h;
            elements.put(id, this);
            addView(this);
        }

        void position(float x, float w) {
            if (left == x && width == w) return;
            left = x;
            width = w;
            requestLayout();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.translate(getPaddingLeft(), getPaddingTop());
            canvas.scale(ux, uy);
            p.setColor(WHITE);
            drawPart(canvas, this);
            canvas.restore();
        }
    }

    private void group(String id, String label, Piece... pieces) {
        parts.put(id, new Widget(id, label, pieces));
    }

    Dashboard(Context context, SharedPreferences prefs) {
        super(context);
        this.prefs = prefs;
        ux = uy = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setClipChildren(false);
        new Piece("brand", 54, 34, 114, 24);
        new Piece("title", 380, 308, 200, 28);
        new Piece("hint", 357, 491, 246, 19);
        group(
                "clock",
                "Часы",
                new Piece("clock", 336, 131, 288, 90),
                new Piece("date", 340, 235, 280, 22));
        group(
                "network",
                "Флешка, сеть и погода",
                new Piece("storage", 770, 36, 20, 20),
                new Piece("wifi", 802, 36, 20, 20),
                new Piece("weather", 834, 34, 77, 24));
        group("news", "Новости", new Piece("news", 54, 273, 852, 22));
        group("playing", "Сейчас играет", new Piece("playing", 300, 75, 360, 26));
        group("label", "Название приложения", new Piece("label", 390, 449, 180, 24));
        group("forecast", "Прогноз на 3 дня", new Piece("forecast", 690, 84, 216, 80));
        group("countdown", "Обратный отсчёт", new Piece("countdown", 690, 176, 216, 62));
        group("notes", "Заметки", new Piece("notes", 54, 84, 240, 132));
        group("tiles", "Плитки", new Piece("tiles", 180, 358, 600, 80));
        elements.get("label").bringToFront();
        group(
                "menu",
                "Меню",
                new Piece("apps", 844, 30, 32, 32),
                new Piece("settings", 880, 30, 32, 32));
        // «Все приложения» и «Настройки» теперь в панели по ▼ и по долгому ▶❚❚, на экране их нет
        parts.remove("menu");
        elements.get("apps").setVisibility(GONE);
        elements.get("settings").setVisibility(GONE);
        fx = new ThemeFx(context);
        addView(fx, 0, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        time();
        gallery = new ThemeGallery(this, ThemeGallery.effective(prefs, java.util.Calendar.getInstance()));
        updateNight();
        updateFx();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(width, height);
        if (width == 0 || height == 0) return;
        ux = width / 960f;
        uy = height / 540f;
        reserve("tiles", FOCUS_PAD_X, FOCUS_PAD_Y);
        // The text can extend either above/below or to either side of the 32 dp menu button.
        // Android clips an alpha layer to the measured View even with clipChildren disabled.
        reserve("apps", 104, 28);
        reserve("settings", 104, 28);
        fx.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        for (Piece part : elements.values()) {
            if (part.getVisibility() == GONE) continue;
            int w = Math.round(part.width * ux) + part.getPaddingLeft() + part.getPaddingRight();
            int h = Math.round(part.height * uy) + part.getPaddingTop() + part.getPaddingBottom();
            part.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    private void reserve(String id, int width, int height) {
        Piece part = elements.get(id);
        int padX = (int) Math.ceil(width * ux), padY = (int) Math.ceil(height * uy);
        if (part.getPaddingLeft() != padX || part.getPaddingTop() != padY)
            part.setPadding(padX, padY, padX, padY);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        fx.layout(0, 0, right - left, bottom - top); // слой движения на весь экран, под элементами
        for (Piece part : elements.values()) {
            if (part.getVisibility() == GONE) continue;
            int x = Math.round(part.left * ux) - part.getPaddingLeft();
            int y = Math.round(part.top * uy) - part.getPaddingTop();
            part.layout(x, y, x + part.getMeasuredWidth(), y + part.getMeasuredHeight());
        }
        applyLayout();
    }

    private void applyLayout() {
        for (Widget widget : parts.values()) widget.apply(isEditing(), ux, uy);
        alignLabel();
        updateGlow();
        redraw();
    }

    // The title has its own user offsets, relative to the focused tile even on a zoomed page.
    private void alignLabel() {
        Widget row = parts.get("tiles"), caption = parts.get("label");
        if (row.bounds.isEmpty() || !caption.available()) return;
        float relative =
                lastTile % PAGE_SIZE * PITCH
                        + 40
                        + carouselShift()
                        - elements.get("tiles").width * .5f;
        caption.anchorX = row.bounds.centerX() + relative * row.size / 100f - 480;
        float half = 12 * caption.size / 100f;
        float y = row.bounds.bottom + 11 + half;
        if (y + half > 533) y = row.bounds.top - 17 - half;
        caption.anchorY = y - 461;
        caption.apply(isEditing(), ux, uy);
        // Avoid double text when a user places the ticker below the carousel. Never write the
        // temporary correction back to the editor. Restore the original position without news.
        Widget news = parts.get("news");
        if (!caption.hidden && ticker() && RectF.intersects(caption.bounds, news.bounds)) {
            float above = row.bounds.top - Math.max(17, 9 * row.size / 100f) - half;
            float below = row.bounds.bottom + 11 + half;
            float higher = Math.min(above, news.bounds.top - 5 - half);
            float lower = Math.max(below, news.bounds.bottom + 5 + half);
            float next = caption.bounds.centerY() >= row.bounds.centerY() ? higher : lower;
            if (next - half < 7) next = lower;
            if (next + half > 533) next = higher;
            if (next - half >= 7 && next + half <= 533) {
                caption.anchorY = next - 461 - caption.dy;
                caption.apply(false, ux, uy);
            }
        }
    }

    void redraw() {
        for (Piece part : elements.values()) part.invalidate();
        invalidate();
    }

    private void show(String id, boolean present) {
        elements.get(id).setVisibility(present ? VISIBLE : GONE);
    }

    void playing(String track) {
        this.track = track;
        show("playing", !track.isEmpty());
        if (editor != null) editor.update();
        elements.get("playing").invalidate();
        invalidate();
    }

    void newsEnabled(boolean enabled) {
        show("news", enabled);
        if (editor != null) editor.update();
        alignLabel();
        elements.get("news").invalidate();
        invalidate();
    }

    void headlines(String text) {
        headlines = text;
        alignLabel();
        animateFrame();
    }

    void time() {
        Date now = new Date();
        Locale ru = new Locale("ru");
        clock = new SimpleDateFormat("HH:mm", ru).format(now);
        String raw = new SimpleDateFormat("EEEE, d MMMM", ru).format(now);
        date = Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
        elements.get("clock").invalidate();
        elements.get("date").invalidate();
        updateNight();
        planner();
        invalidate();
    }

    /** Заметки и события из настроек: пересчёт раз в минуту и после правки с телефона. */
    void planner() {
        if (prefs == null) return;
        long now = System.currentTimeMillis();
        board = Planner.board(Planner.notes(prefs.getString("notes", "[]")), now);
        events = Planner.upcoming(Planner.events(prefs.getString("events", Planner.DEFAULT_EVENTS)), java.util.Calendar.getInstance(), 10);
        // высота отсчёта растёт с числом событий: крупно ближайшее, ниже остальные строками
        Piece box = elements.get("countdown");
        float h = 62 + Math.max(0, events.size() - 1) * 20 + (events.size() > 1 ? 8 : 0);
        if (box != null && box.height != h) {
            box.height = h;
            box.requestLayout();
        }
        for (String id : new String[] {"notes", "countdown", "forecast"})
            if (elements.containsKey(id)) elements.get(id).invalidate();
    }

    /** Включает или выключает виджет и сохраняет это в его расположении. */
    boolean toggleWidget(String id) {
        Widget w = parts.get(id);
        w.hidden = !w.hidden;
        SharedPreferences.Editor e = prefs.edit();
        w.save(e);
        e.apply();
        applyLayout();
        return !w.hidden;
    }

    boolean widgetOn(String id) {
        return parts.containsKey(id) && !parts.get(id).hidden;
    }

    private ThemeFx fx;
    private boolean fxRunning;
    private LiveScene liveScene;
    private boolean liveMoving;
    private long liveLast;

    static boolean isNight(int hour, int from, int to) {
        return from < to ? hour >= from && hour < to : from > to && (hour >= from || hour < to);
    }

    /** Ночью экран темнее, а движение тем остановлено. Проверяется раз в минуту. */
    void updateNight() {
        if (gallery == null) return; // первый вызов идёт ещё из конструктора
        boolean now =
                prefs.getBoolean("night", false)
                        && isNight(
                                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY),
                                prefs.getInt("nightFrom", 22),
                                prefs.getInt("nightTo", 7));
        if (now == night) return;
        night = now;
        updateFx();
        redraw();
        animateFrame();
    }

    private static final long FADE = 1200;
    private Bitmap slide, slideOld;
    private long slideTime;

    /** Следующее фото арт-режима; null — вернуть обычный фон. */
    void slide(Bitmap image) {
        if (image == null && slide == null) return;
        slideOld = image == null ? null : slide;
        slide = image;
        slideTime = SystemClock.uptimeMillis();
        invalidate();
        animateFrame();
    }

    private boolean fading() {
        return slide != null && SystemClock.uptimeMillis() - slideTime < FADE + 60;
    }

    private void drawSlide(Canvas c) {
        float t = Math.min(1, (SystemClock.uptimeMillis() - slideTime) / (float) FADE);
        p.setColor(WHITE);
        if (t < 1) {
            if (slideOld != null) c.drawBitmap(slideOld, null, FULL, p);
            else background(c, SystemClock.uptimeMillis(), snapshot);
            p.setColor(WHITE);
            p.setAlpha((int) (255 * t));
        } else slideOld = null;
        c.drawBitmap(slide, null, FULL, p);
        p.setAlpha(255);
        if (prefs.getBoolean("artDim", false)) c.drawColor(0x78000000);
    }

    boolean night() {
        return night;
    }

    private void nightShade(Canvas c) {
        if (!night) return;
        int bright = Math.max(20, Math.min(90, prefs.getInt("nightBright", 45)));
        c.drawColor((255 * (100 - bright) / 100) << 24);
    }

    /** Живое движение у тем Оболочки; у остальных тем слоя нет. */
    private void updateFx() {
        boolean custom = !gallery.previewing() && (video || photo != null); // своё фото или видео — без движения
        boolean allowed =
                !custom && !prefs.getBoolean("themeFxOff", false) && (!night || gallery.previewing());
        String kind = allowed ? ThemeGallery.fx(gallery.scene().id) : null;
        fx.setFx(kind);
        fx.setRunning(fxRunning);
        String live = ThemeGallery.live(gallery.scene().id);
        if (live == null || custom) liveScene = null;
        else if (liveScene == null || !liveScene.kind.equals(live)) liveScene = new LiveScene(live);
        liveMoving = liveScene != null && allowed;
        if (liveScene != null) liveScene.still = !liveMoving;
        liveLast = 0;
    }

    /** Живой фон или всплески требуют кадров. */
    private boolean liveAnimating() {
        return liveScene != null && (liveMoving || liveScene.bursting());
    }

    void refreshFx() {
        updateFx();
    }

    void fxRunning(boolean on) {
        fxRunning = on;
        fx.setRunning(on);
    }

    void refreshTheme() {
        updateFx();
        tiles.evictAll();
        updateGlow();
        redraw();
        animateFrame();
    }

    void reload(List<Catalog.Item> items) {
        if (isEditing() || arranging) return;
        for (Widget widget : parts.values()) widget.load(prefs);
        show("brand", !prefs.getBoolean("layout.brand.hidden", false));
        show("title", !prefs.getBoolean("layout.title.hidden", true));
        show("hint", !prefs.getBoolean("layout.hint.hidden", true));
        show("date", !prefs.getBoolean("layout.date.hidden", false));
        newsEnabled(prefs.getBoolean("news", false));
        playing(track);
        navigation.clear();
        favorites.clear();
        for (Catalog.Item item : items) {
            if (!prefs.getBoolean("layout." + item.id + ".hidden", false)) favorites.add(item);
        }
        if (favorites.isEmpty()) favorites.addAll(items);
        for (Catalog.Item item : favorites) navigation.add(item.id);
        lastTile = Math.min(lastTile, Math.max(0, favorites.size() - 1));
        select(navigation.contains(selected) ? selected : first());
        applyLayout();
    }

    private void content() {
        boolean any = !favorites.isEmpty();
        show("tiles", any);
        show("label", any && (isEditing() || selected.equals(favorites.get(lastTile).id)));
        if (!any) return;
        page = lastTile / PAGE_SIZE;
        int n = Math.min(PAGE_SIZE, favorites.size() - page * PAGE_SIZE);
        float width = (n - 1) * PITCH + TILE;
        float start = 480 - width * .5f;
        elements.get("tiles").position(start, width);
        p.setTextSize(14);
        p.setTypeface(Typeface.DEFAULT);
        p.setLetterSpacing(.025f);
        label =
                android.text.TextUtils.ellipsize(
                                favorites.get(lastTile).label,
                                p,
                                180,
                                android.text.TextUtils.TruncateAt.END)
                        .toString();
        float length = (float) Math.ceil(p.measureText(label)) + 4;
        p.setLetterSpacing(0);
        elements.get("label").position(480 - length / 2, length);
    }

    String first() {
        return navigation.isEmpty() ? "" : navigation.get(0);
    }

    boolean tileSelected() {
        return !favorites.isEmpty() && favorites.get(lastTile).id.equals(selected);
    }

    void pressTile(boolean down) {
        if (keyPressed == down) return;
        keyPressed = down;
        elements.get("tiles").invalidate();
    }

    boolean arranging() {
        return arranging;
    }

    boolean startOrder() {
        if (favorites.size() < 2) return false;
        if (!tileSelected()) select(favorites.get(lastTile).id);
        arranging = true;
        redraw();
        return true;
    }

    void shift(int dx) {
        int next = lastTile + dx;
        if (!arranging || dx == 0 || next < 0 || next >= favorites.size()) return;
        Collections.swap(favorites, lastTile, next);
        Collections.swap(navigation, lastTile, next);
        select(selected);
    }

    void endOrder(Catalog catalog, boolean save) {
        if (!arranging) return;
        if (save) catalog.reorder(new ArrayList<>(navigation.subList(0, favorites.size())));
        arranging = false;
        reload(catalog.tiles());
    }

    boolean inArt() {
        return art;
    }

    void art(boolean show) {
        if (art == show) return;
        art = show;
        redraw();
        animateFrame();
    }

    boolean move(int dx, int dy, int repeats) {
        if (editor != null) {
            boolean ok = editor.move(dx, dy, repeats, ux, uy);
            if (editor.current() == parts.get("tiles") || editor.current() == parts.get("label"))
                alignLabel();
            elements.get("tiles").invalidate();
            invalidate();
            return ok;
        }
        // На экране остались только плитки: вверх и вниз здесь ничего не выбирают
        if (navigation.isEmpty() || dx == 0) return true;
        int i = Math.max(0, Math.min(navigation.size() - 1, navigation.indexOf(selected) + dx));
        select(navigation.get(i));
        return true;
    }

    void select(String id) {
        previous = selected;
        selected = id;
        int i = navigation.indexOf(id);
        if (i >= 0 && i < favorites.size()) lastTile = i;
        content();
        focusTime = SystemClock.uptimeMillis();
        driftFrom = drift(focusTime);
        int count = Math.min(PAGE_SIZE, favorites.size() - page * PAGE_SIZE);
        driftTo = count < 2 ? 0 : (lastTile % PAGE_SIZE) * 2f / (count - 1) - 1;
        driftStart = focusTime;
        alignLabel();
        updateGlow();
        if (liveMoving && !isEditing() && tileSelected() && previous != null && !previous.equals(id)) {
            Widget row = parts.get("tiles");
            float scale = row.size / 100f;
            float x = row.bounds.centerX()
                    + (lastTile % PAGE_SIZE * PITCH + 40 + carouselShift() - elements.get("tiles").width * .5f) * scale;
            liveScene.burst(x, row.bounds.centerY());
        }
        redraw();
        animateFrame();
    }

    private float carouselShift() {
        float width = elements.get("tiles").width;
        float overflow = (width - 93800f / parts.get("tiles").size) * .5f;
        if (overflow <= 0) return 0;
        return Math.max(
                -overflow, Math.min(overflow, width * .5f - (lastTile % PAGE_SIZE * PITCH + 40)));
    }

    private void updateGlow() {
        glow = null;
        if (favorites.isEmpty() || !selected.equals(favorites.get(lastTile).id)) return;
        Widget row = parts.get("tiles");
        Piece piece = elements.get("tiles");
        float scale = row.size / 100f;
        float center = row.bounds.centerX();
        float x =
                center
                        + (lastTile % PAGE_SIZE * PITCH + 40 + carouselShift() - piece.width * .5f)
                                * scale;
        int color = favorites.get(lastTile).color & 0xffffff;
        glow =
                new RadialGradient(
                        x,
                        row.bounds.centerY(),
                        160,
                        new int[] {
                            (gallery.scene().accent & 0x00ffffff) | 0x43000000,
                            0x1b000000 | color,
                            color
                        },
                        new float[] {0, .35f, 1},
                        Shader.TileMode.CLAMP);
    }

    void edit() {
        if (isEditing()) return;
        setKeepScreenOn(true);
        editor = new ScreenEditor(parts.values(), gallery.scene().id);
        content();
        applyLayout();
    }

    boolean isEditing() {
        return editor != null;
    }

    Widget current() {
        return editor.current();
    }

    void nextMode() {
        editor.next();
        invalidate();
    }

    boolean backToSelection() {
        boolean result = editor.backToSelection();
        invalidate();
        return result;
    }

    void save() {
        if (!isEditing()) return;
        editor.save(prefs);
        editor = null;
        setKeepScreenOn(false);
        content();
        applyLayout();
        animateFrame();
    }

    void visible(boolean visible) {
        running = visible;
        fxRunning(visible);
        if (visible) {
            if (startTime == 0) startTime = SystemClock.uptimeMillis();
            animateFrame();
        } else {
            Choreographer.getInstance().removeFrameCallback(this);
            scheduled = false;
        }
    }

    void animateFrame() {
        elements.get("news").invalidate();
        invalidate();
        if (running && !scheduled) {
            Choreographer.getInstance().postFrameCallback(this);
            scheduled = true;
        }
    }

    @Override
    public void doFrame(long frame) {
        scheduled = false;
        if (!running) return;
        long now = SystemClock.uptimeMillis();
        if (frame - lastFrame >= 32_000_000L) {
            lastFrame = frame;
            if (ticker()) elements.get("news").invalidate();
            if (now - focusTime < 480) elements.get("tiles").invalidate();
            // Бегущая строка перерисовывает только себя, а не весь фон
            if (now - focusTime < 480 || live() || liveAnimating() || fading()) invalidate();
            if (liveMoving && LiveScene.animated(ThemeGallery.clockFont(gallery.scene().id)))
                elements.get("clock").invalidate();
        }
        if (now - focusTime < 420 || live() || ticker() || fading()) {
            Choreographer.getInstance().postFrameCallback(this);
            scheduled = true;
        } else if (liveAnimating()) {
            // живому фону хватает ~30 кадров/с: не будим экран на каждом кадре
            Choreographer.getInstance().postFrameCallbackDelayed(this, 25);
            scheduled = true;
        }
    }

    private boolean live() {
        return prefs.getBoolean("live", false) && (!video && !night || gallery.previewing());
    }

    private boolean ticker() {
        return !isEditing()
                && !art
                && !headlines.isEmpty()
                && prefs.getBoolean("news", false)
                && parts.containsKey("news")
                && parts.get("news").available()
                && !parts.get("news").hidden;
    }

    /** Тёмная стеклянная подложка под информационные виджеты, чтобы текст читался на любой теме. */
    private void panelBack(Canvas c, Piece w) {
        rect(c, 0, 0, w.width, w.height, 14, 0x66080b10, 0);
        rect(c, .5f, .5f, w.width - 1, w.height - 1, 14, 0x22ffffff, 1);
    }

    private void rect(
            Canvas c, float x, float y, float w, float h, float r, int color, float stroke) {
        p.setColor(color);
        p.setStyle(stroke == 0 ? Paint.Style.FILL : Paint.Style.STROKE);
        p.setStrokeWidth(stroke);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, Typeface font) {
        p.setTypeface(font);
        p.setColor(color);
        p.setTextSize(size);
        c.drawText(s, x, y, p);
    }

    private void icon(Canvas c, int res, float x, float y, float size, boolean active) {
        if (!icons.containsKey(res))
            icons.put(res, BitmapFactory.decodeResource(getResources(), res));
        // в темах Оболочки значки одного цвета с текстом темы
        boolean tint = p.getColorFilter() == null && ThemeGallery.clockFont(gallery.scene().id) != null;
        if (tint) p.setColorFilter(new PorterDuffColorFilter(gallery.scene().text, PorterDuff.Mode.SRC_IN));
        p.setAlpha(active ? 255 : 105);
        target.set(x, y, x + size, y + size);
        c.drawBitmap(icons.get(res), null, target, p);
        p.setAlpha(255);
        if (tint) p.setColorFilter(null);
    }

    private float drift(long now) {
        float t = Math.max(0, Math.min(1, (now - driftStart) / 550f));
        return driftFrom + (driftTo - driftFrom) * t * t * (3 - 2 * t);
    }

    private void layer(Canvas c, Bitmap image, float zoom, float dx, float dy) {
        float scale = Math.max(960f / image.getWidth(), 540f / image.getHeight()) * zoom;
        float w = image.getWidth() * scale / 2, h = image.getHeight() * scale / 2;
        target.set(480 + dx - w, 270 + dy - h, 480 + dx + w, 270 + dy + h);
        c.drawBitmap(image, null, target, p);
    }

    private void background(Canvas c, long now, boolean snapshot) {
        boolean custom = !gallery.previewing() && (video || photo != null);
        ThemeGallery.Scene scene = gallery.scene();
        if (custom && video && movie != null && movie.isAvailable()) {
            if (snapshot) {
                Bitmap frame = movie.getBitmap(192, 108);
                if (frame != null) c.drawBitmap(frame, null, FULL, p);
            }
        } else {
            boolean moving = live();
            float sx = moving ? (float) Math.sin(now / 7400.0) : 0;
            float sy = moving ? (float) Math.cos(now / 8600.0) : 0;
            float zoom = moving ? 1.09f : 1;
            if (!custom && scene.front != null) {
                // Even at maximum travel both full-size layers cover all four screen edges.
                float offset = moving ? drift(now) : 0;
                layer(c, scene.base, zoom, 7 * sx - 4 * offset, 4 * sy);
                layer(c, scene.front, zoom, 21 * sx - 14 * offset, 13 * sy);
                p.setShader(contrast);
                c.drawRect(FULL, p);
                p.setShader(null);
            } else if (!custom && liveScene != null) {
                float dt = liveMoving && liveLast > 0 ? Math.min(.1f, (now - liveLast) / 1000f) : 0;
                liveLast = liveMoving ? now : 0;
                if (liveScene.overlay()) layer(c, scene.base, 1, 0, 0);
                liveScene.draw(c, liveMoving ? now / 1000f % 100000 : 3, dt);
            } else {
                if (!custom) p.setColorFilter(scene.filter);
                layer(c, custom && photo != null ? photo : scene.base, zoom, 36 * sx, 20 * sy);
                p.setColorFilter(null);
            }
        }
        if (art) {
            if (prefs.getBoolean("artDim", false)) c.drawColor(0x78000000);
            return;
        }
        if (custom) c.drawColor(0x73000000);
        p.setShader(shade);
        if (!custom && liveScene != null) p.setAlpha(liveScene.shade());
        c.drawRect(FULL, p);
        p.setAlpha(255);
        if (glow != null && !isEditing()) {
            p.setShader(glow);
            c.drawRect(FULL, p);
        }
        p.setShader(null);
    }

    private final java.util.Map<String, Typeface> faces = new java.util.HashMap<>();
    private final Rect textBox = new Rect();

    private Typeface face(String kind) {
        Typeface t = faces.get(kind);
        if (t != null) return t;
        try {
            switch (kind) {
                case "anton": t = Typeface.createFromAsset(getContext().getAssets(), "fonts/anton_digits.ttf"); break;
                case "cardo":
                case "forest": t = Typeface.createFromAsset(getContext().getAssets(), "fonts/cardo_digits.ttf"); break;
                case "granite": t = Typeface.createFromAsset(getContext().getAssets(), "fonts/anton_digits.ttf"); break;
                case "metal": t = Typeface.createFromAsset(getContext().getAssets(), "fonts/archivoblack_digits.ttf"); break;
                case "kids": t = Typeface.createFromAsset(getContext().getAssets(), "fonts/comicrelief_digits.ttf"); break;
                case "cond": t = Typeface.create("sans-serif-condensed", Typeface.BOLD); break;
                default: t = Typeface.create("sans-serif-thin", Typeface.NORMAL);
            }
        } catch (RuntimeException e) {
            t = Typeface.DEFAULT;
        }
        faces.put(kind, t);
        return t;
    }

    private void clock(Canvas c) {
        String kind = ThemeGallery.clockFont(gallery.scene().id);
        if (kind != null) {
            float t = SystemClock.uptimeMillis() / 1000f % 100000;
            if (LiveScene.clock(c, kind, clock, liveMoving ? t : 0, p, face(kind))) {
                p.setTextAlign(Paint.Align.LEFT);
                p.setTypeface(Typeface.DEFAULT);
                p.clearShadowLayer();
                p.setAlpha(255);
                return;
            }
            // часы в стиле темы: шрифт темы, цвет текста темы и мягкое свечение её цветом
            p.setTypeface(face(kind));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(100);
            p.getTextBounds(clock, 0, clock.length(), textBox);
            float k = Math.min(276f / Math.max(1, textBox.width()), 84f / Math.max(1, textBox.height()));
            p.setTextSize(100 * k);
            p.getTextBounds(clock, 0, clock.length(), textBox);
            p.setColor(gallery.scene().text);
            p.setShadowLayer(14, 0, 0, (gallery.scene().accent & 0xffffff) | 0x66000000);
            LiveScene.styled(c, kind, clock, p, 144, 45 - textBox.exactCenterY(), textBox.height());
            p.clearShadowLayer();
            p.setTextAlign(Paint.Align.LEFT);
            p.setTypeface(Typeface.DEFAULT);
            return;
        }
        p.setColor(WHITE);
        int cell = digits.getWidth() / 11;
        int x = 0;
        for (int i = 0; i < clock.length(); i++) {
            char symbol = clock.charAt(i);
            boolean colon = symbol == ':';
            int index = colon ? 10 : symbol - '0';
            glyph.set(index * cell, 0, (index + 1) * cell, digits.getHeight());
            int left = colon ? x - 16 : x;
            target.set(left, 0, left + 64, 90);
            c.drawBitmap(digits, glyph, target, p);
            x += colon ? 32 : 64;
        }
    }

    private void drawPart(Canvas c, Piece w) {
        long now = SystemClock.uptimeMillis();
        boolean focused = w.id.equals(selected) && !isEditing();
        switch (w.id) {
            case "brand":
                icon(c, R.drawable.aurora_mark, 0, 0, 23, true);
                p.setLetterSpacing(.38f);
                text(c, "AURORA", 33, 16, 12, WHITE, MEDIUM);
                p.setLetterSpacing(0);
                break;
            case "storage":
                icon(c, R.drawable.storage, 0, 0, 20, usb);
                break;
            case "wifi":
                icon(c, R.drawable.wifi, 0, 0, 20, wifi);
                break;
            case "settings":
            case "apps":
                if (focused) {
                    rect(c, 0, 0, 32, 32, 16, 0xfff6fafc, 0);
                    p.setColorFilter(new PorterDuffColorFilter(0xff10151c, PorterDuff.Mode.SRC_IN));
                }
                boolean apps = w.id.equals("apps");
                icon(c, apps ? R.drawable.apps : R.drawable.gear, 6.5f, 6.5f, 19, true);
                p.setColorFilter(null);
                if (focused) {
                    Widget menu = parts.get("menu");
                    boolean nearLeft = menu.bounds.left < 140 * menu.size / 100f;
                    p.setTextAlign(nearLeft ? Paint.Align.LEFT : Paint.Align.RIGHT);
                    text(
                            c,
                            apps ? "Все приложения" : "Настройки",
                            nearLeft ? 0 : 32,
                            menu.bounds.bottom + 25 * menu.size / 100f > 540 ? -10 : 51,
                            13,
                            WHITE,
                            Typeface.DEFAULT);
                    p.setTextAlign(Paint.Align.LEFT);
                }
                break;
            case "clock":
                clock(c);
                break;
            case "date":
                p.setTextAlign(Paint.Align.CENTER);
                p.setLetterSpacing(.028f);
                text(c, date, w.width / 2, 17, 16, gallery.scene().text, Typeface.DEFAULT);
                p.setLetterSpacing(0);
                p.setTextAlign(Paint.Align.LEFT);
                break;
            case "weather":
                // значок слева, как у флешки и сети, по той же средней линии
                icon(c, weatherIcon, 0, 1, 22, true);
                text(c, temperature, 29, 18, 16, WHITE, Typeface.DEFAULT);
                if (!weatherTime.isEmpty()) {
                    float after = 29 + p.measureText(temperature) + 4;
                    text(c, weatherTime, after, 18, 9, MUTED, Typeface.DEFAULT);
                }
                break;
            case "title":
                String count =
                        favorites.size() > 6
                                ? "   " + (page + 1) + " / " + ((favorites.size() + 5) / 6)
                                : "";
                p.setTextAlign(Paint.Align.CENTER);
                text(c, "Избранное" + count, w.width / 2, 20, 16, WHITE, Typeface.DEFAULT);
                p.setTextAlign(Paint.Align.LEFT);
                break;
            case "hint":
                rect(c, 0, 1, 29, 17, 6, 0x95c0ccdf, 1);
                text(c, "OK", 7, 13, 10, MUTED, MEDIUM);
                text(c, "Удерживайте для быстрого меню", 37, 14, 12, MUTED, Typeface.DEFAULT);
                break;
            case "news":
                if (ticker() || isEditing()) {
                    c.save();
                    c.clipRect(0, 0, w.width, w.height);
                    p.setTextSize(14);
                    p.setTypeface(Typeface.DEFAULT);
                    float len = p.measureText(headlines) + 70;
                    if (isEditing())
                        text(
                                c,
                                headlines.isEmpty() ? "Байройт 24" : headlines,
                                0,
                                16,
                                14,
                                WHITE,
                                MEDIUM);
                    else
                        for (float x = -(now - startTime) * .032f % len; x < w.width; x += len)
                            text(c, headlines, x, 16, 14, WHITE, Typeface.DEFAULT);
                    c.restore();
                }
                break;
            case "forecast":
                panelBack(c, w);
                if (dayIcons.length == 0) {
                    p.setTextAlign(Paint.Align.CENTER);
                    text(c, "Прогноз загрузится с погодой", w.width / 2, w.height / 2 + 5, 12, MUTED, Typeface.DEFAULT);
                    p.setTextAlign(Paint.Align.LEFT);
                    break;
                }
                java.util.Calendar day = java.util.Calendar.getInstance();
                float col = w.width / 3f;
                p.setTextAlign(Paint.Align.CENTER);
                for (int d = 0; d < dayIcons.length; d++) {
                    String name = d == 0 ? "Сегодня" : d == 1 ? "Завтра"
                            : new SimpleDateFormat("EE, d", new Locale("ru")).format(day.getTime());
                    float cx = col * d + col / 2;
                    text(c, name, cx, 17, 12, MUTED, Typeface.DEFAULT);
                    icon(c, dayIcons[d], cx - 12, 23, 24, true);
                    p.setAlpha(255);
                    p.setColorFilter(null);
                    text(c, dayRange[d], cx, 68, 13, WHITE, MEDIUM);
                    day.add(java.util.Calendar.DAY_OF_MONTH, 1);
                }
                p.setTextAlign(Paint.Align.LEFT);
                break;
            case "countdown":
                panelBack(c, w);
                p.setTextAlign(Paint.Align.CENTER);
                if (events.isEmpty()) {
                    text(c, "Добавьте событие с телефона", w.width / 2, 36, 12, MUTED, Typeface.DEFAULT);
                } else {
                    String[] first = events.get(0);
                    p.setTextSize(13);
                    String title = android.text.TextUtils.ellipsize(first[0], p, w.width - 16, android.text.TextUtils.TruncateAt.END).toString();
                    text(c, title, w.width / 2, 22, 13, MUTED, Typeface.DEFAULT);
                    text(c, first[1], w.width / 2, 49, 21, gallery.scene().accent, MEDIUM);
                }
                p.setTextAlign(Paint.Align.LEFT);
                for (int k = 1; k < events.size(); k++) {
                    float y = 62 + k * 20 - 4;
                    if (k == 1) rect(c, 12, 62, w.width - 24, 1, 0, 0x22ffffff, 0);
                    String[] ev = events.get(k);
                    p.setTextSize(13);
                    p.setTypeface(MEDIUM);
                    float right = p.measureText(ev[2]);
                    p.setTypeface(Typeface.DEFAULT);
                    String name = android.text.TextUtils.ellipsize(ev[0], p, w.width - 34 - right, android.text.TextUtils.TruncateAt.END).toString();
                    text(c, name, 12, y, 13, WHITE, Typeface.DEFAULT);
                    p.setTextAlign(Paint.Align.RIGHT);
                    text(c, ev[2], w.width - 12, y, 13, MUTED, MEDIUM);
                    p.setTextAlign(Paint.Align.LEFT);
                }
                break;
            case "notes":
                panelBack(c, w);
                text(c, "Заметки", 12, 20, 12, gallery.scene().accent, MEDIUM);
                if (board.isEmpty()) {
                    text(c, "Пока пусто — добавьте с телефона", 12, 44, 12, MUTED, Typeface.DEFAULT);
                    break;
                }
                float y = 42;
                for (String[] note : board) {
                    if (y > w.height - 6) break;
                    float x = 12;
                    if (!note[0].isEmpty()) {
                        int color = note[2].isEmpty() ? MUTED : gallery.scene().accent;
                        text(c, note[0], x, y, 12, color, MEDIUM);
                        p.setTextSize(12);
                        x += p.measureText(note[0]) + 8;
                    }
                    p.setTextSize(14);
                    p.setTypeface(Typeface.DEFAULT);
                    String line = android.text.TextUtils.ellipsize(note[1], p, w.width - x - 10, android.text.TextUtils.TruncateAt.END).toString();
                    text(c, line, x, y, 14, WHITE, Typeface.DEFAULT);
                    y += 22;
                }
                break;
            case "playing":
                p.setTextSize(14);
                p.setTypeface(Typeface.DEFAULT);
                String song =
                        android.text.TextUtils.ellipsize(
                                        "Сейчас играет   ·   " + track,
                                        p,
                                        w.width - 4,
                                        android.text.TextUtils.TruncateAt.END)
                                .toString();
                p.setTextAlign(Paint.Align.CENTER);
                text(c, song, w.width * .5f, 18, 14, WHITE, Typeface.DEFAULT);
                p.setTextAlign(Paint.Align.LEFT);
                break;
            case "label":
                p.setTextAlign(Paint.Align.CENTER);
                p.setLetterSpacing(.025f);
                text(
                        c,
                        label,
                        w.width * .5f,
                        18,
                        14,
                        gallery.scene().front == null ? WHITE : gallery.scene().text,
                        Typeface.DEFAULT);
                p.setLetterSpacing(0);
                p.setTextAlign(Paint.Align.LEFT);
                break;
            case "tiles":
                float scroll = carouselShift();
                for (int i = page * PAGE_SIZE;
                        i < Math.min(favorites.size(), (page + 1) * PAGE_SIZE);
                        i++) {
                    Catalog.Item item = favorites.get(i);
                    c.save();
                    c.translate((i % PAGE_SIZE) * PITCH + scroll, 0);
                    drawTile(c, item, !isEditing() && selected.equals(item.id), now);
                    c.restore();
                }
                break;
        }
    }

    private Bitmap tile(Catalog.Item item, boolean focus) {
        String key = item.id + ":" + focus;
        Bitmap image = tiles.get(key);
        if (image == null) {
            image = Glass.tile(this, item, focus, gallery.scene());
            tiles.put(key, image);
        }
        return image;
    }

    private void drawTile(Canvas c, Catalog.Item item, boolean focus, long now) {
        float progress = Math.min(1, (now - focusTime) / 175f);
        boolean leaving = item.id.equals(previous) && !focus && !isEditing();
        float amount = focus ? 1 : 0;
        if (leaving) amount = 1 - progress;
        if (focus && !previous.equals(selected)) {
            double t = Math.min(1, (now - focusTime) / 360.0);
            amount = (float) (1 - Math.exp(-6 * t) * Math.cos(8 * t));
        }
        c.save();
        c.translate(0, -3 * amount);
        float zoom = 1 + .09f * amount;
        if (focus && keyPressed) zoom *= .95f;
        c.scale(zoom, zoom, 40, 40);
        target.set(0, 0, TILE, TILE);
        p.setAlpha(255);
        c.drawBitmap(tile(item, focus), null, target, p);
        if (focus && arranging) rect(c, 1, 1, TILE - 2, TILE - 2, 19, gallery.scene().accent, 2);
        c.restore();
        p.setAlpha(255);
    }

    Bitmap frosted() {
        Bitmap small = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888);
        if (getWidth() > 0 && getHeight() > 0) {
            Canvas down = new Canvas(small);
            down.scale(192f / getWidth(), 108f / getHeight());
            snapshot = true;
            try {
                draw(down);
            } finally {
                snapshot = false;
            }
        }
        Glass.blur(small);
        return small;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.scale(ux, uy);
        p.setColor(WHITE);
        if (art && slide != null) drawSlide(canvas);
        else background(canvas, SystemClock.uptimeMillis(), snapshot);
        canvas.restore();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (art) {
            if (prefs.getBoolean("artInfo", true)) artClock(canvas);
            nightShade(canvas);
            return;
        }
        super.dispatchDraw(canvas);
        if (liveScene != null && liveScene.bursting()) {
            long now = SystemClock.uptimeMillis();
            float dt = burstLast > 0 ? Math.min(.1f, (now - burstLast) / 1000f) : 0;
            burstLast = liveScene.bursting() ? now : 0;
            canvas.save();
            canvas.scale(ux, uy);
            liveScene.drawBursts(canvas, dt);
            canvas.restore();
            if (!liveScene.bursting()) burstLast = 0;
        }
        if (editor != null || gallery.open() || arranging) {
            canvas.save();
            canvas.scale(ux, uy);
            if (editor != null) editor.draw(canvas);
            else if (arranging) orderGuide(canvas);
            else gallery.controls(canvas);
            canvas.restore();
        } else nightShade(canvas);
    }

    private long burstLast;

    private void orderGuide(Canvas c) {
        // Keep the guide off the active row even when it was moved in the editor.
        float y = parts.get("tiles").bounds.centerY() < 270 ? 454 : 34;
        rect(c, 258, y, 444, 44, 22, 0xf011171f, 0);
        rect(c, 258, y, 444, 44, 22, 0x4cffffff, .8f);
        p.setTextAlign(Paint.Align.CENTER);
        text(
                c,
                (lastTile + 1) + " / " + favorites.size(),
                303,
                y + 27,
                15,
                gallery.scene().accent,
                MEDIUM);
        text(
                c,
                "◀  ▶   Переместить       OK  Сохранить       Назад  Отмена",
                513,
                y + 27,
                13,
                WHITE,
                Typeface.DEFAULT);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private void artClock(Canvas c) {
        c.save();
        c.scale(ux, uy);
        p.setColor(WHITE);
        p.setShader(artShade);
        c.drawRect(FULL, p);
        p.setShader(null);
        // Keep text inside the TV safe area and shift its position slightly over time.
        long minute = System.currentTimeMillis() / 60000;
        c.translate(56 + (minute / 5 % 5) * 2, 368 + (minute / 7 % 4) * 2);
        c.save();
        c.scale(.83f, .83f);
        clock(c);
        c.restore();
        p.setTypeface(Typeface.DEFAULT);
        p.setLetterSpacing(.035f);
        text(c, date, 5, 109, 16, 0xffedf2fa, Typeface.DEFAULT);
        float divider = 5 + p.measureText(date) + 21;
        p.setLetterSpacing(0);
        if (!parts.get("network").hidden && !temperature.equals("–°")) {
            rect(c, divider, 94, 1, 19, .5f, 0x66ffffff, 0);
            icon(c, weatherIcon, divider + 17, 91, 23, true);
            text(c, temperature, divider + 47, 109, 16, WHITE, Typeface.DEFAULT);
        }
        c.restore();
    }
}
