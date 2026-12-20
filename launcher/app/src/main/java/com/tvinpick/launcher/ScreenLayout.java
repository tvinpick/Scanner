package com.tvinpick.launcher;

import android.content.SharedPreferences;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Расположение элементов главного экрана, заданное в редакторе.
 * Хранится как сдвиг от стандартного места (в dp), масштаб, прозрачность и видимость,
 * поэтому «сбросить» — это просто вернуть нули.
 */
final class ScreenLayout {
    static final class El {
        final String key, name;
        final View[] views;
        final boolean canHide;
        float dx, dy, s = 1f, a = 1f;
        boolean v = true;

        El(String key, String name, boolean canHide, View... views) {
            this.key = key;
            this.name = name;
            this.canHide = canHide;
            this.views = views;
        }

        boolean present() {
            for (View x : views) if (x.getVisibility() != View.GONE) return true;
            return false;
        }

        float alpha(boolean editing) {
            if (!v) return editing ? 0.18f : 0f;
            return a;
        }
    }

    final List<El> els = new ArrayList<>();
    private final SharedPreferences prefs;
    private final float dp;

    ScreenLayout(SharedPreferences prefs, float dp) {
        this.prefs = prefs;
        this.dp = dp;
    }

    El add(String key, String name, boolean canHide, View... views) {
        El e = new El(key, name, canHide, views);
        String raw = prefs.getString("lay_" + key, null);
        if (raw != null) {
            try {
                String[] p = raw.split(",");
                e.dx = Float.parseFloat(p[0]);
                e.dy = Float.parseFloat(p[1]);
                e.s = clamp(Float.parseFloat(p[2]), 0.5f, 2f);
                e.a = clamp(Float.parseFloat(p[3]), 0.1f, 1f);
                e.v = !e.canHide || "1".equals(p[4]);
            } catch (Exception ignored) {
                // испорченная запись — остаётся стандартное расположение
            }
        }
        els.add(e);
        return e;
    }

    void save(El e) {
        prefs.edit().putString("lay_" + e.key, e.dx + "," + e.dy + "," + e.s + "," + e.a + "," + (e.v ? 1 : 0)).apply();
    }

    void reset() {
        SharedPreferences.Editor ed = prefs.edit();
        for (El e : els) {
            e.dx = e.dy = 0;
            e.s = e.a = 1f;
            e.v = true;
            ed.remove("lay_" + e.key);
        }
        ed.apply();
    }

    void apply(El e, boolean editing) {
        groupPivot(e);
        for (View x : e.views) {
            x.animate().cancel();
            x.setTranslationX(e.dx * dp);
            x.setTranslationY(e.dy * dp);
            x.setScaleX(e.s);
            x.setScaleY(e.s);
            x.setAlpha(e.alpha(editing));
        }
    }

    /**
     * Элемент из нескольких частей (название плитки + карусель) масштабируется вокруг общего центра,
     * иначе каждая часть сжимается к своей середине и они разъезжаются.
     */
    private void groupPivot(El e) {
        if (e.views.length < 2) return;
        float l = Float.MAX_VALUE, t = Float.MAX_VALUE, r = -Float.MAX_VALUE, b = -Float.MAX_VALUE;
        for (View x : e.views) {
            if (x.getWidth() == 0 && x.getHeight() == 0) continue;
            l = Math.min(l, x.getLeft());
            t = Math.min(t, x.getTop());
            r = Math.max(r, x.getRight());
            b = Math.max(b, x.getBottom());
        }
        if (l > r) return; // ещё не разложено на экране — применится после раскладки
        float cx = (l + r) / 2f, cy = (t + b) / 2f;
        for (View x : e.views) {
            x.setPivotX(cx - x.getLeft());
            x.setPivotY(cy - x.getTop());
        }
    }

    void applyAll(boolean editing) {
        for (El e : els) apply(e, editing);
    }

    El of(View x) {
        for (El e : els) for (View y : e.views) if (y == x) return e;
        return null;
    }

    /** Прозрачность, к которой элемент возвращается после заставки. */
    float alphaOf(View x) {
        El e = of(x);
        return e == null ? 1f : e.alpha(false);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
