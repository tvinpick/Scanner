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
        new Spec("Детская", 0xffffd93b, 0xffffffff, R.drawable.live_base, 0)
    };

    /** Первая из тем Оболочки. */
    static final int FIRST_CLAUDE = 10;
    private static final String[] FX = {
        "leaves", "sweep", "sweep", "sweep", "embers", "sweepdust", "sweep", "drift", "breathe", "pulsedust",
        null, null, null, null, null, null, null, null
    };

    /** Первая тематическая живая тема. */
    static final int FIRST_LIVE = 20;
    private static final String[] LIVE = {"space", "forest", "water", "granite", "glass", "metal", "music", "kids"};

    /** Живой фон темы или null. */
    static String live(int id) {
        return id >= FIRST_LIVE && id < STYLES.length ? LIVE[id - FIRST_LIVE] : null;
    }

    private static final String[] CLOCK = {
        "thin", "thin", "anton", "cond", "anton", "anton", "cond", "thin", "cardo", "thin",
        "dot", "forest", "water", "granite", "glass", "metal", "eq", "kids"
    };

    /** Шрифт часов темы Оболочки или null — тогда прежние цифры Авроры. */
    static String clockFont(int id) {
        return id >= FIRST_CLAUDE && id < STYLES.length ? CLOCK[id - FIRST_CLAUDE] : null;
    }

    /** Движение поверх фона для темы или null, если у темы его нет. */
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
        float x0 = 480 - (STYLES.length - 1) * 6f;
        for (int i = 0; i < STYLES.length; i++) {
            int id = (i + FIRST_SCENE) % STYLES.length;
            ink.setColor(id == choice ? accent(id) : 0xff59616d);
            c.drawCircle(x0 + 12 * i, 526, id == choice ? 3.6f : 2.2f, ink);
        }
        ink.setTextSize(13);
        ink.setColor(0xffebeff6);
        ink.setTextAlign(Paint.Align.RIGHT);
        c.drawText("◀  ▶     OK применить     Назад отменить", 752, 498, ink);
        ink.setTextAlign(Paint.Align.LEFT);
    }
}
