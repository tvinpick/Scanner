package com.tvinpick.tvshellscan;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_ROLE = 1;

    private TextView statusView, addrView, keyView, reportView;
    private Button homeBtn;
    private ScrollView scroll;
    private ReportServer server;
    private volatile String report = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        float dp = getResources().getDisplayMetrics().density;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0A0E18);
        // безопасные поля ТВ: края экрана могут быть обрезаны
        root.setPadding((int) (48 * dp), (int) (27 * dp), (int) (48 * dp), (int) (27 * dp));

        TextView title = text(18, Color.WHITE);
        title.setText("Скан для оболочки");
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        statusView = text(13, 0xFF90CAF9);
        statusView.setText("Идёт проверка…");
        root.addView(statusView);

        addrView = text(13, 0xFFFFD54F);
        root.addView(addrView);

        keyView = text(12, 0xFFA5D6A7);
        keyView.setText("Нажатая кнопка пульта появится здесь.");
        root.addView(keyView);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button refresh = button("Обновить отчёт");
        Button save = button("Сохранить в Download");
        Button access = button("Спец. возможности");
        homeBtn = button("");
        Button clear = button("Очистить журнал");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        for (Button b : new Button[]{refresh, save, access, homeBtn, clear})
            buttons.addView(b, new LinearLayout.LayoutParams(lp));
        root.addView(buttons);

        scroll = new ScrollView(this);
        scroll.setFocusable(true);
        scroll.setOnFocusChangeListener((v, f) -> v.setBackgroundColor(f ? 0xFF1A2335 : Color.TRANSPARENT));
        reportView = text(12, Color.WHITE);
        reportView.setTypeface(Typeface.MONOSPACE);
        reportView.setFocusable(false);
        scroll.addView(reportView);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        refresh.setOnClickListener(v -> runProbe());
        save.setOnClickListener(v -> save());
        access.setOnClickListener(v -> open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                "Найди «Скан для оболочки: кнопки пульта» и включи. Потом нажимай кнопки пульта, в том числе Home."));
        homeBtn.setOnClickListener(v -> toggleHomeTest());
        clear.setOnClickListener(v -> { KeyLog.clear(this); runProbe(); });
        updateHomeButton();
        refresh.requestFocus();

        server = new ReportServer(this::freshReport, () -> runOnUiThread(this::showAddress));
        server.start();
        noteLaunch(getIntent());
        runProbe();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        noteLaunch(intent);
        runProbe();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateHomeButton();
        showAddress();
    }

    @Override
    protected void onDestroy() {
        if (server != null) server.stop();
        super.onDestroy();
    }

    /** Главная проверка: если ТВ открыл нас по кнопке Home, значит своя оболочка возможна. */
    private void noteLaunch(Intent i) {
        if (i != null && i.hasCategory(Intent.CATEGORY_HOME)) {
            KeyLog.add(this, ">>> СКАНЕР ОТКРЫТ КНОПКОЙ HOME — замена оболочки работает");
            statusView.setText("Открыто кнопкой Home! Замена оболочки на этом ТВ возможна.");
        }
    }

    // ---------- отчёт ----------

    private void runProbe() {
        statusView.setText("Идёт проверка…");
        new Thread(() -> {
            String r = freshReport();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                reportView.setText(r);
                statusView.setText("Готово. Отчёт можно открыть на телефоне или сохранить.");
            });
        }, "probe").start();
    }

    private String freshReport() {
        String r = new Probe(this).run();
        report = r;
        return r;
    }

    private void save() {
        String r = report;
        if (r.isEmpty()) return;
        String name = "tv_shell_scan_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date()) + ".txt";
        byte[] data = r.getBytes(StandardCharsets.UTF_8);
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri != null) {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IOException("нет потока");
                    out.write(data);
                    statusView.setText("Сохранено: Download/" + name);
                    return;
                } catch (IOException e) {
                    getContentResolver().delete(uri, null, null);
                }
            }
        }
        File dir = getExternalFilesDir(null);
        if (dir == null) dir = getFilesDir();
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(data);
            statusView.setText("Сохранено: " + f.getAbsolutePath());
        } catch (IOException e) {
            statusView.setText("Не удалось сохранить: " + e.getMessage());
        }
    }

    // ---------- тест Home ----------

    private ComponentName homeAlias() {
        return new ComponentName(this, getPackageName() + ".HomeTest");
    }

    private boolean homeTestOn() {
        return getPackageManager().getComponentEnabledSetting(homeAlias())
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    private void updateHomeButton() {
        homeBtn.setText(homeTestOn() ? "Тест Home: ВЫКЛЮЧИТЬ" : "Тест Home: включить");
    }

    private void toggleHomeTest() {
        boolean on = !homeTestOn();
        getPackageManager().setComponentEnabledSetting(homeAlias(),
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                   : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                PackageManager.DONT_KILL_APP);
        updateHomeButton();
        KeyLog.add(this, on ? "тест Home включён" : "тест Home выключен");
        if (!on) {
            statusView.setText("Тест Home выключен, ТВ вернулся к обычной оболочке.");
            runProbe();
            return;
        }
        statusView.setText("Тест включён. Если появится выбор — выбери «Скан для оболочки». "
                + "Потом нажми Home на пульте и вернись сюда.");
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = getSystemService(RoleManager.class);
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                try {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_ROLE);
                    return;
                } catch (ActivityNotFoundException | SecurityException e) {
                    KeyLog.add(this, "окно запроса роли Home не открылось: " + e.getClass().getSimpleName());
                }
            }
        }
        runProbe();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQ_ROLE) {
            KeyLog.add(this, "запрос роли Home: " + (result == RESULT_OK ? "ПРИНЯТ" : "отклонён или закрыт"));
            runProbe();
        }
    }

    // ---------- кнопки пульта ----------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            String name = KeyEvent.keyCodeToString(e.getKeyCode());
            String dev = e.getDevice() != null ? e.getDevice().getName() : "?";
            keyView.setText("Кнопка: " + name + " (код " + e.getKeyCode() + ", скан " + e.getScanCode()
                    + ", от: " + dev + ")");
            KeyLog.add(this, "в приложении: " + name + " (код " + e.getKeyCode() + ", " + dev + ")");
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------- помощники ----------

    private void open(Intent i, String hint) {
        try {
            startActivity(i);
            statusView.setText(hint);
        } catch (ActivityNotFoundException e) {
            statusView.setText("Этот экран на ТВ не открывается.");
        }
    }

    private void showAddress() {
        String ip = localIp();
        if (server == null || server.port() <= 0) {
            addrView.setText("Запускаю раздачу отчёта по Wi-Fi…");
        } else if (ip == null) {
            addrView.setText("Нет Wi-Fi или сети: отчёт можно только сохранить.");
        } else {
            addrView.setText("На телефоне в той же Wi-Fi открой:  http://" + ip + ":" + server.port()
                    + "   (работает, пока сканер открыт)");
        }
    }

    private static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setAllCaps(false);
        return b;
    }
}
