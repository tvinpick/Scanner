package app.aurora.tv;

import android.os.Handler;
import android.os.Looper;
import android.text.Html;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Feeds {
    private static final String METEO =
            "https://api.open-meteo.com/v1/forecast?latitude=49.95&longitude=11.58&current=temperature_2m,weather_code"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=Europe%2FBerlin&forecast_days=3";
    private static final String CHANNEL = "https://t.me/s/Bayreuth24";
    private static final Pattern TEXT =
            Pattern.compile(
                    "<div\\b[^>]*class=[\"'][^\"']*\\btgme_widget_message_text\\b[^\"']*[\"'][^>]*>(.*?)</div>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private final Dashboard screen;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation;

    private final android.content.SharedPreferences prefs;

    Feeds(Dashboard screen, android.content.SharedPreferences prefs) {
        this.screen = screen;
        this.prefs = prefs;
        cached(System.currentTimeMillis());
    }

    /** Последняя удачная погода: сразу при запуске и когда нет сети. */
    boolean cached(long now) {
        long time = prefs.getLong("weatherTime", 0);
        if (now < time || now - time > 12 * 3600_000L) return false;
        try {
            weather(new JSONObject(prefs.getString("weatherCache", "")), time, now);
            return true;
        } catch (org.json.JSONException | RuntimeException bad) {
            return false;
        }
    }

    private void weather(JSONObject all, long time, long now) throws org.json.JSONException {
        JSONObject current = all.getJSONObject("current");
        String degrees = Math.round(current.getDouble("temperature_2m")) + "°";
        int icon = icon(current.getInt("weather_code"));
        List<Integer> icons = new ArrayList<>();
        List<String> range = new ArrayList<>();
        JSONObject daily = all.optJSONObject("daily");
        if (daily != null) {
            org.json.JSONArray days = daily.getJSONArray("time");
            org.json.JSONArray codes = daily.getJSONArray("weather_code");
            org.json.JSONArray hi = daily.getJSONArray("temperature_2m_max");
            org.json.JSONArray lo = daily.getJSONArray("temperature_2m_min");
            String today =
                    new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
                            .format(new java.util.Date(now));
            for (int d = 0; d < Math.min(3, codes.length()); d++) {
                // После полуночи вчерашний день из старых данных не должен стать «Сегодня»
                if (days.getString(d).compareTo(today) < 0) continue;
                icons.add(icon(codes.getInt(d)));
                range.add(Math.round(hi.getDouble(d)) + "° / " + Math.round(lo.getDouble(d)) + "°");
            }
        }
        int[] dayIcons = new int[icons.size()];
        for (int d = 0; d < dayIcons.length; d++) dayIcons[d] = icons.get(d);
        screen.temperature = degrees;
        screen.weatherIcon = icon;
        screen.dayIcons = dayIcons;
        screen.dayRange = range.toArray(new String[0]);
        screen.weatherTime =
                now - time < 45 * 60_000L
                        ? ""
                        : new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT)
                                .format(new java.util.Date(time));
        screen.redraw();
    }

    void refresh(boolean weather, boolean news) {
        int request = ++generation;
        if (!news) screen.headlines("");
        if (!news && !weather) return;
        worker.execute(
                () -> {
                    if (request != generation) return;
                    if (weather) {
                        try {
                            String raw = get(METEO);
                            JSONObject all = new JSONObject(raw);
                            ui.post(
                                    () -> {
                                        if (request != generation) return;
                                        long now = System.currentTimeMillis();
                                        try {
                                            weather(all, now, now);
                                            prefs.edit()
                                                    .putString("weatherCache", raw)
                                                    .putLong("weatherTime", now)
                                                    .apply();
                                        } catch (org.json.JSONException odd) {
                                            cached(now);
                                        }
                                    });
                        } catch (Exception offline) {
                            ui.post(
                                    () -> {
                                        if (request == generation && !cached(System.currentTimeMillis())) {
                                            screen.weatherTime = "";
                                            screen.temperature = "–°";
                                            screen.weatherIcon = R.drawable.cloud;
                                            screen.redraw();
                                        }
                                    });
                        }
                    }
                    if (news && request == generation) {
                        String text;
                        try {
                            text = titles(get(CHANNEL));
                        } catch (IOException | RuntimeException unavailable) {
                            text = "";
                        }
                        String result = text;
                        ui.post(
                                () -> {
                                    if (request == generation) {
                                        screen.headlines(result);
                                    }
                                });
                    }
                });
    }

    void destroy() {
        generation++;
        worker.shutdownNow();
    }

    static int icon(int code) {
        if (code == 0) return R.drawable.sun;
        if (code <= 2) return R.drawable.partly;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return R.drawable.snow;
        if (code >= 51) return R.drawable.rain;
        return R.drawable.cloud;
    }

    static String titles(String page) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        Matcher matcher = TEXT.matcher(page);
        while (matcher.find()) {
            String first = matcher.group(1).split("(?i)<br\\b[^>]*>", 2)[0];
            String title = Html.fromHtml(first, Html.FROM_HTML_MODE_COMPACT).toString().trim();
            if (title.length() > 5 && title.length() <= 210) {
                // Telegram lists posts oldest first. Keep the last occurrence in that order.
                unique.remove(title);
                unique.add(title);
            }
        }
        List<String> titles = new ArrayList<>(unique);
        Collections.reverse(titles);
        if (titles.isEmpty()) return "";
        return "Байройт 24     •     "
                + android.text.TextUtils.join(
                        "     •     ", titles.subList(0, Math.min(8, titles.size())));
    }

    private static String get(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(6000);
        conn.setInstanceFollowRedirects(false);
        try {
            if (conn.getResponseCode() != 200)
                throw new IOException("HTTP " + conn.getResponseCode());
            try (InputStream input = conn.getInputStream();
                    ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[8192];
                int n;
                while ((n = input.read(chunk)) != -1) {
                    if (buf.size() + n > 1_500_000) throw new IOException("Response too large");
                    buf.write(chunk, 0, n);
                }
                return new String(buf.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }
}
