package app.aurora.tv;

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
import android.graphics.Typeface;

import java.util.Random;

/**
 * Тематические живые фоны: Космос, Лес, Вода, Гранит, Стекло, Металл, Музыка, Детская.
 * Рисует в координатах 960×540. Всё тяжёлое (текстуры, деревья, пластинка) готовится один раз.
 */
final class LiveScene {
    static final float W = 960, H = 540;
    static final int[] KIDS = {0xffff6b6b, 0xff4dabf7, 0xffffd43b, 0xff51cf66, 0xffcc5de8, 0xffff922b};

    final String kind;
    private final Random rnd = new Random(7);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();

    // общие заготовки
    private Shader sky, sweepShader, glowA, glowB;
    private Bitmap texture;
    private float[] ax, ay, av, ar, aph;
    private int[] al;

    // лес
    private Bitmap[] trees;
    private Shader[] fogs;
    // вода
    private Bitmap caustics;
    private int[] pixels;
    private float[] dist;
    private static final int CW = 96, CH = 54;
    // стекло
    private Shader[] blobs;
    // музыка
    private Bitmap record;
    private final float[] bars = new float[64];
    private float level = .5f;
    // космос: комета
    private float cometX = -1, cometY;
    // детская
    private Path rays;
    private float[] cx, cy, cs, cv;

    // всплески при переходе между плитками
    private static final int MAX = 90;
    private final float[] bx = new float[MAX], by = new float[MAX], bvx = new float[MAX], bvy = new float[MAX],
            bl = new float[MAX], brot = new float[MAX], bvr = new float[MAX];
    private final int[] bc = new int[MAX];
    private int count;

    LiveScene(String kind) {
        this.kind = kind;
        switch (kind) {
            case "space": space(); break;
            case "forest": forest(); break;
            case "water": water(); break;
            case "granite": granite(); break;
            case "glass": glass(); break;
            case "metal": metal(); break;
            case "music": music(); break;
            case "newyear": newyear(); break;
            default: kids();
        }
    }

    private float rand() {
        return rnd.nextFloat();
    }

    private void points(int n) {
        ax = new float[n]; ay = new float[n]; av = new float[n]; ar = new float[n]; aph = new float[n]; al = new int[n];
    }

    // ---------- заготовки ----------

    private void space() {
        sky = new LinearGradient(0, 0, 0, H, 0xff02030c, 0xff060a1c, Shader.TileMode.CLAMP);
        glowA = new RadialGradient(0, 0, 380, 0x385a3cc8, 0, Shader.TileMode.CLAMP);
        glowB = new RadialGradient(0, 0, 360, 0x29148cc8, 0, Shader.TileMode.CLAMP);
        sweepShader = new LinearGradient(0, 0, 140, -35, 0xe6c8faff, 0, Shader.TileMode.CLAMP);
        points(270);
        for (int i = 0; i < 270; i++) {
            al[i] = i / 90;
            ax[i] = rand() * W; ay[i] = rand() * H;
            ar[i] = .4f + al[i] * .5f + rand() * .5f;
        }
    }

    private void forest() {
        sky = new LinearGradient(0, 0, 0, H, new int[] {0xff0f2a2a, 0xff1d3a2c, 0xff08140f}, new float[] {0, .6f, 1}, Shader.TileMode.CLAMP);
        glowA = new RadialGradient(0, 0, 180, 0x59ffecbe, 0, Shader.TileMode.CLAMP);
        glowB = new RadialGradient(0, 0, 8, 0xffffe678, 0x00ffe678, Shader.TileMode.CLAMP);
        float span = W + 220;
        trees = new Bitmap[4];
        fogs = new Shader[4];
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int l = 0; l < 4; l++) {
            int h = 340;
            Bitmap b = Bitmap.createBitmap((int) span, h, Bitmap.Config.ALPHA_8);
            Canvas c = new Canvas(b);
            float base = h;
            for (float x = -40; x < W + 200; x += 18 + rand() * 30) {
                float th = 90 + rand() * 120 + l * 40, tw = 30 + rand() * 30;
                for (int k = -1; k <= 1; k++) tree(c, ink, x + k * span, base, th, tw);
            }
            trees[l] = b;
            fogs[l] = new LinearGradient(0, -80, 0, 0, 0, Color.argb((int) (255 * (.06f + l * .02f)), 160, 190, 170), Shader.TileMode.CLAMP);
        }
        points(40);
        for (int i = 0; i < 40; i++) {
            ax[i] = rand() * W; ay[i] = 200 + rand() * 300; aph[i] = rand() * 7;
            av[i] = (rand() - .5f) * 10; ar[i] = (rand() - .5f) * 6;
        }
    }

    private void tree(Canvas c, Paint ink, float x, float base, float th, float tw) {
        path.reset();
        path.moveTo(x, base);
        for (int k = 0; k < 4; k++) {
            float yy = base - th * (k + 1) / 4, ww = tw * (1 - k * .2f);
            path.lineTo(x - ww / 2, yy + th / 4);
            path.lineTo(x, yy);
        }
        path.lineTo(x + tw * .4f, base);
        path.close();
        c.drawPath(path, ink);
    }

    private void water() {
        caustics = Bitmap.createBitmap(CW, CH, Bitmap.Config.ARGB_8888);
        pixels = new int[CW * CH];
        dist = new float[CW * CH];
        for (int y = 0; y < CH; y++)
            for (int x = 0; x < CW; x++)
                dist[y * CW + x] = (float) Math.hypot(x * 160f / CW - 80, y * 90f / CH - 20);
        sweepShader = new LinearGradient(0, 0, 60, H, 0x1ac8f0ff, 0, Shader.TileMode.CLAMP);
        points(40);
        for (int i = 0; i < 40; i++) {
            ax[i] = rand() * W; ay[i] = rand() * H; ar[i] = 1 + rand() * 4; av[i] = 15 + rand() * 30; aph[i] = rand() * 7;
        }
    }

    private void granite() {
        texture = Bitmap.createBitmap(960, 540, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(texture);
        c.drawColor(0xff232326);
        Paint ink = new Paint();
        for (int i = 0; i < 26000; i++) {
            float v = rand();
            int color =
                    v < .5f ? Color.argb((int) (255 * (.3f + rand() * .5f)), 0, 0, 0)
                            : v < .85f ? Color.argb((int) (255 * (.2f + rand() * .4f)), 140, 135, 130)
                                    : v < .97f ? Color.argb((int) (255 * (.3f + rand() * .5f)), 200, 190, 175)
                                            : 0x99aa3c32;
            ink.setColor(color);
            float s = rand() * 2.6f + .4f, x = rand() * W, y = rand() * H;
            c.drawRect(x, y, x + s, y + s * (.6f + rand()), ink);
        }
        ink.setShader(new RadialGradient(W / 2, H / 2, 620, new int[] {0, 0, 0x99000000}, new float[] {0, .32f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, ink);
        sweepShader = new LinearGradient(0, 0, 300, 0, new int[] {0, 0x1afffaf0, 0}, null, Shader.TileMode.CLAMP);
    }

    private void glass() {
        int[] colors = {0xffff4fb0, 0xffffb84f, 0xff4fd8ff, 0xff8f5bff, 0xff4fffa6};
        blobs = new Shader[5];
        for (int i = 0; i < 5; i++)
            blobs[i] = new RadialGradient(0, 0, 300, (colors[i] & 0xffffff) | 0x88000000, colors[i] & 0xffffff, Shader.TileMode.CLAMP);
        aph = new float[] {0, 2, 4, 1, 3};
    }

    private void metal() {
        texture = Bitmap.createBitmap(960, 540, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(texture);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setShader(new LinearGradient(0, 0, W, H, new int[] {0xff3a4148, 0xff22272c, 0xff14181b}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, ink);
        ink.setShader(null);
        for (int y = 0; y < H; y++) {
            ink.setColor(Color.argb((int) (255 * rand() * .05f), 255, 255, 255));
            c.drawRect(0, y, W, y + 1, ink);
        }
        for (int y : new int[] {180, 360}) {
            ink.setColor(0x99000000);
            c.drawRect(0, y, W, y + 2, ink);
            ink.setColor(0x14ffffff);
            c.drawRect(0, y + 2, W, y + 3, ink);
        }
        for (int y : new int[] {12, 192, 372})
            for (int x = 24; x < W; x += 120) {
                ink.setColor(0xff5b636b);
                c.drawCircle(x, y, 4, ink);
                ink.setColor(0x59ffffff);
                c.drawCircle(x - 1, y - 1, 1.5f, ink);
            }
        sweepShader = new LinearGradient(0, 0, 260, 0, new int[] {0, 0x1fdcebff, 0}, null, Shader.TileMode.CLAMP);
    }

    private void music() {
        glowA = new RadialGradient(0, 0, 420, 0x3dff3d7f, 0x00ff3d7f, Shader.TileMode.CLAMP);
        sweepShader = new LinearGradient(0, H - 120, 0, H, 0xffff3d7f, 0x1aff3d7f, Shader.TileMode.CLAMP);
        record = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(record);
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(4);
        for (int i = 0; i < 34; i++) {
            ink.setColor(i % 2 == 1 ? 0xff141014 : 0xff1d171d);
            c.drawCircle(200, 200, 190 - i * 4, ink);
        }
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(0xffff3d7f);
        c.drawCircle(200, 200, 52, ink);
        ink.setColor(0xff0c0710);
        c.drawCircle(200, 200, 6, ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(40);
        ink.setColor(0x14ffffff);
        c.drawArc(70, 70, 330, 330, (float) Math.toDegrees(-.6), (float) Math.toDegrees(.8), false, ink);
    }

    private void kids() {
        sky = new LinearGradient(0, 0, 0, H, 0xff5cb8f5, 0xffbfe6ff, Shader.TileMode.CLAMP);
        rays = new Path();
        for (int i = 0; i < 12; i++) {
            double a = Math.PI / 6 * i;
            float s = (float) Math.sin(a), co = (float) Math.cos(a);
            rays.moveTo(s * 50, -co * 50);
            rays.lineTo(s * 95 + co * 10, -co * 95 + s * 10);
            rays.lineTo(s * 95 - co * 10, -co * 95 - s * 10);
            rays.close();
        }
        cx = new float[6]; cy = new float[6]; cs = new float[6]; cv = new float[6];
        for (int i = 0; i < 6; i++) {
            cx[i] = rand() * W; cy[i] = 20 + rand() * 60; cs[i] = .5f + rand() * .45f; cv[i] = 6 + rand() * 10;
        }
        points(7);
        for (int i = 0; i < 7; i++) {
            ax[i] = rand() * W; ay[i] = H + rand() * H; al[i] = KIDS[i % 6]; av[i] = 18 + rand() * 14; aph[i] = rand() * 7;
        }
    }

    /** Новый год: картинка с венком рисуется как обычный фон, сверху снег и стрелки. */
    boolean overlay() {
        return "newyear".equals(kind);
    }

    private void newyear() {
        points(150);
        for (int i = 0; i < 150; i++) {
            ax[i] = rand() * W; ay[i] = rand() * H; ar[i] = .8f + rand() * 2.4f; av[i] = 14 + ar[i] * 12; aph[i] = rand() * 7;
        }
    }

    static final float CLOCK_X = 790, CLOCK_Y = 230;

    /** Движение выключено: кадр обновляется раз в минуту. */
    boolean still;

    private void drawNewYear(Canvas c, float t, float dt) {
        p.setColor(0xd0f4f8ff);
        for (int i = 0; i < ax.length; i++) {
            ay[i] += av[i] * dt;
            ax[i] += (float) Math.sin(t * .8f + aph[i]) * 10 * dt;
            if (ay[i] > H + 5) { ay[i] = -5; ax[i] = rand() * W; }
            c.drawCircle(ax[i], ay[i], ar[i], p);
        }
        java.util.Calendar now = java.util.Calendar.getInstance();
        float sec = now.get(java.util.Calendar.SECOND) + now.get(java.util.Calendar.MILLISECOND) / 1000f;
        float min = now.get(java.util.Calendar.MINUTE) + sec / 60;
        float hour = now.get(java.util.Calendar.HOUR) + min / 60;
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStyle(Paint.Style.STROKE);
        hand(c, hour * 30, 52, 6.5f, 0xff2b2825, 12);
        hand(c, min * 6, 78, 4.5f, 0xff2b2825, 14);
        if (!still) hand(c, sec * 6, 84, 1.6f, 0xffa3121c, 20); // без движения секундная стрелка врёт
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xffa3121c);
        c.drawCircle(CLOCK_X, CLOCK_Y, 5, p);
        p.setColor(0xffe9dcc4);
        c.drawCircle(CLOCK_X, CLOCK_Y, 1.8f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void hand(Canvas c, float degrees, float length, float width, int color, float tail) {
        double a = Math.toRadians(degrees - 90);
        float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
        p.setStrokeWidth(width);
        p.setColor(0x47000000);
        c.drawLine(CLOCK_X - dx * tail + 1.5f, CLOCK_Y - dy * tail + 2.5f, CLOCK_X + dx * length + 1.5f, CLOCK_Y + dy * length + 2.5f, p);
        p.setColor(color);
        c.drawLine(CLOCK_X - dx * tail, CLOCK_Y - dy * tail, CLOCK_X + dx * length, CLOCK_Y + dy * length, p);
    }

    // ---------- кадр ----------

    void draw(Canvas c, float t, float dt) {
        switch (kind) {
            case "space": drawSpace(c, t, dt); break;
            case "forest": drawForest(c, t, dt); break;
            case "water": drawWater(c, t, dt); break;
            case "granite": drawStone(c, t, 10, .4f, 1800, 300, -.4f); break;
            case "glass": drawGlass(c, t); break;
            case "metal": drawStone(c, t, 7, .35f, 1800, 260, -.5f); break;
            case "music": drawMusic(c, t); break;
            case "newyear": drawNewYear(c, t, dt); break;
            default: drawKids(c, t, dt);
        }
    }

    private void fullRect(Canvas c, Shader s) {
        fill.setShader(s);
        c.drawRect(0, 0, W, H, fill);
        fill.setShader(null);
    }

    private void spot(Canvas c, Shader s, float x, float y, float radius, int alpha) {
        fill.setShader(s);
        fill.setAlpha(alpha);
        c.save();
        c.translate(x, y);
        c.drawCircle(0, 0, radius, fill);
        c.restore();
        fill.setShader(null);
        fill.setAlpha(255);
    }

    private void drawSpace(Canvas c, float t, float dt) {
        fullRect(c, sky);
        spot(c, glowA, 700 + (float) Math.sin(t * .05) * 40, 140, 380, 255);
        spot(c, glowB, 200, 420 + (float) Math.cos(t * .04) * 30, 360, 255);
        for (int i = 0; i < ax.length; i++) {
            ax[i] -= (4 + al[i] * 10) * dt;
            if (ax[i] < 0) ax[i] += W;
            p.setColor(Color.argb((int) (255 * (.3f + al[i] * .25f)), 220, 235, 255));
            c.drawCircle(ax[i], ay[i], ar[i], p);
        }
        if (cometX < 0 && rand() < dt * .12f) { cometX = W + 50; cometY = rand() * 200; }
        if (cometX >= 0) {
            cometX -= 420 * dt;
            cometY += 105 * dt;
            p.setShader(sweepShader);
            p.setStrokeWidth(2);
            c.save();
            c.translate(cometX, cometY);
            c.drawLine(0, 0, 140, -35, p);
            c.restore();
            p.setShader(null);
            if (cometX < -200) cometX = -1;
        }
    }

    private void drawForest(Canvas c, float t, float dt) {
        fullRect(c, sky);
        spot(c, glowA, 760, 110, 180, 255);
        float span = W + 220;
        for (int l = 0; l < 4; l++) {
            float off = (t * (2 + l * 4)) % span, base = H - 60 + l * 20;
            p.setColor(Color.rgb(14 - l * 3, 40 - l * 8, 32 - l * 6));
            float top = base - trees[l].getHeight();
            c.drawBitmap(trees[l], -off - 110, top, p);
            c.drawBitmap(trees[l], -off - 110 + span, top, p);
            fill.setShader(fogs[l]);
            c.save();
            c.translate(0, base);
            c.drawRect(0, -80, W, 0, fill);
            c.restore();
            fill.setShader(null);
        }
        for (int i = 0; i < ax.length; i++) {
            ax[i] += av[i] * dt + (float) Math.sin(t + aph[i]) * .3f;
            ay[i] += ar[i] * dt + (float) Math.cos(t * .7f + aph[i]) * .3f;
            if (ax[i] < 0) ax[i] = W;
            if (ax[i] > W) ax[i] = 0;
            if (ay[i] < 180) ay[i] = 480;
            if (ay[i] > 500) ay[i] = 200;
            float a = .5f + .5f * (float) Math.sin(t * 2 + aph[i] * 3);
            spot(c, glowB, ax[i], ay[i], 8, (int) (255 * a));
        }
    }

    private void drawWater(Canvas c, float t, float dt) {
        for (int y = 0; y < CH; y++) {
            float yy = y * 90f / CH, depth = y / (float) CH, light = 1 - depth;
            for (int x = 0; x < CW; x++) {
                float xx = x * 160f / CW;
                float v = (float) (Math.sin(xx * .12 + t * .9) + Math.sin(yy * .17 - t * .7)
                        + Math.sin((xx + yy) * .09 + t * .5) + Math.sin(dist[y * CW + x] * .14 - t * 1.1));
                float k = Math.max(0, 1 - Math.abs(v) * .45f);
                k = k * k * k;
                k *= k;
                pixels[y * CW + x] = Color.rgb(
                        Math.min(255, (int) (10 + k * 120 * light)),
                        Math.min(255, (int) (50 + k * 170 * light + 30 * light)),
                        Math.min(255, (int) (90 + k * 160 * light + 60 * light)));
            }
        }
        caustics.setPixels(pixels, 0, CW, 0, 0, CW, CH);
        p.setFilterBitmap(true);
        r.set(0, 0, W, H);
        c.drawBitmap(caustics, null, r, p);
        fill.setShader(sweepShader);
        for (int i = 0; i < 5; i++) {
            float x = 150 + i * 170 + (float) Math.sin(t * .3f + i) * 30;
            path.reset();
            path.moveTo(0, 0);
            path.lineTo(40, 0);
            path.lineTo(140, H);
            path.lineTo(40, H);
            path.close();
            c.save();
            c.translate(x, 0);
            c.drawPath(path, fill);
            c.restore();
        }
        fill.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1);
        p.setColor(0x73dcfaff);
        for (int i = 0; i < ax.length; i++) {
            ay[i] -= av[i] * dt;
            if (ay[i] < -10) { ay[i] = H + 10; ax[i] = rand() * W; }
            c.drawCircle(ax[i] + (float) Math.sin(t * 2 + aph[i]) * 4, ay[i], ar[i], p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** Гранит и металл: готовая текстура и проходящий блик. */
    private void drawStone(Canvas c, float t, float period, float part, float travel, float width, float skew) {
        r.set(0, 0, W, H);
        p.setFilterBitmap(true);
        c.drawBitmap(texture, null, r, p);
        float ph = (t % period) / period;
        if (ph < part) {
            float x = -400 + ph / part * travel;
            fill.setShader(sweepShader);
            c.save();
            c.skew(skew, 0);
            c.translate(x, 0);
            c.drawRect(0, 0, width, H, fill);
            c.restore();
            fill.setShader(null);
        }
    }

    private void drawGlass(Canvas c, float t) {
        c.drawColor(0xff0b0b14);
        fill.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        for (int i = 0; i < 5; i++) {
            float x = W / 2 + (float) Math.sin(t * .13f + aph[i]) * 360;
            float y = H / 2 + (float) Math.cos(t * .11f + aph[i] * 1.3f) * 200;
            fill.setShader(blobs[i]);
            c.save();
            c.translate(x, y);
            c.drawCircle(0, 0, 300, fill);
            c.restore();
        }
        fill.setShader(null);
        fill.setXfermode(null);
    }

    private void drawMusic(Canvas c, float t) {
        c.drawColor(0xff0c0710);
        float beat = (float) Math.pow(Math.max(0, Math.sin(t * Math.PI * 2)), 8);
        level = .35f + .5f * beat + .15f * (float) Math.sin(t * 1.3f);
        spot(c, glowA, 780, 250, 420, (int) (255 * (.5f + .5f * beat)));
        c.save();
        c.translate(800, 250);
        c.rotate((float) Math.toDegrees(t * .8f));
        c.drawBitmap(record, -200, -200, p);
        c.restore();
        fill.setShader(sweepShader);
        for (int i = 0; i < 64; i++) {
            float target = (.2f + .8f * Math.abs((float) (Math.sin(i * .37 + t * 2.1) * Math.cos(i * .13 - t * 1.4)))) * (.4f + .6f * level);
            bars[i] += (target - bars[i]) * .3f;
            float h = bars[i] * 120, x = i * 15;
            c.drawRect(x + 2, H - h, x + 13, H, fill);
        }
        fill.setShader(null);
    }

    private void drawKids(Canvas c, float t, float dt) {
        fullRect(c, sky);
        p.setColor(0x80ffd93b);
        c.save();
        c.translate(880, 70);
        c.rotate((float) Math.toDegrees(t * .2f));
        c.drawPath(rays, p);
        c.restore();
        p.setColor(0xffffd93b);
        c.drawCircle(880, 70, 46, p);
        p.setColor(Color.WHITE);
        float[][] puff = {{0, 0, 26}, {28, -12, 32}, {60, 0, 26}, {30, 8, 26}};
        for (int i = 0; i < 6; i++) {
            cx[i] += cv[i] * dt;
            if (cx[i] > W + 150) cx[i] = -150;
            for (float[] q : puff) c.drawCircle(cx[i] + q[0] * cs[i], cy[i] + q[1] * cs[i], q[2] * cs[i], p);
        }
        for (int i = 0; i < ax.length; i++) {
            ay[i] -= av[i] * dt;
            if (ay[i] < -80) { ay[i] = H + 60; ax[i] = rand() * W; }
            float x = ax[i] + (float) Math.sin(t + aph[i]) * 12, y = ay[i];
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1);
            p.setColor(0x80505078);
            path.reset();
            path.moveTo(x, y + 30);
            path.quadTo(x + 8, y + 50, x, y + 70);
            c.drawPath(path, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(al[i]);
            r.set(x - 22, y - 28, x + 22, y + 28);
            c.drawOval(r, p);
            p.setColor(0x80ffffff);
            c.save();
            c.rotate(-28.6f, x - 8, y - 10);
            r.set(x - 13, y - 18, x - 3, y - 2);
            c.drawOval(r, p);
            c.restore();
        }
        p.setColor(0xff7bd88f);
        path.reset();
        path.moveTo(0, H);
        for (int x = 0; x <= W; x += 20) path.lineTo(x, H - 22 - (float) Math.sin(x * .05f + t) * 4);
        path.lineTo(W, H);
        path.close();
        c.drawPath(path, p);
    }

    // ---------- всплески ----------

    /** Отклик на выбор плитки в духе темы. */
    void burst(float x, float y) {
        switch (kind) {
            case "space": add(x, y, 0, 0, 1, 0xff7ef9ff); break; // кольцо
            case "water": add(x, y, 0, 0, 1, 0xffdcfaff); break; // круг на воде
            case "forest": spray(x, y - 40, 8, 0xff6fae4a); break;
            case "granite": spray(x + 50, y + 40, 10, 0xffb8b0a4); break;
            case "metal": spray(x + 40, y, 12, 0xffffb45a); break;
            case "music": spray(x, y - 20, 4, 0xffff3d7f); break;
            case "kids": for (int i = 0; i < 18; i++) spray(x, y, 1, KIDS[i % 6]); break;
            default: break;
        }
    }

    private void spray(float x, float y, int n, int color) {
        for (int i = 0; i < n; i++) {
            double a = rand() * Math.PI * 2;
            float v = 40 + rand() * 160;
            add(x, y, (float) Math.cos(a) * v, (float) Math.sin(a) * v - ("forest".equals(kind) ? 40 : 0), 1, color);
        }
    }

    private void add(float x, float y, float vx, float vy, float life, int color) {
        if (count == MAX) return;
        bx[count] = x; by[count] = y; bvx[count] = vx; bvy[count] = vy; bl[count] = life; bc[count] = color;
        brot[count] = rand() * 6.28f; bvr[count] = (rand() - .5f) * 6;
        count++;
    }

    boolean bursting() {
        return count > 0;
    }

    void drawBursts(Canvas c, float dt) {
        boolean ring = "space".equals(kind) || "water".equals(kind);
        float gravity = "forest".equals(kind) ? 40 : "metal".equals(kind) ? 380 : "kids".equals(kind) ? 160
                : "granite".equals(kind) ? 60 : "music".equals(kind) ? -30 : 0;
        int keep = 0;
        for (int i = 0; i < count; i++) {
            bl[i] -= dt * (ring ? .9f : .7f);
            if (bl[i] <= 0) continue;
            float life = bl[i];
            if (ring) {
                float rad = (1 - life) * ("space".equals(kind) ? 160 : 220);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2);
                p.setColor((bc[i] & 0xffffff) | ((int) (255 * life * .85f) << 24));
                r.set(bx[i] - rad, by[i] - rad * ("water".equals(kind) ? .4f : 1), bx[i] + rad, by[i] + rad * ("water".equals(kind) ? .4f : 1));
                c.drawOval(r, p);
                p.setStyle(Paint.Style.FILL);
            } else {
                bx[i] += bvx[i] * dt; by[i] += bvy[i] * dt; bvy[i] += gravity * dt; bvx[i] *= .98f; brot[i] += bvr[i] * dt;
                p.setColor(bc[i]);
                p.setAlpha((int) (255 * life));
                c.save();
                c.translate(bx[i], by[i]);
                c.rotate((float) Math.toDegrees(brot[i]));
                switch (kind) {
                    case "forest": r.set(-7, -3.5f, 7, 3.5f); c.drawOval(r, p); break;
                    case "metal":
                        p.setStrokeWidth(2);
                        c.rotate(-(float) Math.toDegrees(brot[i]));
                        c.drawLine(0, 0, -bvx[i] * .02f, -bvy[i] * .02f, p);
                        break;
                    case "music":
                        p.setTextSize(22);
                        p.setTypeface(Typeface.DEFAULT_BOLD);
                        c.drawText("♪", 0, 0, p);
                        break;
                    case "kids": c.drawRect(-5, -3, 5, 3, p); break;
                    default: c.drawRect(-2, -2, 2, 2, p);
                }
                c.restore();
            }
            if (keep != i) {
                bx[keep] = bx[i]; by[keep] = by[i]; bvx[keep] = bvx[i]; bvy[keep] = bvy[i]; bl[keep] = bl[i];
                bc[keep] = bc[i]; brot[keep] = brot[i]; bvr[keep] = bvr[i];
            }
            keep++;
        }
        count = keep;
    }

    // ---------- часы ----------

    private static final String[] DOT_DIGITS = {
        "01110100011001110101110011000101110", "00100011000010000100001000010001110",
        "01110100010000100010001000100011111", "11111000100010000010000011000101110",
        "00010001100101010010111110001000010", "11111100001111000001000011000101110",
        "00110010001000011110100011000101110", "11111000010001000100010000100001000",
        "01110100011000101110100011000101110", "01110100011000101111000010001001100"
    };
    private static final String DOT_COLON = "00000001000010000000001000010000000";
    private static final String[] SEGMENTS = {"abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg"};

    /** Часы с особым рисунком: точки, эквалайзер, детские буквы, вода. Иначе false. */
    static boolean clock(Canvas c, String style, String text, float t, Paint p, Typeface face) {
        switch (style) {
            case "dot": dotClock(c, text, t, p); return true;
            case "eq": eqClock(c, text, t, p); return true;
            case "kids": bouncy(c, text, t, p, face, true); return true;
            case "water": bouncy(c, text, t, p, face, false); return true;
            case "hidden": return true; // часы на картинке темы
            default: return false;
        }
    }

    private static void dotClock(Canvas c, String text, float t, Paint p) {
        float width = 0;
        for (int i = 0; i < text.length(); i++) width += text.charAt(i) == ':' ? 44 : 70;
        width -= 10;
        float k = Math.min(280 / width, 84f / 98);
        c.save();
        c.translate(144 - width * k / 2, 45 - 49 * k);
        c.scale(k, k);
        float x = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            String g = ch == ':' ? DOT_COLON : ch >= '0' && ch <= '9' ? DOT_DIGITS[ch - '0'] : null;
            if (g == null) continue;
            for (int row = 0; row < 7; row++)
                for (int col = 0; col < 5; col++) {
                    boolean on = g.charAt(row * 5 + col) == '1';
                    float a = on ? .75f + .25f * (float) Math.sin(t * 3 + x * .1f + row) : .045f;
                    p.setColor(Color.argb((int) (255 * a), 126, 249, 255));
                    if (on) p.setShadowLayer(4, 0, 0, 0x997ef9ff);
                    c.drawCircle(x + col * 12 + 5, row * 14 + 7, on ? 4.2f : 2.2f, p);
                    p.clearShadowLayer();
                }
            x += ch == ':' ? 44 : 70;
        }
        c.restore();
    }

    private static void eqClock(Canvas c, String text, float t, Paint p) {
        float beat = (float) Math.pow(Math.max(0, Math.sin(t * Math.PI * 2)), 8);
        float level = .35f + .5f * beat + .15f * (float) Math.sin(t * 1.3f);
        float width = 0;
        for (int i = 0; i < text.length(); i++) width += text.charAt(i) == ':' ? 30 : 70;
        width -= 12;
        float k = Math.min(280 / width, 84f / 102);
        c.save();
        c.translate(144 - width * k / 2, 45 - 51 * k);
        c.scale(k, k);
        float x = 0, w = 58, h = 96, s = 9;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == ':') {
                p.setColor(0xffff3d7f);
                c.drawRect(x + 6, 34, x + 14, 42, p);
                c.drawRect(x + 6, 66, x + 14, 74, p);
                x += 30;
                continue;
            }
            String on = ch >= '0' && ch <= '9' ? SEGMENTS[ch - '0'] : "";
            float[][] seg = {
                {x + s, 0, w - 2 * s, s}, {x + w - s, s, s, h / 2 - s}, {x + w - s, h / 2, s, h / 2 - s},
                {x + s, h - s, w - 2 * s, s}, {x, h / 2, s, h / 2 - s}, {x, s, s, h / 2 - s}, {x + s, h / 2 - s / 2, w - 2 * s, s}
            };
            for (int k2 = 0; k2 < 7; k2++) {
                float[] q = seg[k2];
                boolean lit = on.indexOf((char) ('a' + k2)) >= 0;
                boolean flat = q[2] > q[3];
                int n = (int) ((flat ? q[2] : q[3]) / 6);
                for (int j = 0; j < n; j++) {
                    float bx = flat ? q[0] + j * 6 : q[0], by = flat ? q[1] : q[1] + q[3] - (j + 1) * 6;
                    float bw = flat ? 4 : q[2], bh = flat ? q[3] : 4;
                    int color = !lit ? 0x0dffffff : by < 30 ? 0xffff3d7f : by < 60 ? 0xffffb43d : 0xff5dffa0;
                    p.setColor(color);
                    if (lit) p.setAlpha((int) (255 * Math.min(1, .65f + .35f * level)));
                    c.drawRect(bx, by + 3, bx + bw, by + 3 + bh, p);
                }
            }
            x += w + 12;
        }
        c.restore();
    }

    /** Буквы по одной: детские прыгают и разноцветные с белой обводкой, водные плавно качаются. */
    private static void bouncy(Canvas c, String text, float t, Paint p, Typeface face, boolean kids) {
        p.setTypeface(face);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTextSize(100);
        float width = p.measureText(text);
        float k = Math.min(270 / Math.max(1, width), .84f);
        p.setTextSize(100 * k);
        width = p.measureText(text);
        float x = 144 - width / 2, base = 45 + 36 * k;
        for (int i = 0; i < text.length(); i++) {
            String ch = text.substring(i, i + 1);
            float adv = p.measureText(ch);
            float phase = (float) Math.sin(t * (kids ? 3.9 : 1.6) - i * (kids ? .95 : .7));
            float dy = kids ? -Math.max(0, phase) * 8 : phase * 3;
            float rot = kids ? -Math.max(0, phase) * 4 : 0;
            c.save();
            c.rotate(rot, x + adv / 2, base);
            if (kids) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(5 * k);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setColor(Color.WHITE);
                p.setShadowLayer(0, 0, 5 * k, 0x26000000);
                c.drawText(ch, x, base + dy, p);
                p.clearShadowLayer();
                p.setStyle(Paint.Style.FILL);
                p.setColor(KIDS[i % KIDS.length]);
            } else {
                p.setColor(0xffe8fbff);
                p.setShadowLayer(16, 0, 0, 0x997fe3ff);
            }
            c.drawText(ch, x, base + dy, p);
            p.clearShadowLayer();
            c.restore();
            x += adv;
        }
        p.setTypeface(Typeface.DEFAULT);
    }

    /** Часы, которые двигаются сами и требуют перерисовки каждый кадр. */
    /** Насколько притемнять живой фон под текстом: детской нужно светлое небо. */
    int shade() {
        return "kids".equals(kind) ? 40 : 255;
    }

    static boolean animated(String style) {
        return "dot".equals(style) || "eq".equals(style) || "kids".equals(style) || "water".equals(style);
    }

    /** Рисует строку часов шрифтом темы с отделкой: гравировка, хром, стекло. */
    static void styled(Canvas c, String style, String text, Paint p, float x, float y, float size) {
        if (!"granite".equals(style) && !"metal".equals(style) && !"glass".equals(style) && !"forest".equals(style)) {
            c.drawText(text, x, y, p);
            return;
        }
        p.clearShadowLayer();
        switch (style) {
            case "granite":
                p.setColor(0xd9000000);
                c.drawText(text, x - 2, y - 2, p);
                p.setColor(0x59ffffff);
                c.drawText(text, x + 1, y + 1, p);
                p.setColor(0xffc9c3b8);
                p.setShadowLayer(18, 0, 6, 0x99000000);
                c.drawText(text, x, y, p);
                break;
            case "metal":
                p.setShader(new LinearGradient(0, y - size, 0, y,
                        new int[] {0xfff4f7fa, 0xff9aa3ad, 0xff3b4249, 0xffc9d0d7, 0xff7c858e},
                        new float[] {0, .45f, .52f, .7f, 1}, Shader.TileMode.CLAMP));
                p.setShadowLayer(2, 0, 3, 0x99000000);
                c.drawText(text, x, y, p);
                break;
            case "glass":
                p.setShader(new LinearGradient(0, y - size, 0, y, new int[] {0xffffffff, 0xffffffff, 0x73ffffff},
                        new float[] {0, .3f, 1}, Shader.TileMode.CLAMP));
                c.drawText(text, x, y, p);
                break;
            case "forest":
                p.setColor(0xfff4e6c8);
                p.setShadowLayer(14, 0, 2, 0x59ffbe5a);
                c.drawText(text, x, y, p);
                break;
            default:
                c.drawText(text, x, y, p);
        }
        p.setShader(null);
        p.clearShadowLayer();
    }
}
