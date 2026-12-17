package com.tvinpick.watchinfo;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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

    private TextView reportView, statusView;
    private Button saveBtn, sendBtn;
    private String report;
    private String fileName;

    static File reportDir(Context c) {
        File d = new File(c.getCacheDir(), "reports");
        d.mkdirs();
        return d;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        float dp = getResources().getDisplayMetrics().density;
        int pad = (int) (8 * dp);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(pad, pad, pad, pad);

        statusView = new TextView(this);
        statusView.setTextColor(0xFF90CAF9);
        statusView.setTextSize(13);
        statusView.setGravity(Gravity.CENTER);
        statusView.setText("Идёт диагностика…");
        root.addView(statusView);

        ScrollView scroll = new ScrollView(this);
        reportView = new TextView(this);
        reportView.setTextColor(Color.WHITE);
        reportView.setTextSize(10);
        reportView.setTypeface(Typeface.MONOSPACE);
        scroll.addView(reportView);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        saveBtn = new Button(this);
        saveBtn.setText("Сохранить");
        sendBtn = new Button(this);
        sendBtn.setText("Bluetooth");
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        buttons.addView(saveBtn, half);
        buttons.addView(sendBtn, new LinearLayout.LayoutParams(half));
        root.addView(buttons);
        setContentView(root);

        saveBtn.setEnabled(false);
        sendBtn.setEnabled(false);
        saveBtn.setOnClickListener(v -> saveWithPermission());
        sendBtn.setOnClickListener(v -> send());

        fileName = "watch_info_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date()) + ".txt";
        Context app = getApplicationContext();
        new Thread(() -> {
            String r = new Diagnostics(app).run();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                report = r;
                reportView.setText(r);
                statusView.setText("Готово. Сохрани или отправь отчёт.");
                saveBtn.setEnabled(true);
                sendBtn.setEnabled(true);
            });
        }, "diagnostics").start();
    }

    private boolean hasStoragePermission() {
        return Build.VERSION.SDK_INT < 23 || Build.VERSION.SDK_INT > 28
                || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void saveWithPermission() {
        if (Build.VERSION.SDK_INT >= 23 && !hasStoragePermission()) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        } else {
            savePublic();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_STORAGE) savePublic();
    }

    /** Сохраняет в общую папку Download; если нельзя — в папку приложения на памяти часов. */
    private void savePublic() {
        if (Build.VERSION.SDK_INT >= 29) {
            // Android 10+: общая папка Download доступна только через MediaStore
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri != null) {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IOException("нет потока");
                    out.write(report.getBytes(StandardCharsets.UTF_8));
                    status("Сохранено: Download/" + fileName);
                    return;
                } catch (IOException e) {
                    getContentResolver().delete(uri, null, null);
                }
            }
        }
        File target = null;
        if (Build.VERSION.SDK_INT <= 28 && hasStoragePermission()) {
            File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            dl.mkdirs();
            target = new File(dl, fileName);
            if (!writeFile(target)) target = null;
        }
        if (target == null) {
            File own = getExternalFilesDir(null);
            if (own != null) {
                target = new File(own, fileName);
                if (!writeFile(target)) target = null;
            }
        }
        if (target == null) {
            status("Не удалось сохранить файл");
        } else {
            status("Сохранено: " + target.getAbsolutePath());
        }
    }

    private void send() {
        File f = new File(reportDir(this), fileName);
        if (!writeFile(f)) { status("Не удалось подготовить файл"); return; }
        Uri uri = ReportProvider.uriFor(f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.setClipData(ClipData.newRawUri(fileName, uri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

        Intent bt = new Intent(i).setPackage("com.android.bluetooth");
        try {
            if (bt.resolveActivity(getPackageManager()) != null) {
                startActivity(bt);
            } else {
                startActivity(Intent.createChooser(i, "Отправить отчёт"));
            }
        } catch (Exception e) {
            status("Нет приложения для отправки. Сохрани файл и передай его вручную.");
        }
    }

    private boolean writeFile(File f) {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(report.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void status(String s) {
        statusView.setText(s);
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
