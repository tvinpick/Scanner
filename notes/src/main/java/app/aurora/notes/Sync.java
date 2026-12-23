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
    private static final Object LOCK = new Object();

    private Sync() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("notes", Context.MODE_PRIVATE);
    }

    /** Есть изменения — попросить систему запустить обмен, как только будет Wi-Fi. */
    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        JobInfo job =
                new JobInfo.Builder(JOB, new ComponentName(c, SyncJob.class))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                        .setPersisted(true)
                        .setBackoffCriteria(10 * 60_000L, JobInfo.BACKOFF_POLICY_LINEAR)
                        .build();
        js.schedule(job);
    }

    static void status(Context c, String text) {
        prefs(c).edit().putString("status", text).apply();
    }

    /** Вызывать не из главного потока. true — всё совпадает с телевизором. */
    static boolean run(Context c) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(c);
            String key = p.getString("key", "");
            if (!key.matches("\\d{8}")) {
                status(c, "Введите код с телевизора");
                return true; // без кода повторять бесполезно
            }
            String host = p.getString("host", "");
            String remote = host.isEmpty() ? null : get(host, key);
            if (remote == null) {
                String found = discover(c);
                if (found != null && !found.equals(host)) {
                    host = found;
                    remote = get(host, key);
                }
            }
            if (remote == null) {
                status(c, "Ждёт домашнего Wi-Fi с телевизором");
                return false;
            }
            if (remote.equals("403")) {
                status(c, "Телевизор не принял код — проверьте его");
                return true;
            }
            try {
                JSONObject base = new JSONObject(p.getString("base", EMPTY));
                JSONObject local = new JSONObject(p.getString("local", EMPTY));
                JSONObject merged = Merge.merge(base, local, new JSONObject(remote));
                if (!post(host, key, "/planner/set", merged.toString()).equals("200")) {
                    status(c, "Телевизор не сохранил изменения");
                    return false;
                }
                // телевизор мог дописать номера записям — берём его итог как общий
                String saved = get(host, key);
                String result = saved == null || saved.equals("403") ? merged.toString() : saved;
                p.edit()
                        .putString("host", host)
                        .putString("base", result)
                        .putString("local", result)
                        .putString("status", "Синхронизировано · " + new SimpleDateFormat("d MMM, HH:mm", new Locale("ru")).format(new Date()))
                        .commit();
                return true;
            } catch (Exception e) {
                status(c, "Ошибка обмена: " + e.getClass().getSimpleName());
                return false;
            }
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
