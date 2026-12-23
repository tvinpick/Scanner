package app.aurora.tv;

import android.annotation.SuppressLint;
import android.graphics.*;
import android.view.View;

/** A single horizontal group. The dashboard remains untouched behind the frosted snapshot. */
@SuppressLint("ViewConstructor")
final class ControlBar extends View {
    enum Action {
        INPUTS("Входы", "HDMI и флешка"),
        RECENT("Недавние", "Запуски из Авроры"),
        ORDER("Порядок", "Переместить выбранную плитку"),
        ART("Арт-режим", "Фон, часы и автозапуск"),
        BLUETOOTH("Bluetooth", "Наушники и аксессуары"),
        NETWORK("Сеть", "Подключение к интернету"),
        APPS("Приложения", "Все приложения на телевизоре"),
        SETTINGS("Настройки", "Темы, вид и функции Авроры");
        final String label, detail;

        Action(String label, String detail) {
            this.label = label;
            this.detail = detail;
        }
    }

    private static final Action[] ITEMS = Action.values();
    private static final RectF FULL = new RectF(0, 0, 960, 540);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Shader surface =
            new LinearGradient(100, 323, 862, 483, 0xe5232930, 0xf20a0f16, Shader.TileMode.CLAMP);
    private final Shader edge =
            new LinearGradient(140, 310, 210, 495, 0x68ffffff, 0x14e3eaff, Shader.TileMode.CLAMP);
    private final Path path = new Path();
    private final Dashboard screen;
    private Bitmap glass;
    private Shader focus;
    private String connection = "";
    private int index;
    private long openedAt;
    private final Runnable timeout = this::close;

    ControlBar(Dashboard screen) {
        super(screen.getContext());
        this.screen = screen;
        setVisibility(GONE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setTextAlign(Paint.Align.CENTER);
    }

    boolean open() {
        return getVisibility() == VISIBLE;
    }

    Action selected() {
        return ITEMS[index];
    }

    void show(Action action) {
        index = action.ordinal();
        glass = screen.frosted();
        openedAt = android.os.SystemClock.uptimeMillis();
        focus =
                new LinearGradient(
                        0,
                        375,
                        0,
                        462,
                        0xfffcfeff,
                        screen.gallery.scene().text,
                        Shader.TileMode.CLAMP);
        setVisibility(VISIBLE);
        move(0);
    }

    void status(String value) {
        connection = value;
        if (open()) invalidate();
    }

    void move(int dx) {
        index = Math.max(0, Math.min(ITEMS.length - 1, index + dx));
        removeCallbacks(timeout);
        postDelayed(timeout, 20000);
        invalidate();
    }

    void close() {
        removeCallbacks(timeout);
        setVisibility(GONE);
        glass = null;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (glass == null) return;
        c.save();
        c.scale(getWidth() / 960f, getHeight() / 540f);
        p.setColor(Color.WHITE);
        c.drawBitmap(glass, null, FULL, p);
        c.drawColor(0x49010509);
        float remaining = 1f - (android.os.SystemClock.uptimeMillis() - openedAt) / 180f;
        if (remaining > 0
                && (android.os.Build.VERSION.SDK_INT < 26
                        || android.animation.ValueAnimator.areAnimatorsEnabled())) {
            c.translate(0, 12f * remaining * remaining * remaining);
            postInvalidateDelayed(33);
        }
        p.setShader(surface);
        c.drawRoundRect(101, 321, 859, 481, 26, 26, p);
        p.setShader(edge);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.8f);
        c.drawRoundRect(101, 321, 859, 481, 26, 26, p);
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setTextSize(15);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTypeface(medium);
        p.setColor(0xfff0f3f8);
        c.drawText(selected().detail, 130, 355, p);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(13);
        p.setTextAlign(Paint.Align.RIGHT);
        p.setColor(screen.gallery.scene().accent);
        c.drawText(connection, 830, 355, p);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(14);
        float pitch = Math.min(120, 700f / (ITEMS.length - 1)), half = pitch / 2 - 4;
        float x0 = 480 - pitch * (ITEMS.length - 1) / 2;
        p.setTextSize(pitch < 100 ? 13 : 14);
        for (int i = 0; i < ITEMS.length; i++) {
            float x = x0 + i * pitch;
            if (index == i) {
                p.setShader(focus);
                c.drawRoundRect(x - half, 374, x + half, 462, 17, 17, p);
                p.setShader(null);
            } else {
                p.setColor(0x0dffffff);
                c.drawRoundRect(x - half, 374, x + half, 462, 17, 17, p);
            }
            p.setColor(index == i ? 0xff111820 : 0xffe7edf5);
            c.save();
            c.translate(x, 405);
            symbol(c, ITEMS[i]);
            c.restore();
            p.setTypeface(index == i ? medium : Typeface.DEFAULT);
            c.drawText(ITEMS[i].label, x, 444, p);
        }
        c.restore();
    }

    private void symbol(Canvas c, Action action) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f);
        path.rewind();
        switch (action) {
            case INPUTS:
                c.drawRoundRect(-13, -10, 13, 8, 3, 3, p);
                c.drawLine(-6, 13, 6, 13, p);
                c.drawLine(-5, -1, 5, -1, p);
                path.moveTo(1, -5);
                path.lineTo(5, -1);
                path.lineTo(1, 3);
                break;
            case RECENT:
                c.drawArc(-12, -12, 12, 12, 211, 301, false, p);
                path.moveTo(-11, -12);
                path.lineTo(-11, -5);
                path.lineTo(-4, -5);
                path.moveTo(0, -7);
                path.lineTo(0, 0);
                path.lineTo(5, 3);
                break;
            case ORDER:
                c.drawRoundRect(-5, -10, 5, 10, 2, 2, p);
                path.moveTo(-10, -4);
                path.lineTo(-14, 0);
                path.lineTo(-10, 4);
                path.moveTo(10, -4);
                path.lineTo(14, 0);
                path.lineTo(10, 4);
                break;
            case ART:
                c.drawRoundRect(-13, -11, 13, 11, 3, 3, p);
                c.drawCircle(-5, -4, 2, p);
                path.moveTo(-12, 6);
                path.lineTo(-6, 1);
                path.lineTo(-2, 4);
                path.lineTo(5, -3);
                path.lineTo(13, 5);
                break;
            case BLUETOOTH:
                path.moveTo(-8, -8);
                path.lineTo(7, 7);
                path.lineTo(0, 13);
                path.lineTo(0, -13);
                path.lineTo(7, -7);
                path.lineTo(-8, 8);
                break;
            case NETWORK:
                for (int r = 9; r < 24; r += 6) c.drawArc(-r, 11 - r, r, 11 + r, 225, 90, false, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(0, 10, 2, p);
                break;
            case APPS:
                for (int gx = -1; gx <= 1; gx += 2)
                    for (int gy = -1; gy <= 1; gy += 2)
                        c.drawRoundRect(gx * 7 - 5, gy * 7 - 5, gx * 7 + 5, gy * 7 + 5, 2.5f, 2.5f, p);
                break;
            case SETTINGS:
                c.drawCircle(0, 0, 4.5f, p);
                c.drawCircle(0, 0, 10, p);
                for (int k = 0; k < 8; k++) {
                    double a = k * Math.PI / 4;
                    c.drawLine((float) Math.cos(a) * 10, (float) Math.sin(a) * 10,
                            (float) Math.cos(a) * 13.5f, (float) Math.sin(a) * 13.5f, p);
                }
                break;
        }
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }
}
