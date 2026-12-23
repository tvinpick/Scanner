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

    Feeds(Dashboard screen) {
        this.screen = screen;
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
                            JSONObject all = new JSONObject(get(METEO));
                            JSONObject current = all.getJSONObject("current");
                            int[] days = new int[0];
                            String[] range = new String[0];
                            JSONObject daily = all.optJSONObject("daily");
                            if (daily != null) {
                                org.json.JSONArray codes = daily.getJSONArray("weather_code");
                                org.json.JSONArray hi = daily.getJSONArray("temperature_2m_max");
                                org.json.JSONArray lo = daily.getJSONArray("temperature_2m_min");
                                int n = Math.min(3, codes.length());
                                days = new int[n];
                                range = new String[n];
                                for (int d = 0; d < n; d++) {
                                    days[d] = icon(codes.getInt(d));
                                    range[d] = Math.round(hi.getDouble(d)) + "° / " + Math.round(lo.getDouble(d)) + "°";
                                }
                            }
                            int[] dayIcons = days;
                            String[] dayRange = range;
                            String degrees = Math.round(current.getDouble("temperature_2m")) + "°";
                            int icon = icon(current.getInt("weather_code"));
                            ui.post(
                                    () -> {
                                        if (request == generation) {
                                            screen.temperature = degrees;
                                            screen.weatherIcon = icon;
                                            screen.dayIcons = dayIcons;
                                            screen.dayRange = dayRange;
                                            screen.redraw();
                                        }
                                    });
                        } catch (Exception offline) {
                            ui.post(
                                    () -> {
                                        if (request == generation) {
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
