package com.tvinpick.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.Choreographer;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.Random;

/** Детали «дорогого» вида: блик, отражение, матовое стекло, цвет приложения, заставка включения. */
final class Premium {
    private Premium() {}

    // ---------- цвет приложения ----------

    /** Самый «живой» цвет картинки: средний среди насыщенных и не тёмных пикселей. */
    static int vibrant(Drawable d, int fallback) {
        if (d == null) return fallback;
        try {
            Bitmap b = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            Drawable copy = d.getConstantState() != null ? d.getConstantState().newDrawable().mutate() : null;
            if (copy != null) {
                copy.setBounds(0, 0, 32, 18);
                copy.draw(c);
            } else {
                android.graphics.Rect old = d.copyBounds(); // без копии — вернуть размеры обратно
                d.setBounds(0, 0, 32, 18);
                d.draw(c);
                d.setBounds(old);
            }
            float[] hsv = new float[3];
            double sx = 0, sy = 0, wsum = 0, vsum = 0;
            for (int y = 0; y < 18; y++) {
                for (int x = 0; x < 32; x++) {
                    int p = b.getPixel(x, y);
                    if (Color.alpha(p) < 128) continue;
                    Color.colorToHSV(p, hsv);
                    if (hsv[1] < 0.35f || hsv[2] < 0.3f) continue;
                    double w = hsv[1] * hsv[2];
                    double a = Math.toRadians(hsv[0]);
                    sx += Math.cos(a) * w;
                    sy += Math.sin(a) * w;
                    wsum += w;
                    vsum += hsv[2] * w;
                }
            }
            b.recycle();
            if (wsum < 8) return fallback; // почти бесцветная картинка
            float hue = (float) ((Math.toDegrees(Math.atan2(sy, sx)) + 360) % 360);
            return Color.HSVToColor(new float[]{hue, 0.78f, (float) Math.max(0.75, vsum / wsum)});
        } catch (Exception e) {
            return fallback;
        }
    }

    // ---------- блик по выбранной плитке ----------

    static final class Sheen extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path band = new Path();
        private float t = -1f;
        private ValueAnimator anim;

        Sheen(Context c) {
            super(c);
        }

        void run() {
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setStartDelay(250);
            anim.setDuration(1100);
            anim.setInterpolator(new DecelerateInterpolator(1.4f));
            anim.addUpdateListener(a -> { t = (float) a.getAnimatedValue(); invalidate(); });
            anim.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { t = -1f; invalidate(); }
            });
            anim.start();
        }

        void stop() {
            if (anim != null) anim.cancel();
            t = -1f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (t < 0) return;
            float w = getWidth(), h = getHeight(), bw = w * 0.35f;
            float x = -bw * 2 + (w + bw * 3) * t;
            band.reset();
            band.moveTo(x, h);
            band.lineTo(x + h * 0.45f, 0);
            band.lineTo(x + h * 0.45f + bw, 0);
            band.lineTo(x + bw, h);
            band.close();
            p.setShader(new LinearGradient(x, 0, x + bw + h * 0.45f, 0,
                    new int[]{0x00FFFFFF, 0x38FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.drawPath(band, p);
        }
    }

    // ---------- отражение плитки на «полу» ----------

    static final class Reflection extends View {
        private final View src;
        private Bitmap cache;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);

        Reflection(Context c, View src) {
            super(c);
            this.src = src;
        }

        /** Сбросить картинку, если плитка изменилась. */
        void refresh() {
            cache = null;
            invalidate();
        }

        private Bitmap build(int w, int h) {
            int sw = src.getWidth(), sh = src.getHeight();
            if (sw == 0 || sh == 0 || w == 0 || h == 0) return null;
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            float rad = 18 * getResources().getDisplayMetrics().density;
            Path corner = new Path();
            c.save();
            c.translate(0, sh);
            c.scale(1f, -1f);
            corner.addRoundRect(0, 0, sw, sh, rad, rad, Path.Direction.CW);
            c.clipPath(corner);
            try { src.draw(c); } catch (Exception e) { return null; }
            c.restore();
            Paint mask = new Paint();
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            mask.setShader(new LinearGradient(0, 0, 0, h, new int[]{0x2EFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.9f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, mask);
            return b;
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            cache = null;
        }

        @Override
        protected void onDraw(Canvas c) {
            if (cache == null) cache = build(getWidth(), getHeight());
            if (cache == null) { postInvalidateDelayed(300); return; } // плитка ещё не разложена
            c.drawBitmap(cache, 0, 0, p);
        }
    }

    // ---------- матовое стекло ----------

    /** Уменьшенный и размытый снимок экрана: фон для стеклянных панелей. */
    static Bitmap snapshot(View root, View video, Bitmap videoFrame) {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0) return null;
        int k = 10, bw = Math.max(1, w / k), bh = Math.max(1, h / k);
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(1f / k, 1f / k);
        if (videoFrame != null) c.drawBitmap(videoFrame, null, new RectF(0, 0, w, h), new Paint(Paint.FILTER_BITMAP_FLAG));
        try {
            root.draw(c);
        } catch (Exception e) {
            return null;
        }
        boxBlur(b, 2);
        boxBlur(b, 2);
        boxBlur(b, 2);
        return b;
    }

    private static void boxBlur(Bitmap b, int r) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h], out = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int pass = 0; pass < 2; pass++) {
            boolean horiz = pass == 0;
            int[] src = horiz ? px : out, dst = horiz ? out : px;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int rr = 0, gg = 0, bb = 0, n = 0;
                    for (int d = -r; d <= r; d++) {
                        int xx = horiz ? Math.max(0, Math.min(w - 1, x + d)) : x;
                        int yy = horiz ? y : Math.max(0, Math.min(h - 1, y + d));
                        int p = src[yy * w + xx];
                        rr += (p >> 16) & 0xFF;
                        gg += (p >> 8) & 0xFF;
                        bb += p & 0xFF;
                        n++;
                    }
                    dst[y * w + x] = 0xFF000000 | ((rr / n) << 16) | ((gg / n) << 8) | (bb / n);
                }
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
    }

    /** Фон панели: размытый снимок того, что под ней, плюс тёмная дымка и тонкая кромка. */
    static final class Glass extends Drawable {
        private final View owner, root;
        private final float radius, dp;
        private Bitmap snap;
        private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path clip = new Path();
        private final Matrix m = new Matrix();
        private final int[] a = new int[2], b = new int[2];

        Glass(View owner, View root, float radiusPx, float dp) {
            this.owner = owner;
            this.root = root;
            this.radius = radiusPx;
            this.dp = dp;
            tint.setColor(0x75121620);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(dp);
            edge.setColor(0x1FFFFFFF);
        }

        void setSnapshot(Bitmap s) {
            snap = s;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas c) {
            r.set(getBounds());
            clip.reset();
            clip.addRoundRect(r, radius, radius, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            if (snap != null && root.getWidth() > 0) {
                owner.getLocationInWindow(a);
                root.getLocationInWindow(b);
                float k = (float) root.getWidth() / snap.getWidth();
                float sx = owner.getScaleX() == 0 ? 1 : owner.getScaleX();
                m.reset();
                m.setScale(k / sx, k / sx);
                m.postTranslate(-(a[0] - b[0]) / sx, -(a[1] - b[1]) / sx);
                BitmapShader sh = new BitmapShader(snap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                sh.setLocalMatrix(m);
                bmp.setShader(sh);
                c.drawRect(r, bmp);
            }
            c.drawRect(r, tint);
            c.restore();
            r.inset(dp / 2, dp / 2);
            c.drawRoundRect(r, radius, radius, edge);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    // ---------- заставка включения: звёзды собираются в кольцо (или в твою картинку) ----------

    static final class Intro extends View implements Choreographer.FrameCallback {
        private static final int N = 420;
        private final float[] x0 = new float[N], y0 = new float[N], ang = new float[N], delay = new float[N];
        private final float[] tx = new float[N], ty = new float[N];
        private Path letter;
        private int builtW;
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG),
                text = new Paint(Paint.ANTI_ALIAS_FLAG), img = new Paint(Paint.FILTER_BITMAP_FLAG), bg = new Paint();
        private final Random rnd = new Random();
        private long start;
        private boolean on, uiShown;
        private Bitmap logo;
        private Runnable showUi, done;

        Intro(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            text.setTextAlign(Paint.Align.CENTER);
            text.setLetterSpacing(0.6f);
            setVisibility(GONE);
        }

        void play(Bitmap logo, Runnable showUi, Runnable done) {
            this.logo = logo;
            this.showUi = showUi;
            this.done = done;
            for (int i = 0; i < N; i++) {
                x0[i] = rnd.nextFloat();
                y0[i] = rnd.nextFloat();
                ang[i] = (float) (i * 2 * Math.PI / N);
                delay[i] = rnd.nextFloat() * 0.5f;
            }
            start = 0;
            builtW = 0;
            uiShown = false;
            on = true;
            setVisibility(VISIBLE);
            Choreographer.getInstance().postFrameCallback(this);
        }

        /** Точки, куда летят частицы: равномерно по контуру буквы S (или по кольцу вокруг картинки). */
        private void buildTargets(float w, float h, float cx, float cy, float R) {
            builtW = (int) w;
            if (logo != null) {
                for (int i = 0; i < N; i++) {
                    float rr = R + (i % 3) * 3 * getResources().getDisplayMetrics().density;
                    tx[i] = cx + (float) Math.cos(ang[i]) * rr;
                    ty[i] = cy + (float) Math.sin(ang[i]) * rr;
                }
                letter = null;
                return;
            }
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
            tp.setTextSize(h * 0.56f);
            Path p = new Path();
            tp.getTextPath("S", 0, 1, 0, 0, p);
            RectF b = new RectF();
            p.computeBounds(b, true);
            p.offset(cx - b.centerX(), cy - b.centerY());
            letter = p;
            android.graphics.PathMeasure pm = new android.graphics.PathMeasure(p, false);
            float total = 0;
            do { total += pm.getLength(); } while (pm.nextContour());
            pm = new android.graphics.PathMeasure(p, false);
            float[] pos = new float[2];
            float acc = 0, step = total / N;
            int i = 0;
            do {
                float len = pm.getLength();
                while (i < N && i * step < acc + len) {
                    pm.getPosTan(i * step - acc, pos, null);
                    tx[i] = pos[0];
                    ty[i] = pos[1];
                    i++;
                }
                acc += len;
            } while (pm.nextContour());
            for (; i < N; i++) { tx[i] = cx; ty[i] = cy; }
        }

        void cancel() {
            on = false;
            Choreographer.getInstance().removeFrameCallback(this);
            setVisibility(GONE);
        }

        @Override
        public void doFrame(long t) {
            if (!on) return;
            if (start == 0) start = t;
            float s = (t - start) / 1e9f;
            if (s > 2.6f && !uiShown) { uiShown = true; if (showUi != null) showUi.run(); }
            if (s > 3.5f) {
                cancel();
                if (done != null) done.run();
                return;
            }
            invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (!on || start == 0) return;
            float s = (System.nanoTime() - start) / 1e9f;
            float w = getWidth(), h = getHeight(), d = getResources().getDisplayMetrics().density;
            float fade = s > 2.6f ? Math.max(0f, 1f - (s - 2.6f) / 0.8f) : 1f;
            bg.setColor(Color.argb((int) (255 * fade), 0, 0, 0));
            c.drawRect(0, 0, w, h, bg);
            float cx = w / 2, cy = h * 0.47f, R = 95 * d;
            if (logo != null) R = Math.max(logo.getWidth(), logo.getHeight()) / 2f + 18 * d;
            if (builtW != (int) w) buildTargets(w, h, cx, cy, R);
            for (int i = 0; i < N; i++) {
                float k = Math.max(0f, Math.min(1f, (s - delay[i]) / 1.4f));
                float e = 1f - (float) Math.pow(1f - k, 4);
                float x = x0[i] * w + (tx[i] - x0[i] * w) * e, y = y0[i] * h + (ty[i] - y0[i] * h) * e;
                float a = Math.min(1f, s * 1.5f) * fade * (0.5f + 0.5f * e);
                dot.setColor(Views.a((int) (a * 255), Views.LIGHT));
                c.drawCircle(x, y, 1.3f * d, dot);
            }
            if (s > 1.6f) {
                float g = Math.min(1f, (s - 1.6f) / 0.4f) * fade;
                ring.setStrokeWidth((logo != null ? 3 : 2.5f) * d);
                ring.setColor(Views.a((int) (g * 255), Views.LIGHT));
                ring.setShadowLayer(13 * d, 0, 0, Views.a((int) (g * 230), Views.CYAN));
                if (logo != null) {
                    c.drawCircle(cx, cy, R, ring);
                    img.setAlpha((int) (g * 255));
                    c.drawBitmap(logo, cx - logo.getWidth() / 2f, cy - logo.getHeight() / 2f, img);
                } else if (letter != null) {
                    c.drawPath(letter, ring); // светящийся контур буквы S
                }
            }
        }
    }
}
