package app.aurora.tv;

import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Новая сборка из своей ветки на GitHub. Подпись проверяет сам Android: чужой APK он не поставит. */
final class Updater {
    private static final String ROOT =
            "https://raw.githubusercontent.com/tvinpick/Scanner/builds-aurora/";
    private static final String DONE = "app.aurora.tv.INSTALL";
    private static final Pattern STATUS = Pattern.compile("^(\\w+) · (\\d{1,7}) · [0-9a-f]{40}\\s*$");
    private static final int LIMIT = 80_000_000;

    private final Context context;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Consumer<String> report = text -> {};
    private boolean busy, closed;
    private final BroadcastReceiver result =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    int code =
                            intent.getIntExtra(
                                    PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                    if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                        try {
                            context.startActivity(confirm);
                            report.accept("Подтвердите установку на экране");
                        } catch (RuntimeException e) {
                            report.accept("Телевизор не открыл окно установки");
                        }
                    } else if (code == PackageInstaller.STATUS_FAILURE_ABORTED)
                        report.accept("Установка отменена");
                    else if (code != PackageInstaller.STATUS_SUCCESS)
                        report.accept("Не установлено. Поставьте сборку вручную");
                }
            };

    Updater(Context context) {
        this.context = context;
        IntentFilter filter = new IntentFilter(DONE);
        String own = "app.aurora.tv.permission.INSTALL_RESULT";
        if (Build.VERSION.SDK_INT >= 33)
            context.registerReceiver(result, filter, own, null, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(result, filter, own, null);
    }

    void destroy() {
        closed = true;
        context.unregisterReceiver(result);
        worker.shutdownNow();
    }

    int current() {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException impossible) {
            return Integer.MAX_VALUE;
        }
    }

    /** Номер готовой сборки, 0 если последняя не удалась, -1 если ответ непонятен. */
    static int parse(String status) {
        Matcher m = STATUS.matcher(status);
        if (!m.matches()) return -1;
        return m.group(1).equals("success") ? Integer.parseInt(m.group(2)) : 0;
    }

    /** Ответ: номер сборки, 0, или -1 без связи. */
    void check(Consumer<Integer> answer) {
        worker.execute(
                () -> {
                    int build;
                    try (InputStream in = open("status.txt").getInputStream()) {
                        byte[] data = new byte[200];
                        int n = 0, got;
                        while (n < data.length && (got = in.read(data, n, data.length - n)) > 0) n += got;
                        build = parse(new String(data, 0, n, StandardCharsets.UTF_8));
                    } catch (IOException | RuntimeException offline) {
                        build = -1;
                    }
                    int value = build;
                    post(() -> answer.accept(value));
                });
    }

    void install(Consumer<String> report) {
        this.report = report;
        if (busy) return;
        busy = true;
        report.accept("Скачиваю…");
        worker.execute(
                () -> {
                    String problem = null;
                    File apk = new File(context.getCacheDir(), "update.apk");
                    try {
                        download(apk);
                        PackageInfo info =
                                context.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
                        if (info == null || !context.getPackageName().equals(info.packageName))
                            problem = "Файл повреждён. Попробуйте ещё раз";
                        else if (info.versionCode <= current())
                            problem = "GitHub ещё отдаёт старый файл. Повторите через 5 минут";
                        else commit(apk);
                    } catch (IOException | RuntimeException e) {
                        problem = "Не удалось скачать. Проверьте интернет";
                    } finally {
                        apk.delete();
                    }
                    String text = problem;
                    post(
                            () -> {
                                busy = false;
                                if (text != null) this.report.accept(text);
                            });
                });
    }

    private void post(Runnable action) {
        ui.post(
                () -> {
                    if (!closed) action.run();
                });
    }

    private static HttpURLConnection open(String file) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(ROOT + file).openConnection();
        http.setConnectTimeout(8000);
        http.setReadTimeout(15000);
        http.setUseCaches(false);
        if (http.getResponseCode() != 200) throw new IOException("HTTP " + http.getResponseCode());
        return http;
    }

    private void download(File target) throws IOException {
        HttpURLConnection http = open("TvLauncher.apk");
        int size = http.getContentLength(), done = 0, shown = 0;
        try (InputStream in = http.getInputStream(); OutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                if ((done += n) > LIMIT) throw new IOException("Too large");
                out.write(buf, 0, n);
                int percent = size > 0 ? (int) (done * 100L / size) : 0;
                if (percent >= shown + 5) {
                    shown = percent;
                    post(() -> report.accept("Скачиваю…  " + percent + "%"));
                }
            }
        } finally {
            http.disconnect();
        }
        if (size > 0 && done != size) throw new IOException("Incomplete");
    }

    private void commit(File apk) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk);
                    OutputStream out = session.openWrite("aurora", 0, apk.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
            }
            // Система дописывает в этот ответ окно подтверждения, поэтому он изменяемый, но адресован только нам
            PendingIntent answer =
                    PendingIntent.getBroadcast(
                            context,
                            id,
                            new Intent(DONE).setPackage(context.getPackageName()),
                            PendingIntent.FLAG_UPDATE_CURRENT
                                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
            session.commit(answer.getIntentSender());
        }
    }
}
