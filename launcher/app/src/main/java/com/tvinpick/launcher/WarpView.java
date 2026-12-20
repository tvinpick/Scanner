package com.tvinpick.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Choreographer;
import android.view.View;

import java.util.Random;

/** Гиперпрыжок: звёзды вытягиваются в линии и гаснут в темноте, потом открывается приложение. ~0,9 с. */
final class WarpView extends View implements Choreographer.FrameCallback {
    private static final float W = 960f, H = 540f, DURATION_NS = 900_000_000f;
    private static final int N = 180;
    private final float[] a = new float[N], d = new float[N], s = new float[N];
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint();
    private boolean on, reverse;
    private float duration = DURATION_NS;
    private long start;
    private float progress;
    private Runnable done;

    WarpView(Context c) {
        super(c);
        Random r = new Random(3);
        for (int i = 0; i < N; i++) {
            a[i] = r.nextFloat() * 7f;
            d[i] = 20 + r.nextFloat() * 120;
            s[i] = 0.6f + r.nextFloat();
        }
        line.setStrokeCap(Paint.Cap.ROUND);
        setVisibility(GONE);
    }

    void start(Runnable then) {
        play(then, false, DURATION_NS);
    }

    /** «Прилёт» при включении ТВ: тот же прыжок задом наперёд — из темноты к звёздам и к экрану. */
    void arrive(Runnable then) {
        play(then, true, 1_300_000_000f);
    }

    private void play(Runnable then, boolean rev, float ns) {
        reverse = rev;
        duration = ns;
        done = then;
        start = 0;
        progress = 0;
        on = true;
        setVisibility(VISIBLE);
        Choreographer.getInstance().postFrameCallback(this);
    }

    void reset() {
        on = false;
        done = null;
        Choreographer.getInstance().removeFrameCallback(this);
        setVisibility(GONE);
    }

    @Override
    public void doFrame(long t) {
        if (!on) return;
        if (start == 0) start = t;
        progress = (t - start) / duration;
        if (progress >= 1f) {
            on = false;
            Runnable r = done;
            done = null;
            if (r != null) r.run();
            return;
        }
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!on) return;
        c.save();
        c.scale(getWidth() / W, getHeight() / H);
        float pr = reverse ? 1f - progress : progress, e = pr * pr;
        fill.setColor(Color.argb((int) (Math.min(0.85f, pr * 1.4f) * 255), 2, 4, 14));
        c.drawRect(0, 0, W, H, fill);
        line.setStrokeWidth(1f + e * 2.5f);
        for (int i = 0; i < N; i++) {
            float r1 = d[i] + e * 900f * s[i], r2 = r1 + 30f + e * 520f * s[i];
            float cs = (float) Math.cos(a[i]), sn = (float) Math.sin(a[i]);
            line.setColor(Color.argb((int) ((0.3f + pr * 0.7f) * 255), (int) (170 + s[i] * 60), 235, 255));
            c.drawLine(480 + cs * r1, 270 + sn * r1, 480 + cs * r2, 270 + sn * r2, line);
        }
        if (pr > 0.7f) {
            // мягкий уход в темноту вместо белой вспышки: не слепит в тёмной комнате
            float k = Math.min(1f, (pr - 0.7f) / 0.3f);
            fill.setColor(Color.argb((int) (k * k * (3 - 2 * k) * 255), 2, 4, 14));
            c.drawRect(0, 0, W, H, fill);
        }
        c.restore();
    }
}
