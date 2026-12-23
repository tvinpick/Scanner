package app.aurora.tv;

import android.annotation.SuppressLint;
import android.graphics.*;
import android.view.Choreographer;
import android.view.View;

/** Stationary metal emblem on the original wave, behind the actual launcher. */
@SuppressLint("ViewConstructor")
final class SonyIntro extends View implements Choreographer.FrameCallback {
    private static final int WIDTH = 960, HEIGHT = 540;
    private static final long MARK_FADE_MS = 500, HOME_MS = 2600, HOME_FADE_MS = 800, END_MS = 3500;
    private static final long HOLD_UNTIL_MS = HOME_MS - MARK_FADE_MS;
    private final View home;
    private final Dashboard screen;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF scene = new RectF(0, 0, WIDTH, HEIGHT);
    private final RectF logo = new RectF();
    private Bitmap wave, badge;
    private long start, last;
    private int opacity;

    SonyIntro(View home, Dashboard screen) {
        super(home.getContext());
        this.home = home;
        this.screen = screen;
        setVisibility(GONE);
    }

    void play() {
        if (playing()) return;
        ThemeGallery.Scene theme = screen.gallery.scene();
        // Keep the large wave shared with classic themes. No decoding on a HOME press.
        Bitmap background =
                theme.front == null
                        ? theme.base
                        : BitmapFactory.decodeResource(getResources(), R.drawable.aurora);
        Bitmap mark = BitmapFactory.decodeResource(getResources(), R.drawable.sony_metal);
        if (background == null || mark == null) return;
        wave = background;
        badge = mark;
        // The lower right of the Y must clear the rising highlight on the wave.
        float halfWidth = 187f;
        float halfHeight = halfWidth * mark.getHeight() / mark.getWidth();
        logo.set(
                WIDTH / 2f - halfWidth, 180 - halfHeight, WIDTH / 2f + halfWidth, 180 + halfHeight);
        start = -1;
        opacity = 0;
        home.setAlpha(0);
        setVisibility(VISIBLE);
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    boolean playing() {
        return badge != null;
    }

    void finish() {
        if (!playing()) return;
        Choreographer.getInstance().removeFrameCallback(this);
        home.setAlpha(1);
        setVisibility(GONE);
        wave = badge = null;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        finish();
        super.onDetachedFromWindow();
    }

    @Override
    public void doFrame(long now) {
        if (!playing()) return;
        if (start < 0) {
            start = now;
            last = now;
        }
        long ms = (now - start) / 1_000_000;
        if (ms >= END_MS) {
            finish();
            return;
        }
        if (now - last >= 32_000_000L) {
            last = now;
            // Fade back to the untouched wave before the clock enters the same area.
            long edge = Math.min(ms, HOME_MS - ms);
            float t = Math.max(0f, Math.min(1f, (float) edge / MARK_FADE_MS));
            int next = Math.round(255 * t * t * (3 - 2 * t));
            if (next != opacity) {
                opacity = next;
                invalidate();
            }
            if (ms >= HOME_MS) {
                home.setAlpha(Math.min(1f, (float) (ms - HOME_MS) / HOME_FADE_MS));
            }
        }
        // No redraws or frame callbacks during the still portion.
        if (opacity == 255 && ms < HOLD_UNTIL_MS)
            Choreographer.getInstance().postFrameCallbackDelayed(this, HOLD_UNTIL_MS - ms);
        else Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!playing()) return;
        canvas.save();
        canvas.scale(getWidth() / (float) WIDTH, getHeight() / (float) HEIGHT);
        paint.setAlpha(255);
        canvas.drawBitmap(wave, null, scene, paint);
        paint.setAlpha(opacity);
        canvas.drawBitmap(badge, null, logo, paint);
        canvas.restore();
    }
}
