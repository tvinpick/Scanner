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

    static final int CYAN = 0xFF3EF2FF, VIOLET = 0xFFA259FF, PINK = 0xFFFF4FD8;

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
}
