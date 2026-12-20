package com.tvinpick.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.View;

import java.util.Random;

/** Небольшие самодельные элементы экрана. Рисуются только при изменениях, без постоянной анимации. */
final class Views {
    private Views() {}

    static final int CYAN = 0xFF3EF2FF, VIOLET = 0xFFA259FF, PINK = 0xFFFF4FD8;

    /** Кольцо секунд вокруг часов. */
    static final class ClockRing extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), prog = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private float progress;
        private final float d;

        ClockRing(Context c) {
            super(c);
            d = getResources().getDisplayMetrics().density;
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(3 * d);
            track.setColor(0x14FFFFFF);
            prog.setStyle(Paint.Style.STROKE);
            prog.setStrokeWidth(3 * d);
            prog.setStrokeCap(Paint.Cap.ROUND);
            prog.setShadowLayer(4 * d, 0, 0, CYAN);
            setLayerType(LAYER_TYPE_SOFTWARE, null); // нужно для свечения; вид маленький
        }

        void setProgress(float p) {
            progress = p;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            float pad = 6 * d;
            box.set(pad, pad, w - pad, h - pad);
            prog.setShader(new LinearGradient(0, 0, w, 0, CYAN, VIOLET, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawArc(box, 0, 360, false, track);
            if (progress > 0) c.drawArc(box, -90, 360 * progress, false, prog);
        }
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
            glow.setShadowLayer(10 * d, 0, 0, 0xCC3EF2FF);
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

    /** Живой фон «Звёздный поток». Работает только когда включён и экран виден, 30 кадров в секунду. */
    static final class StarsView extends View implements Choreographer.FrameCallback {
        private static final int N = 220;
        private final float[] x = new float[N], y = new float[N], z = new float[N];
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();
        private boolean running;
        private long last;

        StarsView(Context c) {
            super(c);
            for (int i = 0; i < N; i++) reset(i, rnd.nextFloat() * 1000f);
        }

        private void reset(int i, float depth) {
            x[i] = rnd.nextFloat() * 2f - 1f;
            y[i] = rnd.nextFloat() * 2f - 1f;
            z[i] = depth;
        }

        void setRunning(boolean r) {
            if (running == r) return;
            running = r;
            if (r) Choreographer.getInstance().postFrameCallback(this);
            else Choreographer.getInstance().removeFrameCallback(this);
        }

        @Override
        public void doFrame(long t) {
            if (!running) return;
            if (t - last >= 33_000_000L) {
                last = t;
                for (int i = 0; i < N; i++) {
                    z[i] -= 4f;
                    if (z[i] < 1f) reset(i, 1000f);
                }
                invalidate();
            }
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override
        protected void onDraw(Canvas c) {
            c.drawColor(0xFF02030A);
            float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
            float d = getResources().getDisplayMetrics().density;
            for (int i = 0; i < N; i++) {
                float k = 300f / z[i];
                float px = cx + x[i] * cx * k, py = cy + y[i] * cy * k;
                if (px < 0 || px > w || py < 0 || py > h) continue;
                float a = 1f - z[i] / 1000f;
                p.setColor(((int) (a * 255) << 24) | 0x00C8F0FF);
                c.drawCircle(px, py, Math.max(0.6f, 2.4f - z[i] / 420f) * d * 0.8f, p);
            }
        }
    }
}
