package app.aurora.tv;

import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

@android.annotation.SuppressLint("ViewConstructor") // Created in code with its backing dashboard.
final class Panel extends View {
    private final RectF box = new RectF();
    private final RectF full = new RectF(0, 0, 960, 540);
    private final Shader surface =
            new LinearGradient(300, 36, 660, 504, 0xbe2c3239, 0xec090c12, Shader.TileMode.CLAMP);
    private final Shader edge =
            new LinearGradient(300, 36, 660, 504, 0x6affffff, 0x16ffffff, Shader.TileMode.CLAMP);
    private Shader focus;
    private final RectF symbol = new RectF();
    private final ColorFilter dark = new PorterDuffColorFilter(0xff101318, PorterDuff.Mode.SRC_IN);
    private final android.util.SparseArray<Bitmap> icons = new android.util.SparseArray<>();
    private final List<Integer> artwork = new ArrayList<>();
    private final Path path = new Path();
    private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Dashboard screen;
    private final List<String> labels = new ArrayList<>();
    private final List<Runnable> actions = new ArrayList<>();
    private Bitmap glass;
    private String title, detail;
    private Runnable back;
    int index;
    private final Runnable timeout = this::close;

    Panel(Context context, Dashboard screen) {
        super(context);
        this.screen = screen;
        setVisibility(GONE);
    }

    boolean open() {
        return getVisibility() == VISIBLE;
    }

    void begin(String name, Runnable parent) {
        if (!open()) {
            glass = screen.frosted();
            focus =
                    new LinearGradient(
                            320,
                            0,
                            640,
                            0,
                            0xfffcfdff,
                            screen.gallery.scene().text,
                            Shader.TileMode.CLAMP);
        }
        title = name;
        detail = "";
        back = parent;
        index = 0;
        labels.clear();
        artwork.clear();
        actions.clear();
        setVisibility(VISIBLE);
        touch();
    }

    void detail(String text) {
        detail = text;
        invalidate();
    }

    void add(String label, Runnable action) {
        add(0, label, action);
    }

    void add(int icon, String label, Runnable action) {
        if (icon != 0 && icons.get(icon) == null)
            icons.put(icon, BitmapFactory.decodeResource(getResources(), icon));
        artwork.add(icon);
        labels.add(label);
        actions.add(action);
    }

    private void touch() {
        removeCallbacks(timeout);
        postDelayed(timeout, 30000);
        invalidate();
    }

    void move(int dy) {
        index = Math.max(0, Math.min(actions.size() - 1, index + dy));
        touch();
    }

    void choose() {
        touch();
        if (!actions.isEmpty()) actions.get(index).run();
    }

    void back() {
        if (back == null) close();
        else back.run();
    }

    void close() {
        removeCallbacks(timeout);
        setVisibility(GONE);
        glass = null;
        labels.clear();
        artwork.clear();
        actions.clear();
        back = null;
    }

    @Override
    protected void onDraw(Canvas c) {
        c.save();
        c.scale(getWidth() / 960f, getHeight() / 540f);
        p.setColor(Color.WHITE);
        if (glass != null) c.drawBitmap(glass, null, full, p);
        c.drawColor(0x59010305);
        int lines = Math.min(9, labels.size());
        float top = (540 - lines * 40 - 94 - (detail.isEmpty() ? 0 : 32)) / 2;
        box.set(299, top, 661, 540 - top);
        path.reset();
        path.addRoundRect(box, 24, 24, Path.Direction.CW);
        c.save();
        c.clipPath(path);
        p.setColor(Color.WHITE);
        p.setShader(surface);
        c.drawRect(box, p);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.8f);
        p.setShader(edge);
        c.drawPath(path, p);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(22);
        c.drawText(
                TextUtils.ellipsize(title, p, 310, TextUtils.TruncateAt.END).toString(),
                box.left + 32,
                top + 41,
                p);
        float y = top + 65;
        if (!detail.isEmpty()) {
            p.setTextSize(14);
            p.setColor(0xffc7d4e0);
            c.drawText(
                    TextUtils.ellipsize(detail, p, 310, TextUtils.TruncateAt.END).toString(),
                    box.left + 32,
                    y + 9,
                    p);
            y += 32;
        }
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(16);
        int first = Math.max(0, Math.min(index - 4, labels.size() - lines));
        for (int i = first; i < first + lines; i++, y += 40) {
            if (i == index) {
                p.setShader(focus);
                c.drawRoundRect(box.left + 16, y, box.right - 16, y + 37, 12, 12, p);
                p.setShader(null);
            }
            float start = box.left + 32;
            Bitmap icon = icons.get(artwork.get(i));
            if (icon != null) {
                symbol.set(start, y + 9.5f, start + 18, y + 27.5f);
                p.setAlpha(i == index ? 255 : 210);
                if (i == index) p.setColorFilter(dark);
                c.drawBitmap(icon, null, symbol, p);
                p.setColorFilter(null);
                start += 31;
            }
            p.setColor(i == index ? 0xff101318 : 0xffd2d7df);
            String label =
                    TextUtils.ellipsize(
                                    labels.get(i),
                                    p,
                                    box.right - start - 30,
                                    TextUtils.TruncateAt.END)
                            .toString();
            c.drawText(label, start, y + 24, p);
        }
        if (labels.size() > lines) {
            p.setTextSize(12);
            p.setColor(0xffc9d8ee);
            c.drawText((index + 1) + " / " + labels.size(), box.left + 32, y + 14, p);
        }
        c.restore();
    }
}
