package com.tvinpick.adbhelper;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Отладка часов — помощник для включения режима разработчика и ADB
 * на детских часах SGTC G6HS (T45-O-AF, Android 8.1), где штатные
 * настройки урезаны и нужных экранов не видно.
 *
 * Приложение НЕ может само включить ADB (для этого нужен системный
 * доступ, который даётся только через сам ADB). Его задача — открыть
 * скрытые экраны настроек и инженерные меню напрямую.
 */
public class MainActivity extends Activity {

    private TextView log;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(10);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setTypeface(android.graphics.Typeface.MONOSPACE);
        root.addView(status);

        addGap(root);
        addButton(root, "1. Для разработчиков", this::openDeveloperOptions);
        addButton(root, "2. О часах (для 7 нажатий)", this::openDeviceInfo);
        addButton(root, "3. Все настройки", this::openAllSettings);
        addGap(root);
        addButton(root, "4. EngineerMode (Spreadtrum)", () -> launchPkg(
                "com.sprd.engineermode",
                new String[]{
                        "com.sprd.engineermode.EngineerModeActivity",
                        "com.sprd.engineermode.EngineerMode"
                }));
        addButton(root, "5. EngineerCode (ZTE)", () -> launchPkg(
                "com.zte.engineer",
                new String[]{"com.zte.engineer.EngineerCodeActivity"}));
        addButton(root, "6. ValidationTools", () -> launchPkg(
                "com.sprd.validationtools",
                new String[]{"com.sprd.validationtools.ValidationToolsActivity"}));
        addGap(root);
        addButton(root, "7. Набрать *#*#663464#*#*", () -> dial("*#*#663464#*#*"));
        addButton(root, "8. Набрать *#*#83781#*#*", () -> dial("*#*#83781#*#*"));

        addGap(root);
        log = new TextView(this);
        log.setTextColor(Color.rgb(170, 220, 170));
        log.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        log.setTypeface(android.graphics.Typeface.MONOSPACE);
        root.addView(log);

        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void refreshStatus() {
        StringBuilder s = new StringBuilder();
        s.append("Модель: ").append(Build.MODEL).append("\n");
        s.append("Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        s.append("ADB включён: ").append(yesNo(globalInt("adb_enabled"))).append("\n");
        s.append("Режим разработчика: ").append(yesNo(globalInt("development_settings_enabled"))).append("\n");
        s.append("EngineerMode: ").append(has("com.sprd.engineermode") ? "есть" : "нет").append("\n");
        s.append("EngineerCode: ").append(has("com.zte.engineer") ? "есть" : "нет");
        status.setText(s);
    }

    private String yesNo(int v) {
        if (v < 0) return "?";
        return v == 1 ? "ДА" : "нет";
    }

    private int globalInt(String key) {
        try {
            return Settings.Global.getInt(getContentResolver(), key);
        } catch (Throwable t) {
            return -1;
        }
    }

    private boolean has(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // --- Открытие экранов настроек ---

    private void openDeveloperOptions() {
        List<Intent> tries = new ArrayList<>();
        tries.add(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        tries.add(component("com.android.settings", "com.android.settings.DevelopmentSettings"));
        tries.add(component("com.android.settings", "com.android.settings.Settings$DevelopmentSettingsActivity"));
        tries.add(component("com.android.settings", "com.android.settings.Settings$DevelopmentSettingsDashboardActivity"));
        run(tries, "Для разработчиков");
    }

    private void openDeviceInfo() {
        List<Intent> tries = new ArrayList<>();
        tries.add(new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
        tries.add(component("com.android.settings", "com.android.settings.Settings$DeviceInfoSettingsActivity"));
        run(tries, "О часах");
    }

    private void openAllSettings() {
        List<Intent> tries = new ArrayList<>();
        tries.add(new Intent(Settings.ACTION_SETTINGS));
        run(tries, "Настройки");
    }

    private void launchPkg(String pkg, String[] activities) {
        List<Intent> tries = new ArrayList<>();
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch != null) tries.add(launch);
        for (String a : activities) tries.add(component(pkg, a));
        run(tries, pkg);
    }

    private void dial(String code) {
        try {
            Intent i = new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", code, null));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            write("Набор открыт: " + code + " — нажми кнопку вызова");
        } catch (Throwable t) {
            write("Нет звонилки для набора кода");
        }
    }

    private Intent component(String pkg, String cls) {
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.setComponent(new ComponentName(pkg, cls));
        return i;
    }

    private void run(List<Intent> tries, String label) {
        for (Intent i : tries) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                write("OK: " + label + " открыто");
                return;
            } catch (Throwable ignored) {
            }
        }
        write("Не открылось: " + label);
    }

    private void write(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        if (log != null) {
            log.setText(msg + "\n" + log.getText());
        }
    }

    // --- UI helpers ---

    private void addButton(LinearLayout parent, String text, Runnable action) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        parent.addView(btn);
    }

    private void addGap(LinearLayout parent) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(8)));
        parent.addView(v);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
