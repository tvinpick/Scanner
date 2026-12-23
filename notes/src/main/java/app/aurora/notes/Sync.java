package app.aurora.notes;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Обмен заметками с телевизором: найти Аврору в домашней сети, слить изменения, отправить. */
final class Sync {
    static final String EMPTY = "{\"notes\":[],\"events\":[]}";
    private static final int JOB = 1;
    private static final Object LOCK = new Object(); // один обмен за раз
    private static final Object STATE = new Object(); // короткие чтения и записи списка
    private static final long RETRY = 15 * 60_000L;

    private Sync() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("notes", Context.MODE_PRIVATE);
    }

    /** Есть изменения: обмен при первом же Wi-Fi, а если он чужой — повтор через 15 минут. */
    static void schedule(Context c, boolean again) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        JobInfo.Builder job =
                new JobInfo.Builder(JOB, new ComponentName(c, SyncJob.class))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                        .setPersisted(true);
        // Встроенный повтор системы растягивает паузы до пяти часов, поэтому считаем их сами
        if (again) job.setMinimumLatency(RETRY);
        js.schedule(job.build());
    }

    static void status(Context c, String text) {
        prefs(c).edit().putString("status", text).apply();
    }

    /** Правка списка на телефоне. Общий замок с обменом: запись не потеряется посреди отправки. */
    interface Edit {
        JSONObject apply(JSONObject plan) throws Exception;
    }

    static boolean edit(Context c, Edit edit) {
        synchronized (STATE) {
            SharedPreferences p = prefs(c);
            try {
                JSONObject next = edit.apply(new JSONObject(p.getString("local", EMPTY)));
                return next != null && p.edit().putString("local", next.toString()).commit();
            } catch (Exception e) {
                return false;
            }
        }
    }

    /** Новый код значит, что Аврору переустановили: её пустой список не должен стереть телефонный. */
    static void key(Context c, String key) {
        synchronized (STATE) {
            SharedPreferences p = prefs(c);
            if (key.equals(p.getString("key", ""))) return;
            p.edit().putString("key", key).putString("base", EMPTY).commit();
        }
    }

    /** Адрес телевизора, который ответил на запрос, вместе с ответом: {адрес, ответ} или null. */
    private static String[] reach(Context c, String key, String path) {
        SharedPreferences p = prefs(c);
        String host = p.getString("host", "");
        String answer = host.isEmpty() ? null : post(host, key, path, "");
        if (answer == null) {
            String found = discover(c);
            if (found != null) {
                host = found;
                answer = post(host, key, path, "");
            }
        }
        if (answer == null) return null;
        p.edit().putString("host", host).commit();
        return new String[] {host, answer};
    }

    /** Вызывать не из главного потока. true — всё совпадает с телевизором. */
    static boolean run(Context c) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(c);
            // Второй проход нужен, если заметку добавили, пока шёл первый
            for (int pass = 0; pass < 3; pass++) {
                String key, before, base;
                synchronized (STATE) {
                    key = p.getString("key", "");
                }
                if (!key.matches("\\d{8}")) {
                    status(c, "Введите код с телевизора");
                    return true; // без кода повторять бесполезно
                }
                String[] tv = reach(c, key, "/planner/get");
                if (tv == null) {
                    status(c, "Ждёт домашнего Wi-Fi с телевизором");
                    return false;
                }
                if (tv[1].equals("403")) {
                    status(c, "Телевизор не принял код — проверьте его");
                    return true;
                }
                try {
                    synchronized (STATE) {
                        if (!key.equals(p.getString("key", ""))) continue;
                        before = p.getString("local", EMPTY);
                        base = p.getString("base", EMPTY);
                    }
                    JSONObject merged =
                            Merge.merge(new JSONObject(base), new JSONObject(before), new JSONObject(tv[1]));
                    if (!"200".equals(post(tv[0], key, "/planner/set", merged.toString()))) {
                        status(c, "Телевизор не сохранил изменения");
                        return false;
                    }
                    // телевизор убирает прошедшее и дописывает номера: берём его итог как общий
                    String saved = get(tv[0], key);
                    JSONObject result = saved == null || saved.equals("403") ? merged : new JSONObject(saved);
                    synchronized (STATE) {
                        if (!key.equals(p.getString("key", ""))) continue;
                        String now = p.getString("local", EMPTY);
                        boolean same = now.equals(before);
                        JSONObject local =
                                same ? result : Merge.merge(new JSONObject(before), new JSONObject(now), result);
                        p.edit()
                                .putString("base", result.toString())
                                .putString("local", local.toString())
                                .putString("status", "Синхронизировано · " + stamp())
                                .commit();
                        if (same) return true;
                    }
                } catch (Exception e) {
                    status(c, "Ошибка обмена: " + e.getClass().getSimpleName());
                    return false;
                }
            }
            return false;
        }
    }

    private static String stamp() {
        return new SimpleDateFormat("d MMM, HH:mm", new Locale("ru")).format(new Date());
    }

    /** Копия настроек Авроры на телефон или обратно. Возвращает текст для экрана. */
    static String settings(Context c, boolean restore) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(c);
            String key = p.getString("key", "");
            if (!key.matches("\\d{8}")) return "Сначала введите код с телевизора";
            String copy = p.getString("settings", "");
            if (restore && copy.isEmpty()) return "Копии ещё нет";
            String[] tv = reach(c, key, "/settings/get");
            if (tv == null) return "Телевизор не найден. Нужна домашняя сеть и свежая Аврора";
            if (tv[1].equals("403")) return "Телевизор не принял код";
            if (restore)
                return "200".equals(post(tv[0], key, "/settings/set", copy))
                        ? "Настройки возвращены на телевизор"
                        : "Телевизор не принял копию";
            if (!tv[1].startsWith("{\"")) return "Обновите Аврору на телевизоре";
            p.edit().putString("settings", tv[1]).putString("settingsDate", stamp()).commit();
            return "Копия сохранена на телефоне";
        }
    }

    private static String get(String host, String key) {
        String r = post(host, key, "/planner/get", "");
        return r == null || r.equals("403") || r.startsWith("{") ? r : null;
    }

    /** Ответ: тело JSON, код "200"/"403" или null, если телевизор недоступен. */
    private static String post(String host, String key, String path, String body) {
        HttpURLConnection http = null;
        try {
            http = (HttpURLConnection) new URL("http://" + host + ":8424" + path).openConnection();
            http.setConnectTimeout(2500);
            http.setReadTimeout(4000);
            http.setRequestMethod("POST");
            http.setRequestProperty("X-Aurora-App", key);
            http.setRequestProperty("Content-Type", "application/json");
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            http.setDoOutput(true);
            http.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = http.getOutputStream()) {
                out.write(data);
            }
            int code = http.getResponseCode();
            if (code == 403) return "403";
            if (code != 200) return null;
            try (InputStream in = http.getInputStream(); ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0) buf.write(b, 0, n);
                String text = buf.toString("UTF-8");
                return text.isEmpty() ? "200" : text;
            }
        } catch (IOException e) {
            return null;
        } finally {
            if (http != null) http.disconnect();
        }
    }

    /** Ищет Аврору в сети по имени службы «_aurora._tcp». */
    static String discover(Context c) {
        NsdManager nsd = c.getSystemService(NsdManager.class);
        WifiManager wifi = c.getApplicationContext().getSystemService(WifiManager.class);
        if (nsd == null) return null;
        WifiManager.MulticastLock lock = wifi == null ? null : wifi.createMulticastLock("aurora");
        if (lock != null) lock.acquire();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> found = new AtomicReference<>();
        NsdManager.DiscoveryListener listener =
                new NsdManager.DiscoveryListener() {
                    @Override
                    public void onServiceFound(NsdServiceInfo info) {
                        if (!info.getServiceType().contains("_aurora._tcp")) return;
                        nsd.resolveService(
                                info,
                                new NsdManager.ResolveListener() {
                                    @Override
                                    public void onResolveFailed(NsdServiceInfo s, int e) {}

                                    @Override
                                    public void onServiceResolved(NsdServiceInfo s) {
                                        InetAddress a = s.getHost();
                                        if (a != null && found.compareAndSet(null, a.getHostAddress())) done.countDown();
                                    }
                                });
                    }

                    @Override
                    public void onStartDiscoveryFailed(String t, int e) {
                        done.countDown();
                    }

                    @Override
                    public void onStopDiscoveryFailed(String t, int e) {}

                    @Override
                    public void onDiscoveryStarted(String t) {}

                    @Override
                    public void onDiscoveryStopped(String t) {}

                    @Override
                    public void onServiceLost(NsdServiceInfo s) {}
                };
        try {
            nsd.discoverServices("_aurora._tcp", NsdManager.PROTOCOL_DNS_SD, listener);
            done.await(6, TimeUnit.SECONDS);
        } catch (InterruptedException | RuntimeException ignored) {
        } finally {
            try {
                nsd.stopServiceDiscovery(listener);
            } catch (RuntimeException ignored) {
            }
            if (lock != null) lock.release();
        }
        return found.get();
    }
}
