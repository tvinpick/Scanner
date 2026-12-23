package app.aurora.tv;

import android.content.SharedPreferences;
import android.graphics.RectF;
import android.view.View;

/** All members are siblings. Only their untransformed layout defines the common pivot. */
final class Widget {
    final String id, name;
    final View[] members;
    final RectF bounds = new RectF();
    private final RectF base = new RectF();
    final boolean required;
    int dx, dy, size, alpha;
    boolean hidden;
    private float appliedX, appliedY;
    float anchorX, anchorY;

    /** Новые виджеты появляются выключенными: их включают в меню «Вид». */
    static final java.util.List<String> OPTIONAL = java.util.Arrays.asList("forecast", "notes", "countdown");

    Widget(String id, String name, View... members) {
        this.id = id;
        this.name = name;
        this.members = members;
        required = id.equals("tiles");
    }

    private static int percent(String value, int min, int max) {
        float parsed = Float.parseFloat(value);
        if (!Float.isFinite(parsed)) throw new NumberFormatException();
        return Math.max(min, Math.min(max, Math.round(100 * parsed)));
    }

    void load(SharedPreferences prefs) {
        dx = dy = 0;
        size = alpha = 100;
        hidden = false;
        String key = "lay_" + id;
        if (!prefs.contains(key)) {
            // Previous releases stored offsets per drawing, with separate Wi-Fi and USB icons.
            String old =
                    "layout."
                            + (id.equals("network") ? "wifi" : id.equals("menu") ? "settings" : id)
                            + ".";
            dx = prefs.getInt(old + "x", 0);
            dy = prefs.getInt(old + "y", 0);
            size = Math.max(50, Math.min(200, prefs.getInt(old + "size", 100)));
            alpha = Math.max(10, Math.min(100, prefs.getInt(old + "alpha", 100)));
            hidden = !required && prefs.getBoolean(old + "hidden", OPTIONAL.contains(id));
            return;
        }
        try {
            String[] values = prefs.getString(key, "").split(",", -1);
            if (values.length != 5) return;
            int x = Integer.parseInt(values[0]), y = Integer.parseInt(values[1]);
            int s = percent(values[2], 50, 200), a = percent(values[3], 10, 100);
            dx = x;
            dy = y;
            size = s;
            alpha = a;
            hidden = !required && ("0".equals(values[4]) || "false".equalsIgnoreCase(values[4]));
        } catch (NumberFormatException | ClassCastException ignored) {
            // A malformed record must never prevent access to HOME.
        }
    }

    void save(SharedPreferences.Editor editor) {
        editor.putString(
                "lay_" + id,
                dx
                        + ","
                        + dy
                        + ","
                        + (size / 100f)
                        + ","
                        + (alpha / 100f)
                        + ","
                        + (hidden ? 0 : 1));
    }

    static void reset(SharedPreferences prefs) {
        SharedPreferences.Editor change = prefs.edit();
        for (String key : prefs.getAll().keySet())
            if (key.startsWith("lay_") || key.startsWith("layout.")) change.remove(key);
        change.apply();
    }

    boolean available() {
        for (View member : members) if (member.getVisibility() != View.GONE) return true;
        return false;
    }

    private static float constrain(
            int offset, float center, float half, int edge, float clearance) {
        // A wide ticker or carousel is a viewport. Keep it centered while its content scrolls.
        float margin = Math.min(clearance, Math.max(0, edge * .5f - half));
        float low = (float) Math.ceil(margin + half - center);
        float high = (float) Math.floor(edge - margin - half - center);
        if (low > high) return edge * .5f - center;
        return Math.max(low, Math.min(offset, high));
    }

    void apply(boolean editing, float ux, float uy) {
        base.setEmpty();
        float scale = size / 100f;
        float marginX = 7, marginY = 7;
        for (View v : members) {
            if (v.getVisibility() == View.GONE) continue;
            // Animation padding is screen clearance, outside the editor frame and content pivot.
            base.union(
                    (v.getLeft() + v.getPaddingLeft()) / ux,
                    (v.getTop() + v.getPaddingTop()) / uy,
                    (v.getRight() - v.getPaddingRight()) / ux,
                    (v.getBottom() - v.getPaddingBottom()) / uy);
            // Menu captions can flip sides near the edge. Only tile zoom needs screen clearance.
            if (id.equals("tiles")) {
                marginX = Math.max(marginX, scale * v.getPaddingLeft() / ux);
                marginY = Math.max(marginY, scale * v.getPaddingTop() / uy);
            }
        }
        bounds.setEmpty();
        if (base.isEmpty()) return;
        float x = base.centerX() + anchorX, y = base.centerY() + anchorY;
        float halfW = base.width() * scale / 2, halfH = base.height() * scale / 2;
        appliedX = constrain(dx, x, halfW, 960, marginX);
        appliedY = constrain(dy, y, halfH, 540, marginY);
        bounds.set(
                x + appliedX - halfW,
                y + appliedY - halfH,
                x + appliedX + halfW,
                y + appliedY + halfH);
        for (View v : members) {
            if (v.getVisibility() == View.GONE) continue;
            v.setPivotX(base.centerX() * ux - v.getLeft());
            v.setPivotY(base.centerY() * uy - v.getTop());
            v.setTranslationX((appliedX + anchorX) * ux);
            v.setTranslationY((appliedY + anchorY) * uy);
            v.setScaleX(scale);
            v.setScaleY(scale);
            v.setAlpha(hidden ? (editing ? .18f : 0f) : alpha / 100f);
        }
    }

    void adjust(int mode, int horizontal, int vertical, int repeats, float ux, float uy) {
        if (mode == 1) {
            int step = repeats > 3 ? 24 : 8;
            dx = Math.round(appliedX) + horizontal * step;
            dy = Math.round(appliedY) + vertical * step;
        } else if (mode == 2) {
            size = Math.max(50, Math.min(200, size + 5 * (horizontal - vertical)));
        } else if (mode == 3) {
            if (vertical != 0) hidden = !required && vertical > 0;
            else alpha = Math.max(10, Math.min(100, alpha + 10 * horizontal));
        }
        apply(true, ux, uy);
        if (mode == 1 || mode == 2) {
            dx = Math.round(appliedX);
            dy = Math.round(appliedY);
        }
    }
}
