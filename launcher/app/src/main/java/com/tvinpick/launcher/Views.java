package com.tvinpick.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;


/** Небольшие самодельные элементы экрана. Рисуются только при изменениях, без постоянной анимации. */
final class Views {
    private Views() {}

    // цвета темы оформления; задаются до построения экрана
    static int CYAN = 0xFF3EF2FF, VIOLET = 0xFFA259FF, PINK = 0xFFFF4FD8, LIGHT = 0xFF9FD8FF;

    static final String[] THEMES = {"neon", "gold", "inferno", "ice"};
    static final String[] THEME_NAMES = {"Неон", "Золото", "Инферно", "Лёд"};

    static void theme(String t) {
        switch (t == null ? "" : t) {
            case "gold":    CYAN = 0xFFFFC861; VIOLET = 0xFFFF8A3D; PINK = 0xFFFFE7A8; LIGHT = 0xFFFFE2A6; break;
            case "inferno": CYAN = 0xFFFF4A3D; VIOLET = 0xFFB3122E; PINK = 0xFFFF9A5C; LIGHT = 0xFFFFB3A0; break;
            case "ice":     CYAN = 0xFFA8E8FF; VIOLET = 0xFF5B8CFF; PINK = 0xFFE0F7FF; LIGHT = 0xFFD5F2FF; break;
            default:        CYAN = 0xFF3EF2FF; VIOLET = 0xFFA259FF; PINK = 0xFFFF4FD8; LIGHT = 0xFF9FD8FF;
        }
    }

    /** Цвет темы с заданной прозрачностью (0..255). */
    static int a(int alpha, int color) {
        return (alpha << 24) | (color & 0xFFFFFF);
    }

    /** Неоновая рамка вокруг выбранной плитки. Рисуется один раз, не анимируется. */
    static final class NeonFrame extends View {
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
                inner = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF(), innerBox = new RectF();
        private final float d, inset, radius;

        NeonFrame(Context c, float insetPx, float radiusPx) {
            super(c);
            d = getResources().getDisplayMetrics().density;
            inset = insetPx;
            radius = radiusPx;
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeWidth(3 * d);
            glow.setShadowLayer(10 * d, 0, 0, a(0xCC, CYAN));
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(3 * d);
            inner.setStyle(Paint.Style.STROKE);
            inner.setStrokeWidth(1.5f * d);
            inner.setColor(0xE6FFFFFF);
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            float o = inset - 3 * d;
            box.set(o, o, w - o, h - o);
            innerBox.set(inset, inset, w - inset, h - inset);
            LinearGradient g = new LinearGradient(box.left, box.top, box.right, box.bottom,
                    new int[]{CYAN, VIOLET, PINK, CYAN}, null, Shader.TileMode.CLAMP);
            line.setShader(g);
            glow.setShader(g);
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawRoundRect(box, radius + 3 * d, radius + 3 * d, glow);
            c.drawRoundRect(box, radius + 3 * d, radius + 3 * d, line);
            c.drawRoundRect(innerBox, radius, radius, inner);
        }
    }

    /** Столбики эквалайзера у «сейчас играет». Перерисовываются только при новом уровне. */
    static final class EqBars extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] h = new float[4];
        private final java.util.Random rnd = new java.util.Random();

        EqBars(Context c) {
            super(c);
        }

        void setLevel(float level) {
            for (int i = 0; i < h.length; i++) {
                float target = level <= 0 ? 0.12f : Math.min(1f, level * (0.55f + rnd.nextFloat() * 0.7f));
                h[i] = h[i] * 0.4f + target * 0.6f;
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), ht = getHeight(), bw = w / (h.length * 1.6f);
            p.setColor(CYAN);
            for (int i = 0; i < h.length; i++) {
                float bh = Math.max(ht * 0.12f, ht * h[i]);
                float x = i * bw * 1.6f;
                c.drawRoundRect(x, ht - bh, x + bw, ht, bw / 2, bw / 2, p);
            }
        }
    }
}
