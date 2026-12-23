package app.aurora.tv;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.util.SparseArray;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

/** Все темы сразу: миниатюры по разделам, выбор стрелками пульта. */
@android.annotation.SuppressLint("ViewConstructor") // Created in code with its backing dashboard.
final class ThemeGrid extends View {
    static final int COLUMNS = 5;
    private static final float LEFT = 52, STEP = 174, WIDTH = 160, HEIGHT = 90, ROW = 122, HEAD = 34;
    private static final float TOP = 66, BOTTOM = 528;

    private static final class Cell {
        final int id, row, column;
        final float y;

        Cell(int id, int row, int column, float y) {
            this.id = id;
            this.row = row;
            this.column = column;
            this.y = y;
        }
    }

    private final Dashboard screen;
    private final List<Cell> cells = new ArrayList<>();
    private final List<String> heads = new ArrayList<>();
    private final List<Float> headY = new ArrayList<>();
    private final SparseArray<Bitmap> thumbs = new SparseArray<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::close;
    private final android.text.TextPaint p =
            new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private final RectF box = new RectF();
    private final RectF full = new RectF(0, 0, 960, 540);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private Bitmap glass;
    private IntConsumer apply;
    private int index, current;
    private float scroll, height;
    private volatile int generation;

    ThemeGrid(Context context, Dashboard screen) {
        super(context);
        this.screen = screen;
        setVisibility(GONE);
        float y = 0;
        int row = 0;
        for (ThemeGallery.Section section : ThemeGallery.sections()) {
            heads.add(section.name);
            headY.add(y);
            y += HEAD;
            for (int i = 0; i < section.ids.length; i++) {
                if (i > 0 && i % COLUMNS == 0) {
                    y += ROW;
                    row++;
                }
                cells.add(new Cell(section.ids[i], row, i % COLUMNS, y));
            }
            y += ROW;
            row++;
        }
        height = y;
    }

    boolean open() {
        return getVisibility() == VISIBLE;
    }

    int selected() {
        return cells.get(index).id;
    }

    void show(int id, IntConsumer apply) {
        this.apply = apply;
        current = id;
        index = 0;
        for (int i = 0; i < cells.size(); i++) if (cells.get(i).id == id) index = i;
        glass = screen.frosted();
        scroll = goal();
        setVisibility(VISIBLE);
        touch();
        load();
    }

    /** Миниатюры готовятся в фоне, начиная с соседей выбранной темы. */
    private void load() {
        int ticket = ++generation;
        List<Integer> order = new ArrayList<>();
        for (int d = 0; d < cells.size(); d++) {
            if (index + d < cells.size()) order.add(cells.get(index + d).id);
            if (d > 0 && index - d >= 0) order.add(cells.get(index - d).id);
        }
        android.content.res.Resources res = getResources();
        worker.execute(
                () -> {
                    for (int id : order) {
                        if (ticket != generation) return;
                        Bitmap image;
                        try {
                            image = ThemeGallery.thumbnail(res, id);
                        } catch (RuntimeException | OutOfMemoryError error) {
                            continue;
                        }
                        ui.post(
                                () -> {
                                    if (ticket != generation) return;
                                    thumbs.put(id, image);
                                    invalidate();
                                });
                    }
                });
    }

    private void touch() {
        removeCallbacks(timeout);
        postDelayed(timeout, 60000);
        invalidate();
    }

    void move(int dx, int dy) {
        if (dx != 0) index = Math.max(0, Math.min(cells.size() - 1, index + dx));
        else {
            Cell from = cells.get(index);
            int best = -1;
            for (int i = 0; i < cells.size(); i++) {
                Cell to = cells.get(i);
                // В неполном ряду берём последнюю тему левее нужного столбца
                if (to.row == from.row + dy && to.column <= from.column) best = i;
            }
            if (best >= 0) index = best;
        }
        touch();
    }

    void choose() {
        int id = selected();
        IntConsumer action = apply;
        close();
        action.accept(id);
    }

    void close() {
        if (!open()) return;
        generation++;
        removeCallbacks(timeout);
        setVisibility(GONE);
        thumbs.clear();
        glass = null;
        apply = null;
    }

    void destroy() {
        close();
        worker.shutdownNow();
    }

    /** Выбранный ряд держим около середины, не выходя за края списка. */
    private float goal() {
        float view = BOTTOM - TOP;
        float want = cells.get(index).y - (view - ROW) / 2;
        return Math.max(0, Math.min(Math.max(0, height - view), want));
    }

    @Override
    protected void onDraw(Canvas c) {
        c.save();
        c.scale(getWidth() / 960f, getHeight() / 540f);
        p.setColor(Color.WHITE);
        if (glass != null) c.drawBitmap(glass, null, full, p);
        c.drawColor(0xd405070b);
        Cell chosen = cells.get(index);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(22);
        c.drawText("Темы", LEFT, 45, p);
        p.setTextSize(15);
        p.setColor(ThemeGallery.accent(chosen.id));
        c.drawText(ThemeGallery.name(chosen.id), LEFT + 78, 45, p);
        p.setTextSize(13);
        p.setColor(0xffaeb8c4);
        p.setTextAlign(Paint.Align.RIGHT);
        c.drawText((index + 1) + " / " + cells.size() + "       OK применить       Назад закрыть", 908, 45, p);
        p.setTextAlign(Paint.Align.LEFT);

        float goal = goal();
        scroll += (goal - scroll) * .3f;
        if (Math.abs(goal - scroll) < .5f) scroll = goal;
        else postInvalidateOnAnimation();

        c.clipRect(0, TOP - 8, 960, 540);
        c.translate(0, TOP - scroll);
        for (int i = 0; i < heads.size(); i++) {
            float y = headY.get(i);
            if (y - scroll > BOTTOM || y - scroll < -HEAD) continue;
            p.setTypeface(medium);
            p.setTextSize(13);
            p.setColor(0xffc3ccd6);
            c.drawText(heads.get(i), LEFT, y + 20, p);
        }
        for (Cell cell : cells) {
            if (cell != chosen) draw(c, cell, false);
        }
        draw(c, chosen, true);
        c.restore();
    }

    private void draw(Canvas c, Cell cell, boolean focus) {
        if (cell.y - scroll > BOTTOM - TOP + 20 || cell.y + ROW - scroll < -20) return;
        float x = LEFT + cell.column * STEP;
        c.save();
        c.translate(x, cell.y);
        if (focus) c.scale(1.05f, 1.05f, WIDTH / 2, HEIGHT / 2);
        box.set(0, 0, WIDTH, HEIGHT);
        clip.reset();
        clip.addRoundRect(box, 11, 11, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        p.setColor(0xff141a22);
        c.drawRect(box, p);
        Bitmap image = thumbs.get(cell.id);
        p.setColor(Color.WHITE);
        if (image != null) c.drawBitmap(image, null, box, p);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(focus ? 2.4f : .8f);
        p.setColor(focus ? ThemeGallery.accent(cell.id) : 0x30ffffff);
        c.drawRoundRect(box, 11, 11, p);
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(12);
        p.setColor(focus ? Color.WHITE : 0xffaeb8c4);
        String name = (cell.id == current ? "✓ " : "") + ThemeGallery.name(cell.id);
        c.drawText(name, 2, HEIGHT + 17, p);
        c.restore();
    }
}
