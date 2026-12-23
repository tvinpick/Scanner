package app.aurora.tv;

import android.content.SharedPreferences;
import android.graphics.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

final class ScreenEditor {
    private static final String[] MODES = {"ВЫБОР", "ДВИГАТЬ", "РАЗМЕР", "ПРОЗРАЧНОСТЬ"};
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final List<Widget> items;
    private final int accent;
    private int index, mode;
    private String label, hint;

    ScreenEditor(Collection<Widget> items, int theme) {
        this.items = new ArrayList<>(items);
        accent = ThemeGallery.accent(theme);
        ink.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        update();
    }

    Widget current() {
        return items.get(index);
    }

    private void select(int direction) {
        // Не больше одного круга: если доступных элементов нет, не зависаем
        for (int i = 0; i < items.size(); i++) {
            index = (index + direction + items.size()) % items.size();
            if (current().available()) break;
        }
        update();
    }

    private boolean anyAvailable() {
        for (Widget w : items) if (w.available()) return true;
        return false;
    }

    void update() {
        if (!current().available() && anyAvailable()) {
            mode = 0;
            select(1);
            return;
        }
        Widget w = current();
        label = w.name.toUpperCase(new Locale("ru"));
        switch (mode) {
            case 1:
                hint = "стрелки двигают";
                break;
            case 2:
                hint = w.size + "%  ◀ ▶";
                break;
            case 3:
                hint =
                        w.alpha
                                + "%  ◀ ▶  "
                                + (w.hidden ? "Скрыто  ▲ показать" : "▼ скрыть  ▲ показать");
                break;
            default:
                hint = "◀ ▶  какой элемент";
        }
    }

    boolean move(int x, int y, int repeats, float ux, float uy) {
        if (mode == 0) select(x + y < 0 ? -1 : 1);
        else {
            if (mode == 3 && y > 0 && current().required) return false;
            current().adjust(mode, x, y, repeats, ux, uy);
            update();
        }
        return true;
    }

    void next() {
        mode = (mode + 1) % MODES.length;
        update();
    }

    boolean backToSelection() {
        if (mode == 0) return false;
        mode = 0;
        update();
        return true;
    }

    void save(SharedPreferences prefs) {
        SharedPreferences.Editor change = prefs.edit();
        for (Widget item : items) item.save(change);
        change.apply();
    }

    private float text(Canvas canvas, String value, float x, int color) {
        ink.setColor(color);
        canvas.drawText(value, x, 17 - (ink.ascent() + ink.descent()) * .5f, ink);
        return x + ink.measureText(value);
    }

    private float divider(Canvas canvas, float x) {
        ink.setColor(0x55ffffff);
        canvas.drawRect(x + 11, 10, x + 12, 24, ink);
        return x + 23;
    }

    void draw(Canvas c) {
        ink.setColor(0x59ff80bc);
        ink.setStrokeWidth(.65f);
        c.drawLine(480, 0, 480, 540, ink);
        c.drawLine(0, 270, 960, 270, ink);
        rect.set(current().bounds);
        rect.inset(-6, -6);
        rect.intersect(1, 1, 959, 539);
        ink.setColor((accent & 0x00ffffff) | 0x14000000);
        c.drawRoundRect(rect, 10, 10, ink);
        ink.setColor(accent);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(2);
        c.drawRoundRect(rect, 10, 10, ink);
        ink.setStyle(Paint.Style.FILL);

        String keys = mode == 0 ? "OK режим  ·  Назад сохранить" : "OK режим  ·  Назад к выбору";
        ink.setTextSize(12);
        float width = ink.measureText(label) + ink.measureText(hint) + ink.measureText(keys);
        for (String m : MODES) width += ink.measureText(m);
        float spaces = 3 * 23 + 3 * 12 + 32;
        float factor = Math.min(1, (930 - spaces) / width);
        ink.setTextSize(12 * factor);
        float half = (width * factor + spaces) * .5f;
        rect.set(480 - half, 3, 480 + half, 31);
        ink.setColor(0xf3090e16);
        c.drawRoundRect(rect, 14, 14, ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(.6f);
        ink.setColor(0x4cdae6fa);
        c.drawRoundRect(rect, 14, 14, ink);
        ink.setStyle(Paint.Style.FILL);
        float x = divider(c, text(c, label, rect.left + 16, accent));
        for (int i = 0; i < MODES.length; i++) {
            if (i != 0) x += 12;
            x = text(c, MODES[i], x, i == mode ? 0xffffda64 : 0xff9ca7b6);
        }
        x = divider(c, text(c, hint, divider(c, x), Color.WHITE));
        text(c, keys, x, 0xffcbd3df);
    }
}
