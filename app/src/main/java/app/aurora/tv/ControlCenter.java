package app.aurora.tv;

import android.content.Intent;
import android.content.SharedPreferences;
import android.media.tv.TvInputInfo;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.List;

/** Remote-only actions. All state and timers belong to the visible home activity. */
final class ControlCenter {
    final ControlBar bar;
    private final HomeActivity host;
    private final Dashboard screen;
    private final Catalog catalog;
    private final Panel panel;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable idle = this::onIdle;

    ControlCenter(HomeActivity host, Dashboard screen, Catalog catalog, Panel panel) {
        this.host = host;
        this.screen = screen;
        this.catalog = catalog;
        this.panel = panel;
        prefs = catalog.prefs;
        bar = new ControlBar(screen);
    }

    void resetTimer() {
        ui.removeCallbacks(idle);
        int minutes = prefs.getInt("artMinutes", 0);
        if (!screen.inArt() && (minutes == 2 || minutes == 5 || minutes == 10))
            ui.postDelayed(idle, minutes * 60000L);
    }

    private void onIdle() {
        if (!host.canShowArt()
                || bar.open()
                || panel.open()
                || screen.isEditing()
                || screen.arranging()
                || screen.gallery.open()) {
            resetTimer();
            return;
        }
        enterArt();
    }

    private void enterArt() {
        host.close();
        ui.removeCallbacks(idle);
        screen.art(true);
        host.slides(prefs.getBoolean("artPhotos", false));
    }

    boolean wake() {
        if (!screen.inArt()) return false;
        host.slides(false);
        screen.art(false);
        resetTimer();
        return true;
    }

    void pause() {
        ui.removeCallbacks(idle);
        close();
    }

    void close() {
        bar.close();
        screen.pressTile(false);
        host.slides(false);
        screen.art(false);
        screen.endOrder(catalog, false);
    }

    void show(ControlBar.Action action) {
        host.close();
        bar.show(action);
    }

    void choose() {
        ControlBar.Action action = bar.selected();
        bar.close();
        switch (action) {
            case INPUTS:
                inputs();
                break;
            case RECENT:
                recent();
                break;
            case ORDER:
                if (!screen.startOrder()) host.message("Для перестановки нужны две плитки");
                break;
            case ART:
                artOptions();
                break;
            case BLUETOOTH:
                settings(Settings.ACTION_BLUETOOTH_SETTINGS);
                break;
            case NETWORK:
                settings(Settings.ACTION_WIFI_SETTINGS);
                break;
            case APPS:
                host.apps(false);
                break;
            case SETTINGS:
                host.quick();
                break;
        }
    }

    private void settings(String action) {
        // Some TV firmwares expose only the main settings activity to third-party apps.
        if (!host.tryOpen(new Intent(action))) {
            if (host.tryOpen(new Intent(Settings.ACTION_SETTINGS)))
                host.message("Раздел доступен через настройки телевизора");
            else host.message("Настройки недоступны на этом телевизоре");
        }
    }

    private void inputs() {
        panel.begin("Входы", () -> show(ControlBar.Action.INPUTS));
        panel.detail("Выбор не меняет вход Xbox");
        List<TvInputInfo> ports = catalog.hdmiPorts();
        for (TvInputInfo port : ports) {
            String id = port.getId();
            String state = catalog.inputStatus(id);
            panel.add(
                    R.drawable.menu_hdmi,
                    catalog.label(port) + "  ·  " + state,
                    () -> {
                        if (!host.tryOpen(catalog.input(id)))
                            host.message("Проверьте подключение HDMI");
                    });
        }
        if (ports.isEmpty()) panel.detail("Телевизор не сообщает о входах HDMI");
        panel.add(
                R.drawable.storage,
                screen.usb ? "Флешка  ·  подключена" : "Флешка  ·  нет носителя",
                () -> host.launch(Catalog.USB));
    }

    private void recent() {
        panel.begin("Недавние", () -> show(ControlBar.Action.RECENT));
        boolean enabled = prefs.getBoolean("history", false);
        if (enabled) {
            List<Catalog.Item> entries = catalog.recent();
            panel.detail(
                    entries.isEmpty()
                            ? "Запустите приложение через Аврору"
                            : "До пяти запусков из Авроры");
            for (Catalog.Item item : entries) panel.add(item.label, () -> host.launch(item.id));
            if (!entries.isEmpty())
                panel.add(
                        "Очистить список",
                        () -> {
                            prefs.edit().remove("recent").apply();
                            recent();
                        });
        } else panel.detail("До пяти запусков только на этом ТВ");
        panel.add(
                enabled ? "Выключить и очистить" : "Включить историю",
                () -> {
                    prefs.edit().putBoolean("history", !enabled).remove("recent").apply();
                    recent();
                });
    }

    private void artOptions() {
        panel.begin("Арт-режим", () -> show(ControlBar.Action.ART));
        panel.detail("Выход  ·  OK, стрелки или Назад");
        panel.add(R.drawable.menu_theme, "Показать сейчас", this::enterArt);
        int minutes = prefs.getInt("artMinutes", 0);
        panel.add(
                "Автозапуск  ·  " + (minutes == 0 ? "выкл" : minutes + " мин"),
                () -> {
                    panel.begin("Автозапуск", () -> artRow(1));
                    panel.detail("При бездействии на главном экране");
                    for (int delay : new int[] {0, 2, 5, 10}) {
                        panel.add(
                                (minutes == delay ? "✓  " : "")
                                        + (delay == 0 ? "Выключен" : "Через " + delay + " мин"),
                                () -> {
                                    prefs.edit().putInt("artMinutes", delay).apply();
                                    resetTimer();
                                    artRow(1);
                                });
                    }
                });
        artOption("artInfo", "Часы и погода", true);
        artOption("artDim", "Приглушить фон", false);
        boolean photos = prefs.getBoolean("artPhotos", false);
        panel.add(
                "Фото с флешки" + (photos ? "  ·  вкл" : "  ·  выкл"),
                () -> {
                    if (!photos && !host.photoAccess()) return;
                    prefs.edit().putBoolean("artPhotos", !photos).apply();
                    artRow(panel.index);
                });
    }

    private void artRow(int row) {
        artOptions();
        panel.move(row);
    }

    private void artOption(String key, String label, boolean initial) {
        boolean on = prefs.getBoolean(key, initial);
        panel.add(
                label + (on ? "  ·  вкл" : "  ·  выкл"),
                () -> {
                    prefs.edit().putBoolean(key, !on).apply();
                    artRow(panel.index);
                });
    }
}
