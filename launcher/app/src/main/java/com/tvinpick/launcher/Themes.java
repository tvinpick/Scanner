package com.tvinpick.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.View;

import java.util.Random;

/** Темы оформления: фон, цвета и шрифт часов, плюс «живое» движение фона. */
final class Themes {
    private Themes() {}

    static final class Def {
        final String id, name;
        final int bg, cyan, violet, pink, light;
        final boolean condensed;
        final String fx; // leaves, embers, dust, sweep, sweepdust, drift, breathe, pulse, pulsedust

        Def(String id, String name, int bg, int cyan, int violet, int pink, int light, boolean condensed, String fx) {
            this.id = id; this.name = name; this.bg = bg;
            this.cyan = cyan; this.violet = violet; this.pink = pink; this.light = light;
            this.condensed = condensed; this.fx = fx;
        }
    }

    static final Def[] ALL = {
        new Def("room", "Туман и камень", R.drawable.theme_room, 0xFFC27BC0, 0xFF8A3A7E, 0xFFE0A8D8, 0xFFEAD5E8, false, "leaves"),
        new Def("obsidian", "Обсидиан", R.drawable.theme_obsidian, 0xFFDCE6F2, 0xFF8A97A8, 0xFFFFFFFF, 0xFFEEF4FA, false, "sweep"),
        new Def("carbon", "Карбон", R.drawable.theme_carbon, 0xFFFF2B2B, 0xFF9A1010, 0xFFFF7A6A, 0xFFFFC2BC, true, "sweep"),
        new Def("steel", "Сталь", R.drawable.theme_steel, 0xFF9FC3FF, 0xFF4A6A9A, 0xFFE0ECFF, 0xFFD5E4FF, true, "sweep"),
        new Def("magma", "Магма", R.drawable.theme_magma, 0xFFFF7A2A, 0xFFC0300A, 0xFFFFC070, 0xFFFFD2A8, true, "embers"),
        new Def("concrete", "Бетон", R.drawable.theme_concrete, 0xFFFFB020, 0xFF8A6A20, 0xFFFFE08A, 0xFFFFE3A8, true, "sweepdust"),
        new Def("facet", "Грань", R.drawable.theme_facet, 0xFFB6FF3C, 0xFF4A7A10, 0xFFE2FFA8, 0xFFE4FFB8, true, "sweep"),
        new Def("wave", "Волна", R.drawable.theme_wave, 0xFFB08CFF, 0xFF6A4ACF, 0xFFE8DCFF, 0xFFE3D8FF, false, "drift"),
        new Def("silk", "Шёлк", R.drawable.theme_silk, 0xFFFF5A72, 0xFF9A1A30, 0xFFFFB0BD, 0xFFFFD0D8, false, "breathe"),
        new Def("halo", "Ореол", R.drawable.theme_halo, 0xFFFFC861, 0xFFB07A20, 0xFFFFE7A8, 0xFFFFE6B8, false, "pulsedust"),
    };

    static Def find(String id) {
        if (id == null) return null;
        for (Def d : ALL) if (d.id.equals(id)) return d;
        return null;
    }

    /** Цвета темы — до построения экрана. Возвращает тему или null для прежних цветовых схем. */
    static Def apply(String id) {
        Def d = find(id);
        if (d == null) { Views.theme(id); return null; }
        Views.CYAN = d.cyan;
        Views.VIOLET = d.violet;
        Views.PINK = d.pink;
        Views.LIGHT = d.light;
        return d;
    }

    // ---------- движение поверх фона ----------

    static final class Fx extends View implements Choreographer.FrameCallback {
        private static final int LEAF = 0, EMBER = 1, DUST = 2;
        private float[] px, py, pv, pa, pb, pr, prot, pvr;
        private int[] kind, sprite;
        private int n;
        private boolean sweep, running;
        private long last, t0;
        private final Random rnd = new Random();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG), band = new Paint();
        private final Bitmap[] leaves = new Bitmap[4];
        private final float d;

        Fx(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            glow.setMaskFilter(new BlurMaskFilter(4 * d, BlurMaskFilter.Blur.NORMAL));
            band.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
            float[] size = {6, 9, 12, 16};
            float[] blur = {0, 0, 4, 6};
            int[] colr = {0xFF8A3A7E, 0xFF9B4A8E, 0xFF7A3373, 0xFF6A2C62};
            for (int i = 0; i < 4; i++) leaves[i] = leaf(size[i] * d, blur[i] * d, colr[i]);
            setVisibility(GONE);
        }

        private static Bitmap leaf(float r, float blur, int color) {
            int m = (int) Math.ceil(r * 2 + blur * 4 + 4);
            Bitmap b = Bitmap.createBitmap(m, m, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setColor(color);
            if (blur > 0) q.setMaskFilter(new BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL));
            c.drawOval(new RectF(m / 2f - r, m / 2f - r * 0.55f, m / 2f + r, m / 2f + r * 0.55f), q);
            return b;
        }

        /** fx из Def. Пусто — эффекта нет, вид прячется. */
        void setFx(String fx) {
            boolean leavesOn = "leaves".equals(fx), embers = "embers".equals(fx);
            boolean dust = "sweepdust".equals(fx) || "pulsedust".equals(fx);
            sweep = fx != null && fx.startsWith("sweep");
            n = leavesOn ? 70 : embers ? 55 : dust ? 45 : 0;
            px = new float[n]; py = new float[n]; pv = new float[n]; pa = new float[n];
            pb = new float[n]; pr = new float[n]; prot = new float[n]; pvr = new float[n];
            kind = new int[n]; sprite = new int[n];
            for (int i = 0; i < n; i++) {
                kind[i] = leavesOn ? LEAF : embers ? EMBER : DUST;
                px[i] = rnd.nextFloat();
                py[i] = embers ? 1 + rnd.nextFloat() : rnd.nextFloat();
                pv[i] = leavesOn ? 6 + rnd.nextFloat() * 16 : embers ? 12 + rnd.nextFloat() * 30 : (rnd.nextFloat() - 0.5f) * 4;
                pa[i] = leavesOn ? 10 + rnd.nextFloat() * 30 : (rnd.nextFloat() - 0.5f) * 3;
                pb[i] = rnd.nextFloat() * 7;
                pr[i] = embers ? 0.8f + rnd.nextFloat() * 1.8f : 0.6f + rnd.nextFloat() * 1.4f;
                prot[i] = rnd.nextFloat() * 7;
                pvr[i] = (rnd.nextFloat() - 0.5f) * 1.2f;
                sprite[i] = rnd.nextInt(4);
            }
            boolean any = n > 0 || sweep;
            setVisibility(any ? VISIBLE : GONE);
            if (!any) setRunning(false);
        }

        void setRunning(boolean on) {
            boolean want = on && getVisibility() == VISIBLE;
            if (want == running) return;
            running = want;
            Choreographer ch = Choreographer.getInstance();
            if (running) { last = 0; t0 = System.nanoTime(); ch.postFrameCallback(this); }
            else ch.removeFrameCallback(this);
        }

        @Override
        public void doFrame(long now) {
            if (!running) return;
            Choreographer.getInstance().postFrameCallback(this);
            if (last != 0 && now - last < 33_000_000L) return; // не чаще 30 кадров/с
            float dt = last == 0 ? 0.033f : Math.min(0.1f, (now - last) / 1e9f);
            last = now;
            step(dt, (now - t0) / 1e9f);
            invalidate();
        }

        private float time;

        private void step(float dt, float t) {
            time = t;
            float w = 960, h = 540; // логические координаты, как в превью
            for (int i = 0; i < n; i++) {
                if (kind[i] == LEAF) {
                    py[i] += pv[i] * dt / h;
                    prot[i] += pvr[i] * dt;
                    if (py[i] > 1.04f) { py[i] = -0.04f; px[i] = rnd.nextFloat(); }
                } else if (kind[i] == EMBER) {
                    py[i] -= pv[i] * dt / h;
                    if (py[i] < -0.02f) { py[i] = 1.02f; px[i] = rnd.nextFloat(); }
                } else {
                    px[i] += pv[i] * dt / w;
                    py[i] += pa[i] * dt / h;
                    if (px[i] < 0) px[i] += 1; if (px[i] > 1) px[i] -= 1;
                    if (py[i] < 0) py[i] += 1; if (py[i] > 1) py[i] -= 1;
                }
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight(), k = W / 960f, t = time;
            for (int i = 0; i < n; i++) {
                if (kind[i] == LEAF) {
                    float x = px[i] * W + (float) Math.sin(t * 0.6 + pb[i]) * pa[i] * k, y = py[i] * H;
                    float fade = py[i] > 0.7f ? Math.max(0, 1 - (py[i] - 0.7f) / 0.22f) : 1;
                    p.setAlpha((int) (217 * fade));
                    Bitmap b = leaves[sprite[i]];
                    c.save();
                    c.translate(x, y);
                    c.rotate((float) Math.toDegrees(prot[i]));
                    c.drawBitmap(b, -b.getWidth() / 2f, -b.getHeight() / 2f, p);
                    c.restore();
                } else if (kind[i] == EMBER) {
                    float x = px[i] * W + (float) Math.sin(t * 1.3 + pb[i]) * 8 * k, y = py[i] * H;
                    float a = (0.4f + 0.6f * Math.abs((float) Math.sin(t * 3 + pb[i]))) * Math.min(1, (1 - py[i]) / 0.22f) * Math.max(0, py[i]);
                    glow.setColor(0xFFFF8A3A);
                    glow.setAlpha((int) (a * 90));
                    c.drawCircle(x, y, pr[i] * 4 * d, glow);
                    p.setColor(0xFFFFA860);
                    p.setAlpha((int) (a * 255));
                    c.drawCircle(x, y, pr[i] * d, p);
                } else {
                    p.setColor(0xFFFFF3DC);
                    p.setAlpha((int) ((0.25f + 0.25f * (float) Math.sin(t * 0.8 + pb[i])) * 255));
                    c.drawCircle(px[i] * W, py[i] * H, pr[i] * d, p);
                }
            }
            p.setAlpha(255);
            if (sweep) {
                float per = 9, ph = (t % per) / per;
                if (ph < 0.35f) {
                    float x = (-500 + ph / 0.35f * 1960) * k, bw = 420 * k;
                    band.setShader(new LinearGradient(x, 0, x + bw, 0, new int[]{0x00FFFFFF, 0x12FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                    c.save();
                    c.skew(-0.45f, 0);
                    c.drawRect(x, 0, x + bw + H * 0.45f, H, band);
                    c.restore();
                }
            }
        }
    }
}
