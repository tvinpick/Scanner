package app.aurora.tv;

import android.content.res.Resources;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Preview themes on the dashboard without replacing the saved wallpaper or video. */
final class ThemeGallery {
    // IDs 0..3 are persisted by earlier releases. Append new entries without reordering.
    static final int FIRST_SCENE = 4;

    private static final class Spec {
        final String name;
        final int accent, text, base, front;

        Spec(String name, int accent, int text, int base, int front) {
            this.name = name;
            this.accent = accent;
            this.text = text;
            this.base = base;
            this.front = front;
        }
    }

    private static final Spec[] STYLES = {
        new Spec("Титан", 0xffa4deff, 0xffd5dde5, R.drawable.aurora, 0),
        new Spec("Изумруд", 0xff75f5c1, 0xffc7e9dc, R.drawable.aurora, 0),
        new Spec("Ирис", 0xffd0adff, 0xffe6d9fc, R.drawable.aurora, 0),
        new Spec("Графит", 0xffe6ebf0, 0xffdedede, R.drawable.aurora, 0),
        new Spec(
                "Шампань",
                0xffffce8c,
                0xfff5e1c4,
                R.drawable.scene_0_back,
                R.drawable.scene_0_front),
        new Spec(
                "Сапфир",
                0xff73caff,
                0xffcce5ff,
                R.drawable.scene_1_back,
                R.drawable.scene_1_front),
        new Spec(
                "Алый шёлк",
                0xffff99ae,
                0xffffd6dc,
                R.drawable.scene_2_back,
                R.drawable.scene_2_front),
        new Spec(
                "Нефрит",
                0xff82edce,
                0xffcff4e7,
                R.drawable.scene_3_back,
                R.drawable.scene_3_front),
        new Spec(
                "Киото", 0xffffac7c, 0xffffdcc7, R.drawable.scene_4_back, R.drawable.scene_4_front),
        new Spec(
                "Аметист",
                0xffcb9aff,
                0xffeddbff,
                R.drawable.scene_5_back,
                R.drawable.scene_5_front),
        // Темы из Оболочки (Claude): один слой и живое движение поверх
        new Spec("Туман и камень", 0xffc27bc0, 0xffead5e8, R.drawable.mytheme_room, 0),
        new Spec("Обсидиан", 0xffdce6f2, 0xffeef4fa, R.drawable.mytheme_obsidian, 0),
        new Spec("Карбон", 0xffff2b2b, 0xffffc2bc, R.drawable.mytheme_carbon, 0),
        new Spec("Сталь", 0xff9fc3ff, 0xffd5e4ff, R.drawable.mytheme_steel, 0),
        new Spec("Магма", 0xffff7a2a, 0xffffd2a8, R.drawable.mytheme_magma, 0),
        new Spec("Бетон", 0xffffb020, 0xffffe3a8, R.drawable.mytheme_concrete, 0),
        new Spec("Грань", 0xffb6ff3c, 0xffe4ffb8, R.drawable.mytheme_facet, 0),
        new Spec("Волна", 0xffb08cff, 0xffe3d8ff, R.drawable.mytheme_wave, 0),
        new Spec("Шёлк", 0xffff5a72, 0xffffd0d8, R.drawable.mytheme_silk, 0),
        new Spec("Ореол", 0xffffc861, 0xffffe6b8, R.drawable.mytheme_halo, 0),
        // Тематические живые темы: фон рисует LiveScene, картинка — только заглушка на первый кадр
        new Spec("Космос", 0xff7ef9ff, 0xffcfefff, R.drawable.live_base, 0),
        new Spec("Лес", 0xffe9b765, 0xfff4e6c8, R.drawable.live_base, 0),
        new Spec("Вода", 0xff7fe3ff, 0xffe8fbff, R.drawable.live_base, 0),
        new Spec("Гранит", 0xffd9b25a, 0xffcfc8bb, R.drawable.live_base, 0),
        new Spec("Стекло", 0xffc56aff, 0xffffffff, R.drawable.live_base, 0),
        new Spec("Металл", 0xffff7a1a, 0xffd7dde3, R.drawable.live_base, 0),
        new Spec("Музыка", 0xffff3d7f, 0xffffc2d6, R.drawable.live_base, 0),
        new Spec("Детская", 0xffffd93b, 0xffffffff, R.drawable.live_base, 0),
        // Рамки, строгие фоны, природа и новогодняя тема с живыми стрелками
        new Spec("Рамка · Изумруд", 0xff2dffb0, 0xffd2fff0, R.drawable.frame_emerald_back, R.drawable.frame_emerald_front),
        new Spec("Рамка · Пламя", 0xffff8a2a, 0xffffe0c4, R.drawable.frame_flame_back, R.drawable.frame_flame_front),
        new Spec("Рамка · Лёд", 0xff5fd2ff, 0xffe6f8ff, R.drawable.frame_ice_back, R.drawable.frame_ice_front),
        new Spec("Рамка · Рубин", 0xffff3f7a, 0xffffd6e2, R.drawable.frame_ruby_back, R.drawable.frame_ruby_front),
        new Spec("Рамка · Золото", 0xffffd27a, 0xfffff1d0, R.drawable.frame_gold_back, R.drawable.frame_gold_front),
        new Spec("Рамка · Сияние", 0xffb46bff, 0xffe6dcff, R.drawable.frame_aurora_back, R.drawable.frame_aurora_front),
        new Spec("Рамка · Океан", 0xff22e0ff, 0xffd8f4ff, R.drawable.frame_ocean_back, R.drawable.frame_ocean_front),
        new Spec("Рамка · Графит", 0xffe8edf2, 0xffe8edf2, R.drawable.frame_graphite_back, R.drawable.frame_graphite_front),
        new Spec("Лунный шёлк", 0xffb9a6ff, 0xffe4e2ee, R.drawable.bg_silk, 0),
        new Spec("Полосы", 0xffd04a5a, 0xffe6e2e2, R.drawable.bg_stripes, 0),
        new Spec("Плитки", 0xff5fb7c2, 0xffd6eef0, R.drawable.bg_squares, 0),
        new Spec("Сеть", 0xffff7a3a, 0xffece6e0, R.drawable.bg_web, 0),
        new Spec("Скорость", 0xffff6a2a, 0xffdbe6ff, R.drawable.bg_speed, 0),
        new Spec("Волокна", 0xffc9733a, 0xffe6e2dc, R.drawable.bg_fibers, 0),
        new Spec("Дым", 0xffd9dde2, 0xffe6e8ea, R.drawable.bg_smoke, 0),
        new Spec("Галька", 0xffe09a3a, 0xffe6e4e0, R.drawable.bg_pebbles, 0),
        new Spec("Кубы", 0xff6fb7a8, 0xffe0e6ea, R.drawable.bg_cubes, 0),
        new Spec("Пересечение", 0xffd9c8b8, 0xffe6efee, R.drawable.bg_cross, 0),
        new Spec("Плоскости", 0xff7fa6e8, 0xffdfe6f2, R.drawable.bg_planes, 0),
        new Spec("Ромбы", 0xffd0d2d6, 0xffe8e8ea, R.drawable.bg_argyle, 0),
        new Spec("Спираль", 0xffc03cff, 0xffeedcff, R.drawable.bg_spiral, 0),
        new Spec("Соты", 0xffff9a1a, 0xffffe6c8, R.drawable.bg_honeycomb, 0),
        new Spec("Куб", 0xff7fa8ff, 0xffdbe4f6, R.drawable.bg_cube, 0),
        new Spec("Мостовая", 0xffff4a5a, 0xffffe0e2, R.drawable.bg_tiles3d, 0),
        new Spec("Коридор", 0xff4a7aff, 0xffe0e6f2, R.drawable.bg_corridor, 0),
        new Spec("Новый год", 0xffd8343e, 0xfff4efe4, R.drawable.bg_newyear, 0)
    };

    /** Первая из тем Оболочки. */
    static final int FIRST_CLAUDE = 10;
    private static final String[] FX = {
        "leaves", "sweep", "sweep", "sweep", "embers", "sweepdust", "sweep", "drift", "breathe", "pulsedust",
        null, null, null, null, null, null, null, null,
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null
    };

    /** Первая тематическая живая тема. */
    static final int FIRST_LIVE = 20;
    private static final String[] LIVE = {
        "space", "forest", "water", "granite", "glass", "metal", "music", "kids",
        null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, "newyear"
    };

    /** Живой фон темы или null. */
    static String live(int id) {
        return id >= FIRST_LIVE && id < STYLES.length ? LIVE[id - FIRST_LIVE] : null;
    }

    private static final String[] CLOCK = {
        "thin", "thin", "anton", "cond", "anton", "anton", "cond", "thin", "cardo", "thin",
        "dot", "forest", "water", "granite", "glass", "metal", "eq", "kids",
        "thin", "thin", "thin", "thin", "thin", "thin", "thin", "thin",
        "thin", "cond", "thin", "anton", "cond", "thin", "thin", "anton", "cond", "cond", "thin", "anton", "thin", "anton", "cond", "anton", "thin",
        "hidden"
    };

    /** Шрифт часов темы Оболочки или null — тогда прежние цифры Авроры. */
    static String clockFont(int id) {
        return id >= FIRST_CLAUDE && id < STYLES.length ? CLOCK[id - FIRST_CLAUDE] : null;
    }

    /** Движение поверх фона для темы или null, если у темы его нет. */
    static final class Section {
        final String name;
        final int[] ids;

        Section(String name, int[]... ranges) {
            this.name = name;
            int n = 0;
            for (int[] r : ranges) n += r[1] - r[0] + 1;
            ids = new int[n];
            n = 0;
            for (int[] r : ranges) for (int id = r[0]; id <= r[1]; id++) ids[n++] = id;
        }
    }

    /** Разделы для сетки тем. Каждая тема входит ровно в один раздел. */
    static java.util.List<Section> sections() {
        int last = STYLES.length - 1;
        return java.util.Arrays.asList(
                new Section("Праздничные", new int[] {last, last}),
                new Section("Живые", new int[] {FIRST_LIVE, FIRST_LIVE + 7}),
                new Section("Строгие", new int[] {FIRST_CLAUDE, FIRST_LIVE - 1}, new int[] {FIRST_LIVE + 16, last - 1}),
                new Section("Рамки", new int[] {FIRST_LIVE + 8, FIRST_LIVE + 15}),
                new Section("Классика Авроры", new int[] {0, FIRST_CLAUDE - 1}));
    }

    /** Тема хранится и по имени: номера сдвигаются, если тему убрать из списка. */
    static int saved(android.content.SharedPreferences prefs) {
        int id = valid(prefs.getInt("theme", 0));
        String name = prefs.getString("themeName", "");
        if (name.isEmpty() || STYLES[id].name.equals(name)) return id;
        for (int i = 0; i < STYLES.length; i++) if (STYLES[i].name.equals(name)) return i;
        return 0;
    }

    static int newYear() {
        return STYLES.length - 1;
    }

    /** Год начала праздников, если сейчас с 1 декабря по 7 января, иначе 0. */
    static int season(java.util.Calendar now) {
        int month = now.get(java.util.Calendar.MONTH), year = now.get(java.util.Calendar.YEAR);
        if (month == java.util.Calendar.DECEMBER) return year;
        return month == java.util.Calendar.JANUARY && now.get(java.util.Calendar.DAY_OF_MONTH) <= 7 ? year - 1 : 0;
    }

    /** Тема для показа: в праздники «Новый год», если это включено и не выбрана другая. */
    static int effective(android.content.SharedPreferences prefs, java.util.Calendar now) {
        int season = season(now);
        boolean holiday =
                season != 0
                        && prefs.getBoolean("season", false)
                        && prefs.getInt("seasonSkip", 0) != season;
        return holiday ? newYear() : saved(prefs);
    }

    /** Запоминает выбор. Праздничная тема не затирает обычную: в январе вернётся она. */
    static void save(android.content.SharedPreferences prefs, int id, java.util.Calendar now) {
        android.content.SharedPreferences.Editor edit = prefs.edit();
        int season = season(now);
        boolean auto = season != 0 && prefs.getBoolean("season", false);
        if (auto && id == newYear()) edit.remove("seasonSkip");
        else {
            edit.putInt("theme", id).putString("themeName", name(id));
            if (auto) edit.putInt("seasonSkip", season);
        }
        edit.apply();
    }

    static int count() {
        return STYLES.length;
    }

    /** Миниатюра темы 320×180. Вызывать в фоне. */
    static Bitmap thumbnail(Resources res, int id) {
        Bitmap out = Bitmap.createBitmap(320, 180, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(out);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        Rect all = new Rect(0, 0, 320, 180);
        BitmapFactory.Options small = new BitmapFactory.Options();
        small.inSampleSize = 4;
        Spec spec = STYLES[id];
        String live = live(id);
        LiveScene scene = live == null ? null : new LiveScene(live);
        if (scene == null || scene.overlay()) {
            Bitmap base = BitmapFactory.decodeResource(res, spec.base, small);
            paint.setColorFilter(tint(id));
            if (base != null) c.drawBitmap(base, null, all, paint);
            paint.setColorFilter(null);
        }
        if (scene != null) {
            c.scale(320 / 960f, 180 / 540f);
            scene.still = true;
            scene.draw(c, 3, 0);
        } else if (spec.front != 0) {
            Bitmap front = BitmapFactory.decodeResource(res, spec.front, small);
            if (front != null) c.drawBitmap(front, null, all, paint);
        }
        return out;
    }

    static String fx(int id) {
        return id >= FIRST_CLAUDE && id < STYLES.length ? FX[id - FIRST_CLAUDE] : null;
    }

    static int accent(int id) {
        return STYLES[valid(id)].accent;
    }

    static String name(int id) {
        return STYLES[valid(id)].name;
    }

    private static int valid(int id) {
        return id >= 0 && id < STYLES.length ? id : 0;
    }

    private static ColorMatrixColorFilter tint(int id) {
        if (id == 0 || id >= FIRST_SCENE) return null;
        ColorMatrix colors = new ColorMatrix();
        switch (id) {
            case 1:
                colors.set(
                        new float[] {
                            0, 0, .14f, 0, 0, 0, .3f, .7f, 0, 0, 0, .6f, .2f, 0, 0, 0, 0, 0, 1, 0
                        });
                break;
            case 2:
                colors.set(
                        new float[] {
                            .4f, 0, .65f, 0, 0, 0, .7f, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0
                        });
                break;
            case 3:
                colors.setSaturation(0);
                break;
        }
        return new ColorMatrixColorFilter(colors);
    }

    static final class Scene {
        final int id, text, accent;
        final Bitmap base, front;
        final ColorFilter filter;

        Scene(Resources res, int id, Bitmap classic) {
            this.id = id;
            Spec spec = STYLES[id];
            text = spec.text;
            accent = spec.accent;
            filter = tint(id);
            base =
                    classic != null && spec.front == 0 && spec.base == R.drawable.aurora
                            ? classic
                            : BitmapFactory.decodeResource(res, spec.base);
            front = spec.front == 0 ? null : BitmapFactory.decodeResource(res, spec.front);
            if (base == null || (spec.front != 0 && front == null))
                throw new IllegalStateException("Wallpaper unavailable");
        }
    }

    private final Dashboard screen;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::cancel;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private Scene saved;
    private Scene shown;
    private int choice = -1;
    private volatile int generation;
    private Runnable apply;
    private boolean waiting;
    private boolean previewReady;

    ThemeGallery(Dashboard screen, int id) {
        this.screen = screen;
        saved = shown = new Scene(screen.getResources(), valid(id), null);
    }

    boolean open() {
        return choice >= 0;
    }

    boolean previewing() {
        return previewReady;
    }

    Scene scene() {
        return shown;
    }

    void start(Runnable apply) {
        this.apply = apply;
        choose(saved.id < FIRST_SCENE ? FIRST_SCENE : saved.id);
    }

    /** Тема уже выбрана в сетке: загрузить и сразу применить. */
    void apply(int id, Runnable apply) {
        this.apply = apply;
        choose(valid(id));
        confirm();
    }

    void step(int direction) {
        choose((choice + direction + STYLES.length) % STYLES.length);
    }

    private void choose(int id) {
        int ticket = ++generation;
        choice = id;
        waiting = false;
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout, 30000);
        if (id == saved.id || id == shown.id) {
            display(id == saved.id ? saved : shown);
            return;
        }
        screen.invalidate();
        Bitmap classic = saved.front == null ? saved.base : shown.front == null ? shown.base : null;
        Resources res = screen.getResources();
        // Keep only the original and the visible scene. Superseded jobs skip decoding.
        worker.execute(
                () -> {
                    if (ticket != generation) return;
                    Scene next;
                    try {
                        next = new Scene(res, id, classic);
                    } catch (RuntimeException | OutOfMemoryError error) {
                        ui.post(
                                () -> {
                                    if (ticket != generation) return;
                                    cancel();
                                    Toast.makeText(
                                                    screen.getContext(),
                                                    "Не удалось открыть тему",
                                                    Toast.LENGTH_SHORT)
                                            .show();
                                });
                        return;
                    }
                    if (ticket == generation)
                        ui.post(
                                () -> {
                                    if (ticket == generation) display(next);
                                });
                });
    }

    private void display(Scene next) {
        previewReady = true;
        shown = next;
        screen.refreshTheme();
        if (waiting) confirm();
    }

    void confirm() {
        if (!open()) return;
        if (choice != shown.id) {
            waiting = true;
            return;
        }
        saved = shown;
        Runnable commit = apply;
        cancel();
        commit.run();
    }

    void cancel() {
        if (!open()) return;
        generation++;
        choice = -1;
        waiting = false;
        previewReady = false;
        apply = null;
        ui.removeCallbacks(timeout);
        shown = saved;
        screen.refreshTheme();
    }

    void destroy() {
        cancel();
        worker.shutdownNow();
    }

    void controls(Canvas c) {
        int color = accent(choice);
        ink.setColor(0xe60b1017);
        c.drawRoundRect(186, 473, 774, 513, 20, 20, ink);
        ink.setColor(0x38ffffff);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(.8f);
        c.drawRoundRect(186, 473, 774, 513, 20, 20, ink);
        ink.setStyle(Paint.Style.FILL);
        ink.setTypeface(medium);
        ink.setTextSize(15);
        ink.setColor(color);
        c.drawText(name(choice) + (choice == shown.id ? "" : " …"), 208, 498, ink);
        // тем много: вместо ряда точек — номер темы и полоска прогресса
        int place = (choice - FIRST_SCENE + STYLES.length) % STYLES.length;
        ink.setColor(0xff3a414c);
        c.drawRoundRect(330, 518, 630, 521, 2, 2, ink);
        ink.setColor(color);
        c.drawRoundRect(330, 518, 330 + 300f * (place + 1) / STYLES.length, 521, 2, 2, ink);
        ink.setTextSize(12);
        ink.setColor(0xffc8ced8);
        ink.setTextAlign(Paint.Align.CENTER);
        c.drawText((place + 1) + " / " + STYLES.length, 480, 534, ink);
        ink.setTextAlign(Paint.Align.LEFT);
        ink.setTextSize(13);
        ink.setColor(0xffebeff6);
        ink.setTextAlign(Paint.Align.RIGHT);
        c.drawText("◀  ▶     OK применить     Назад отменить", 752, 498, ink);
        ink.setTextAlign(Paint.Align.LEFT);
    }
}
