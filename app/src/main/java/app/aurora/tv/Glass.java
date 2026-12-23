package app.aurora.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

final class Glass {
    static Bitmap tile(View owner, Catalog.Item item, boolean selected, ThemeGallery.Scene scene) {
        // Include headroom for focus enlargement at the TV's 2x UI density.
        Bitmap image = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(image);
        c.scale(2.5f, 2.5f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        int[] fill =
                selected
                        ? new int[] {Color.WHITE, 0xffe6ebf0, 0xffc2cbd5}
                        : new int[] {0xec42474d, 0xed22262c, 0xed16191f};
        if (scene.front != null) {
            if (selected) {
                fill[1] = scene.text;
                fill[2] = scene.accent;
            } else {
                fill[0] = (scene.accent & 0xffffff) | 0x58000000;
            }
        }
        p.setShader(new LinearGradient(9, 0, 66, 80, fill, null, Shader.TileMode.CLAMP));
        RectF rect = new RectF(.5f, .5f, 79.5f, 79.5f);
        c.drawRoundRect(rect, 22, 22, p);
        p.setShader(
                new LinearGradient(
                        14,
                        0,
                        64,
                        80,
                        selected ? 0xffffffff : 0x61ffffff,
                        selected ? 0x88ffffff : 0x12ffffff,
                        Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.8f);
        c.drawRoundRect(rect, 22, 22, p);
        Drawable source;
        try {
            source =
                    item.art == 0
                            ? owner.getContext().getPackageManager().getApplicationIcon(item.id)
                            : owner.getContext().getDrawable(item.art);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            source = owner.getContext().getDrawable(R.drawable.apps);
        }
        if (source != null) {
            Drawable.ConstantState state = source.getConstantState();
            Drawable icon =
                    state == null ? source : state.newDrawable(owner.getResources()).mutate();
            android.graphics.Rect old = icon.copyBounds();
            int half = item.id.equals(Catalog.YOUTUBE) ? 21 : 19;
            icon.setBounds(40 - half, 40 - half, 40 + half, 40 + half);
            if (item.art != 0) {
                int ink = 0xff121820;
                if (item.id.equals(Catalog.YOUTUBE)) ink = 0xfff31324;
                if (item.id.equals(Catalog.XBOX)) ink = 0xff107c10;
                icon.setTint(selected ? ink : 0xffebedf0);
            }
            if (!selected && item.art == 0 && state != null) {
                ColorMatrix gray = new ColorMatrix();
                gray.setSaturation(0);
                icon.setColorFilter(new ColorMatrixColorFilter(gray));
            }
            icon.draw(c);
            icon.setBounds(old);
        }
        return image;
    }

    static void blur(Bitmap small) {
        int w = small.getWidth(), h = small.getHeight();
        int[] pixels = new int[w * h], tmp = new int[w * h];
        small.getPixels(pixels, 0, w, 0, 0, w, h);
        for (int i = 0; i < 3; i++) {
            pass(pixels, tmp, w, h);
            pass(tmp, pixels, h, w);
        }
        small.setPixels(pixels, 0, w, 0, 0, w, h);
    }

    // Write transposed rows so the second pass performs the vertical blur.
    private static void pass(int[] src, int[] dst, int w, int h) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = 0, g = 0, b = 0;
                for (int i = -3; i <= 3; i++) {
                    int color = src[y * w + Math.min(w - 1, Math.max(0, x + i))];
                    r += Color.red(color);
                    g += Color.green(color);
                    b += Color.blue(color);
                }
                dst[x * h + y] = Color.rgb(r / 7, g / 7, b / 7);
            }
        }
    }
}
