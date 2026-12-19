package com.tvinpick.tvshellscan;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Журнал нажатий и событий (последние MAX строк), общий для экрана и сервиса. */
final class KeyLog {
    private static final int MAX = 80;
    private static final String PREFS = "keylog", KEY = "lines";
    private static String lastWindow = "";

    private KeyLog() {}

    static synchronized void add(Context c, String text) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String all = p.getString(KEY, "");
        all = all.isEmpty() ? time + "  " + text : all + "\n" + time + "  " + text;
        String[] lines = all.split("\n");
        if (lines.length > MAX) {
            StringBuilder sb = new StringBuilder();
            for (int i = lines.length - MAX; i < lines.length; i++) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(lines[i]);
            }
            all = sb.toString();
        }
        p.edit().putString(KEY, all).apply();
    }

    /** Окна пишем только при смене, чтобы не забивать журнал. */
    static synchronized void window(Context c, String text) {
        if (text.equals(lastWindow)) return;
        lastWindow = text;
        add(c, "окно: " + text);
    }

    static synchronized String read(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
    }

    static synchronized void clear(Context c) {
        lastWindow = "";
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply();
    }
}
