package com.tvinpick.phoneinfo;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_STORAGE = 1;
    private static final int CARD = 0xFF1A2028, TEXT = 0xFFF2F5F8, DIM = 0xFF9BA7B4, ACCENT = 0xFF5BC8F5, TRACK = 0xFF2C3540;

    private LinearLayout content;
    private TextView status, save, share;
    private String report, fileName;

    static File reportDir(Context c) {
        File d = new File(c.getCacheDir(), "reports");
        d.mkdirs();
        return d;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = column();
        ScrollView scroll = new ScrollView(this);
        content = column();
        content.setPadding(dp(16), dp(20), dp(16), dp(20));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bar = column();
        bar.setPadding(dp(16), dp(10), dp(16), dp(12));
        status = text("", 14, DIM);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 0, 0, dp(10));
        bar.addView(status);
        LinearLayout buttons = new LinearLayout(this);
        save = button("Сохранить TXT", ACCENT, 0xFF06202B);
        share = button("Отправить", TRACK, TEXT);
        buttons.addView(save, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -1, 1);
        right.leftMargin = dp(12);
        buttons.addView(share, right);
        bar.addView(buttons);
        root.addView(bar);
        setContentView(root);

        save.setOnClickListener(v -> saveWithPermission());
        share.setOnClickListener(v -> share());
        scan();
    }

    private void scan() {
        enable(false);
        status.setText("Собираю сведения…");
        Context app = getApplicationContext();
        new Thread(() -> {
            Diagnostics d = new Diagnostics(app).run();
            String text = d.text();
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                report = text;
                fileName = Fmt.fileName(d.name, new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()));
                show(d);
                status.setText("Отчёт готов");
                enable(true);
            });
        }, "diagnostics").start();
    }

    private void enable(boolean on) {
        for (View v : new View[]{save, share}) { v.setEnabled(on); v.setAlpha(on ? 1 : 0.4f); }
    }

    // ---------- Экран ----------

    private void show(Diagnostics d) {
        content.removeAllViews();
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout names = column();
        TextView name = text(d.name, 26, TEXT);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        names.addView(name);
        names.addView(text(d.subtitle, 15, DIM));
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        TextView refresh = text("Обновить", 15, ACCENT);
        refresh.setGravity(Gravity.CENTER);
        refresh.setPadding(dp(12), 0, dp(12), 0);
        refresh.setMinHeight(dp(48));
        refresh.setBackground(ripple(0));
        refresh.setOnClickListener(v -> { if (save.isEnabled()) scan(); });
        head.addView(refresh);
        content.addView(head);

        for (int i = 0; i < d.tiles.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.addView(tile(d.tiles.get(i)), new LinearLayout.LayoutParams(0, -1, 1));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
            p.leftMargin = dp(12);
            row.addView(i + 1 < d.tiles.size() ? tile(d.tiles.get(i + 1)) : new View(this), p);
            content.addView(row, below(i == 0 ? 20 : 12));
        }
        TextView more = text("Подробно", 18, TEXT);
        more.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        content.addView(more, below(28));
        for (Diagnostics.Section s : d.sections) content.addView(sectionCard(s), below(10));
    }

    private View tile(Diagnostics.Tile t) {
        LinearLayout box = column();
        box.setBackground(round(CARD, 18));
        box.setPadding(dp(16), dp(14), dp(16), dp(16));
        box.addView(text(t.name, 14, DIM));
        TextView value = text(t.value, 20, TEXT);
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        value.setPadding(0, dp(4), 0, dp(4));
        box.addView(value);
        box.addView(text(t.note, 14, DIM));
        if (t.used >= 0) {
            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(1000);
            bar.setProgress(Math.round(t.used * 1000));
            bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(DIM));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(6));
            p.topMargin = dp(12);
            box.addView(bar, p);
        }
        return box;
    }

    private View sectionCard(Diagnostics.Section s) {
        LinearLayout card = column();
        card.setBackground(round(CARD, 16));
        card.setClipToOutline(true);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), 0, dp(16), 0);
        head.setMinimumHeight(dp(56));
        head.setBackground(ripple(CARD));
        head.addView(text(s.title, 16, TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        TextView sign = text("+", 22, ACCENT);
        head.addView(sign);
        card.addView(head);

        TextView body = text("", 14, TEXT);
        body.setPadding(dp(16), dp(2), dp(16), dp(16));
        body.setLineSpacing(dp(3), 1);
        body.setTextIsSelectable(true);
        body.setVisibility(View.GONE);
        card.addView(body);
        head.setOnClickListener(v -> {
            boolean open = body.getVisibility() == View.GONE;
            if (open && body.length() == 0) body.setText(colored(s.body.toString().trim()));
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            sign.setText(open ? "–" : "+");
        });
        return card;
    }

    /** Названия приглушённым цветом, значения ярким. */
    private static CharSequence colored(String s) {
        SpannableStringBuilder out = new SpannableStringBuilder(s);
        int start = 0;
        while (start < s.length()) {
            int end = s.indexOf('\n', start);
            if (end < 0) end = s.length();
            int colon = s.indexOf(": ", start);
            if (colon > start && colon < end) out.setSpan(new ForegroundColorSpan(DIM), start, colon + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start = end + 1;
        }
        return out;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams below(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private TextView button(String s, int fill, int color) {
        TextView b = text(s, 16, color);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(52));
        b.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(fill, 26), null));
        return b;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private Drawable ripple(int fill) {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), round(fill, 16), round(0xFFFFFFFF, 16));
    }

    // ---------- Сохранение и отправка ----------

    private void saveWithPermission() {
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        } else {
            save();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != REQ_STORAGE) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) save();
        else status.setText("Без доступа к памяти файл не сохранить. Можно нажать «Отправить».");
    }

    private void save() {
        boolean ok = Build.VERSION.SDK_INT >= 29 ? saveToDownloads()
                : write(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName));
        status.setText(ok ? "Сохранено в папку «Загрузки» (Download):\n" + fileName : "Не удалось сохранить файл. Проверь свободное место.");
    }

    /** Android 10+: общая папка Download доступна только через MediaStore. */
    private boolean saveToDownloads() {
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        Uri uri = null;
        try {
            uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) return false;
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException("нет потока");
                out.write(report.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (IOException | RuntimeException e) {
            if (uri != null) getContentResolver().delete(uri, null, null);
            return false;
        }
    }

    private void share() {
        File f = new File(reportDir(this), fileName);
        if (!write(f)) { status.setText("Не удалось подготовить файл"); return; }
        Uri uri = ReportProvider.uriFor(f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.setClipData(ClipData.newRawUri(fileName, uri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Отправить отчёт"));
    }

    private boolean write(File f) {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(report.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
