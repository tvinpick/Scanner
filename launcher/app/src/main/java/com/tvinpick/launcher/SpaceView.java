package com.tvinpick.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Choreographer;
import android.view.View;

import java.util.Random;

/**
 * Живые космические фоны. Рисуется в логических координатах 960×540 и масштабируется на экран.
 * Кадры идут только когда фон живой и главный экран виден, не чаще 30 в секунду.
 */
final class SpaceView extends View implements Choreographer.FrameCallback {
    static final float W = 960f, H = 540f;

    private String mode = "none";
    private boolean running;
    private long lastFrame;
    private float dt = 33f, steer, steerTarget, warp, pulse;
    private final long born = System.nanoTime();
    private final Random rnd = new Random(7);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            bmp = new Paint(Paint.FILTER_BITMAP_FLAG);

    // звёзды в 3D
    private static final int N = 260;
    private final float[] sx = new float[N], sy = new float[N], sz = new float[N];
    // неподвижные мерцающие звёзды
    private static final int M = 160;
    private final float[] kx = new float[M], ky = new float[M], kr = new float[M], kp = new float[M];

    // synthwave
    private Bitmap sun;
    private Paint sky, ground, sunGlow, grid, gridGlow, mount;
    private Path mountains;
    // туманность
    private Bitmap neb;
    // чёрная дыра
    private static final int D = 900, F = 90;
    private final float[] dr = new float[D], da = new float[D], fr = new float[F], fa = new float[F], fallPts = new float[F * 2];
    private final float[][] back = new float[4][D * 2], front = new float[4][D * 2];
    private final int[] backN = new int[4], frontN = new int[4];
    private final Paint[] hot = new Paint[4];
    private Paint ringGlow, ring, fall;
    private final RectF oval = new RectF();
    // метеоры
    private boolean meteor;
    private float mx, my, mvx, mvy;
    private float metT0, nextMet = 2000;

    SpaceView(Context c) {
        super(c);
        for (int i = 0; i < N; i++) resetStar(i, rnd.nextFloat() * 1000f);
        for (int i = 0; i < M; i++) {
            kx[i] = rnd.nextFloat() * W;
            ky[i] = rnd.nextFloat() * H;
            kr[i] = rnd.nextFloat() * 1.3f + 0.3f;
            kp[i] = rnd.nextFloat() * 6f;
        }
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    private void resetStar(int i, float z) {
        sx[i] = rnd.nextFloat() * 2f - 1f;
        sy[i] = rnd.nextFloat() * 2f - 1f;
        sz[i] = z;
    }

    static boolean isLive(String m) {
        return "stars".equals(m) || "synth".equals(m) || "nebula".equals(m) || "hole".equals(m) || "meteors".equals(m);
    }

    void setMode(String m) {
        mode = m;
        if ("synth".equals(m)) buildSynth();
        if ("nebula".equals(m)) buildNebula();
        if ("hole".equals(m)) buildHole();
        setVisibility(isLive(m) ? VISIBLE : GONE);
        invalidate();
    }

    void setRunning(boolean r) {
        r = r && isLive(mode);
        if (running == r) return;
        running = r;
        if (r) {
            lastFrame = 0;
            Choreographer.getInstance().postFrameCallback(this);
        } else {
            Choreographer.getInstance().removeFrameCallback(this);
        }
    }

    /** Поток звёзд слегка поворачивает за пультом. */
    void steer(float dir) { steerTarget = dir; }

    /** Ускорение для гиперпрыжка. */
    void boost() { warp = 1f; }

    /** Пульс под музыку: 0..1, плавно затухает сам. */
    void pulse(float level) { pulse = Math.max(pulse, Math.min(1f, level)); }

    @Override
    public void doFrame(long t) {
        if (!running) return;
        if (lastFrame == 0 || t - lastFrame >= 33_000_000L) {
            dt = lastFrame == 0 ? 33f : Math.min(100f, (t - lastFrame) / 1_000_000f);
            lastFrame = t;
            steer += (steerTarget - steer) * 0.08f;
            steerTarget *= 0.92f;
            warp *= 0.9f;
            pulse *= 0.82f;
            invalidate();
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        setRunning(false);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float t = (System.nanoTime() - born) / 1_000_000f;
        c.save();
        c.scale(getWidth() / W, getHeight() / H);
        switch (mode) {
            case "stars": c.drawColor(0xFF02030A); stars3d(c, 4f, 1f); break;
            case "synth": synth(c, t); break;
            case "nebula": nebula(c, t); break;
            case "hole": hole(c, t); break;
            case "meteors": meteors(c, t); break;
            default: break;
        }
        if (pulse > 0.03f) c.drawColor(Views.a((int) (pulse * 38), Views.CYAN)); // мягкая подсветка в такт
        c.restore();
    }

    // ---------- звёзды ----------

    private void stars3d(Canvas c, float speed, float alpha) {
        float sp = speed * (1f + warp * 30f + pulse * 4f), cx = 480f, cy = 270f;
        boolean streak = warp > 0.05f;
        for (int i = 0; i < N; i++) {
            float pz = sz[i];
            sz[i] -= sp;
            if (sz[i] < 1f) { resetStar(i, 1000f); continue; }
            float k = 300f / sz[i], k0 = 300f / pz, sh = steer * 160f * (1f - sz[i] / 1000f);
            float px = cx + sx[i] * cx * k + sh, py = cy + sy[i] * cy * k;
            if (px < 0 || px > W || py < 0 || py > H) continue;
            float a = (1f - sz[i] / 1000f) * alpha, r = Math.max(0.5f, 2.2f - sz[i] / 450f) * (1f + pulse * 0.7f);
            int col = Color.argb((int) (a * 255), 200, 240, 255);
            if (streak) {
                line.setColor(col);
                line.setStrokeWidth(r);
                c.drawLine(cx + sx[i] * cx * k0 + sh, cy + sy[i] * cy * k0, px, py, line);
            } else {
                p.setColor(col);
                c.drawCircle(px, py, r, p);
            }
        }
    }

    private void skyStars(Canvas c, float t, float maxY, float a) {
        for (int i = 0; i < M; i++) {
            if (ky[i] > maxY) continue;
            float al = (0.35f + 0.35f * (float) Math.sin(t / 700f + kp[i])) * a;
            p.setColor(Color.argb((int) (Math.max(0f, al) * 255), 255, 255, 255));
            float x = kx[i] + steer * 8f;
            c.drawRect(x, ky[i], x + kr[i], ky[i] + kr[i], p);
        }
    }

    // ---------- synthwave ----------

    private void buildSynth() {
        if (sun != null) return;
        float hz = 318f;
        sun = Bitmap.createBitmap(260, 260, Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(sun);
        Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
        sp.setShader(new LinearGradient(0, 20, 0, 240, new int[]{0xFFFFE066, 0xFFFF8A3D, 0xFFFF2975}, null, Shader.TileMode.CLAMP));
        sc.drawCircle(130, 130, 110, sp);
        Paint clear = new Paint();
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        for (int i = 0; i < 7; i++) {
            float y = 140 + i * 15, h = 2 + i * 1.6f;
            sc.drawRect(0, y, 260, y + h, clear);
        }
        sky = new Paint();
        sky.setShader(new LinearGradient(0, 0, 0, hz, new int[]{0xFF07011A, 0xFF2A0845, 0xFF6A0F5E}, new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        ground = new Paint();
        ground.setShader(new LinearGradient(0, hz, 0, H, 0xFF2B0638, 0xFF0A0014, Shader.TileMode.CLAMP));
        sunGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
        sunGlow.setShader(new RadialGradient(480, hz - 70, 200, 0x99FF2975, 0x00FF2975, Shader.TileMode.CLAMP));
        mount = new Paint(Paint.ANTI_ALIAS_FLAG);
        mount.setColor(0xFF1A0530);
        mountains = new Path();
        float[][] pts = {{0, hz - 30}, {90, hz - 70}, {170, hz - 25}, {260, hz - 85}, {330, hz - 20}, {620, hz - 20},
                {700, hz - 75}, {790, hz - 30}, {870, hz - 90}, {960, hz - 40}, {960, hz}};
        mountains.moveTo(0, hz);
        for (float[] q : pts) mountains.lineTo(q[0], q[1]);
        mountains.close();
        grid = new Paint(Paint.ANTI_ALIAS_FLAG);
        grid.setColor(0xFFFF3CC8);
        grid.setStrokeWidth(1.4f);
        gridGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridGlow.setColor(0xFFFF3CC8);
        gridGlow.setStrokeWidth(5f);
    }

    private void synth(Canvas c, float t) {
        float hz = 318f, vx = 480f + steer * 40f;
        c.drawRect(0, 0, W, hz, sky);
        skyStars(c, t, hz - 80f, 0.8f);
        c.save();
        c.translate(vx - 480f, 0);
        c.drawCircle(480, hz - 70, 200, sunGlow);
        c.drawBitmap(sun, 480 - 130, hz - 200, bmp);
        c.restore();
        c.drawPath(mountains, mount);
        c.drawRect(0, hz, W, H, ground);
        float off = ((t / 1000f) * (0.9f + warp * 12f)) % 1f;
        for (int k = 0; k < 18; k++) {
            float d = 1f + (k - off) * 0.55f;
            if (d <= 0.2f) continue;
            float y = hz + (H - hz) * (0.9f / d);
            if (y > H) continue;
            float a = Math.min(1f, (y - hz) / 60f);
            gridGlow.setAlpha((int) (40 * a));
            grid.setAlpha((int) (190 * a));
            c.drawLine(0, y, W, y, gridGlow);
            c.drawLine(0, y, W, y, grid);
        }
        gridGlow.setAlpha(40);
        grid.setAlpha(190);
        for (int i = -16; i <= 16; i++) {
            c.drawLine(vx + i * 14, hz, vx + i * 130, H, gridGlow);
            c.drawLine(vx + i * 14, hz, vx + i * 130, H, grid);
        }
    }

    // ---------- туманность ----------

    private void buildNebula() {
        if (neb != null) return;
        neb = Bitmap.createBitmap(650, 400, Bitmap.Config.ARGB_8888);
        Canvas nc = new Canvas(neb);
        Paint np = new Paint(Paint.ANTI_ALIAS_FLAG);
        np.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        int[] cols = {0x7828DC, 0x285AFF, 0xFF3CAA, 0x00C8DC, 0xA03CFF};
        Random r = new Random(11);
        for (int i = 0; i < 46; i++) {
            float x = (200 + r.nextFloat() * 900) / 2f, y = (150 + r.nextFloat() * 500) / 2f, rad = (80 + r.nextFloat() * 220) / 2f;
            int col = cols[i % cols.length];
            np.setShader(new RadialGradient(x, y, rad, 0x38000000 | col, col, Shader.TileMode.CLAMP));
            nc.drawCircle(x, y, rad, np);
        }
    }

    private void nebula(Canvas c, float t) {
        c.drawColor(0xFF03020A);
        float a = t / 26000f, s = 1.05f + 0.04f * (float) Math.sin(a);
        c.save();
        c.translate(480f + steer * 30f, 270f);
        c.rotate((float) Math.toDegrees(Math.sin(a * 0.7f) * 0.08f));
        c.scale(s * 2f, s * 2f);
        c.drawBitmap(neb, -325f, -200f, bmp);
        c.restore();
        stars3d(c, 1.6f, 0.9f);
    }

    // ---------- чёрная дыра ----------

    private void buildHole() {
        if (ring != null) return;
        for (int i = 0; i < D; i++) {
            dr[i] = 56f + (float) Math.pow(rnd.nextFloat(), 1.6) * 150f;
            da[i] = rnd.nextFloat() * 7f;
        }
        for (int i = 0; i < F; i++) {
            fr[i] = 200f + rnd.nextFloat() * 260f;
            fa[i] = rnd.nextFloat() * 7f;
        }
        for (int b = 0; b < 4; b++) {
            float h = (b + 0.5f) / 4f;
            hot[b] = new Paint();
            hot[b].setStrokeWidth(2f);
            hot[b].setStrokeCap(Paint.Cap.SQUARE);
            hot[b].setColor(Color.argb((int) ((0.25f + h * 0.6f) * 255), 255, (int) (150 + h * 100), (int) (60 + h * 140)));
        }
        ringGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
        ringGlow.setStyle(Paint.Style.STROKE);
        ringGlow.setStrokeWidth(12f);
        ringGlow.setColor(0x40FFB04D);
        ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3f);
        ring.setColor(0xE6FFC878);
        fall = new Paint();
        fall.setStrokeWidth(1.5f);
        fall.setColor(0x99C8DCFF);
    }

    private void hole(Canvas c, float t) {
        c.drawColor(0xFF020108);
        skyStars(c, t, H, 0.7f);
        float cx = 770f + steer * 25f, cy = 215f, rh = 44f, tilt = 0.26f;
        float[] fp = fallPts;
        int fn = 0;
        for (int i = 0; i < F; i++) {
            fa[i] += dt * 0.00009f * 300f / fr[i];
            fr[i] -= dt * 0.02f * (1f + warp * 20f);
            if (fr[i] < rh) fr[i] = 200f + rnd.nextFloat() * 260f;
            fp[fn++] = cx + (float) Math.cos(fa[i]) * fr[i];
            fp[fn++] = cy + (float) Math.sin(fa[i]) * fr[i] * 0.55f;
        }
        c.drawPoints(fp, 0, fn, fall);
        for (int b = 0; b < 4; b++) { backN[b] = 0; frontN[b] = 0; }
        for (int i = 0; i < D; i++) {
            da[i] += dt * 0.0014f * (float) Math.pow(64f / dr[i], 1.5);
            float s = (float) Math.sin(da[i]);
            float x = cx + (float) Math.cos(da[i]) * dr[i], y = cy + s * dr[i] * tilt;
            float h = 1f - (dr[i] - 56f) / 150f;
            int b = Math.max(0, Math.min(3, (int) (h * 4f)));
            if (s < 0) { back[b][backN[b]++] = x; back[b][backN[b]++] = y; }
            else { front[b][frontN[b]++] = x; front[b][frontN[b]++] = y; }
        }
        for (int b = 0; b < 4; b++) c.drawPoints(back[b], 0, backN[b], hot[b]);
        oval.set(cx - rh * 1.35f, cy - rh * 1.25f, cx + rh * 1.35f, cy + rh * 1.25f);
        c.drawOval(oval, ringGlow);
        c.drawOval(oval, ring);
        p.setColor(0xFF000000);
        c.drawCircle(cx, cy, rh, p);
        for (int b = 0; b < 4; b++) c.drawPoints(front[b], 0, frontN[b], hot[b]);
    }

    // ---------- метеоры поверх статичного сияния ----------

    private void meteors(Canvas c, float t) {
        if (!meteor && t > nextMet) {
            meteor = true;
            mx = 200 + rnd.nextFloat() * 700;
            my = -20;
            mvx = -(4 + rnd.nextFloat() * 3);
            mvy = 3 + rnd.nextFloat() * 2;
            metT0 = t;
        }
        if (!meteor) return;
        float k = (t - metT0) / 33f, x = mx + mvx * k * 3, y = my + mvy * k * 3;
        float tx = x - mvx * 30, ty = y - mvy * 30;
        line.setShader(new LinearGradient(x, y, tx, ty, 0xF2FFFFFF, 0x0078DCFF, Shader.TileMode.CLAMP));
        line.setStrokeWidth(2f);
        c.drawLine(x, y, tx, ty, line);
        line.setShader(null);
        if (y > H * 0.8f || x < -50) {
            meteor = false;
            nextMet = t + 3000 + rnd.nextFloat() * 5000;
        }
    }
}
