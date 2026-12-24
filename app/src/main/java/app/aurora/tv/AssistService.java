package app.aurora.tv;

import android.app.*;
import android.content.*;
import android.media.tv.TvInputManager;
import android.net.*;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.*;
import android.provider.Settings;
import android.widget.Toast;

import java.io.*;
import java.net.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AssistService extends Service {
    private static final String CHANNEL = "control";
    static volatile HomeActivity foreground;
    static volatile String status = "Подключение…";
    /** Показать пример карточки при следующем запуске службы. */
    static volatile boolean demo;
    /** Настройки вернули с телефона, пока главный экран был закрыт. */
    static volatile boolean restored;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Catalog catalog;
    private Reminders reminders;
    private ConnectivityManager network;
    private boolean listening, watching, connected;
    private String port;
    private volatile Remote active;
    private volatile int generation;

    private final ConnectivityManager.NetworkCallback changes =
            new ConnectivityManager.NetworkCallback() {
                @Override
                public void onLinkPropertiesChanged(Network n, LinkProperties properties) {
                    ui.post(
                            () -> {
                                if (listening) bindRemote();
                            });
                }

                @Override
                public void onLost(Network n) {
                    ui.post(
                            () -> {
                                if (listening) bindRemote();
                            });
                }
            };

    private final TvInputManager.TvInputCallback hdmi =
            new TvInputManager.TvInputCallback() {
                @Override
                public void onInputStateChanged(String id, int state) {
                    if (!watching || !id.equals(port)) return;
                    boolean previous = connected;
                    connected = state == TvInputManager.INPUT_STATE_CONNECTED;
                    if (connected && !previous) launch(Catalog.XBOX);
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();
        catalog = new Catalog(this);
        reminders = new Reminders(this, catalog.prefs, ui);
        network = getSystemService(ConnectivityManager.class);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(
                    new NotificationChannel(
                            CHANNEL, "Пульт и Xbox", NotificationManager.IMPORTANCE_LOW));
        Notification.Builder builder =
                Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(this, CHANNEL)
                        : new Notification.Builder(this);
        PendingIntent open =
                PendingIntent.getActivity(
                        this,
                        0,
                        new Intent(this, HomeActivity.class),
                        PendingIntent.FLAG_IMMUTABLE);
        startForeground(
                24,
                builder.setSmallIcon(R.drawable.notification)
                        .setContentTitle("Аврора")
                        .setContentText("Фоновое управление включено")
                        .setContentIntent(open)
                        .setOngoing(true)
                        .build());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (watching) catalog.inputs.unregisterCallback(hdmi);
        port = catalog.xbox();
        watching = catalog.prefs.getBoolean("auto", false) && port != null;
        if (watching) {
            connected = catalog.connected(port);
            catalog.inputs.registerCallback(hdmi, ui);
        }
        boolean remote = catalog.prefs.getBoolean("remote", false);
        if (remote && !listening) {
            listening = true;
            network.registerDefaultNetworkCallback(changes);
            bindRemote();
        } else if (remote) {
            bindRemote(); // живой сервер не тронет, а упавший поднимет
        } else if (listening) {
            stopRemote();
        }
        if (catalog.prefs.getBoolean("reminders", false)) {
            reminders.start();
            if (demo) reminders.show("18:00  ·  Так будут выглядеть напоминания");
        } else reminders.stop();
        demo = false;
        if (!watching && !listening && !reminders.running()) stopSelf();
        return START_STICKY;
    }

    private InetAddress localAddress() {
        Network n = network.getActiveNetwork();
        if (n == null) return null;
        NetworkCapabilities caps = network.getNetworkCapabilities(n);
        LinkProperties link = network.getLinkProperties(n);
        if (link == null
                || caps == null
                || !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null;
        for (LinkAddress entry : link.getLinkAddresses()) {
            InetAddress addr = entry.getAddress();
            if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) return addr;
        }
        return null;
    }

    private InetAddress bound;

    private void bindRemote() {
        InetAddress address = localAddress();
        if (address != null && address.equals(bound) && active != null) return;
        closeSocket();
        bound = address;
        if (address == null) {
            status = "Нужна домашняя сеть Wi-Fi или LAN";
            return;
        }
        status = "Подключение…";
        int ticket = generation;
        worker.execute(
                () -> {
                    try (InputStream input = getAssets().open("remote.html");
                            ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                        byte[] bytes = new byte[4096];
                        int n;
                        while ((n = input.read(bytes)) != -1) out.write(bytes, 0, n);
                        if (ticket != generation) return;
                        try (Remote server =
                                new Remote(address, 8424, out.toByteArray(), this::dispatch, planner)) {
                            active = server;
                            if (ticket != generation) return;
                            status = server.connection();
                            announce(true);
                            server.serve();
                        }
                    } catch (IOException e) {
                        if (ticket == generation) status = "Порт 8424 недоступен";
                    } finally {
                        active = null;
                    }
                });
    }

    private boolean dispatch(String key) {
        boolean shortcut =
                key.equals("xbox")
                        || key.equals("youtube")
                        || key.equals("usb")
                        || key.equals("home");
        if (foreground == null && (!shortcut || !Settings.canDrawOverlays(this))) return false;
        ui.post(
                () -> {
                    if (!listening) return;
                    if (key.equals("home") && foreground != null) {
                        foreground.remote("home");
                    } else if (shortcut)
                        launch(
                                key.equals("youtube")
                                        ? Catalog.YOUTUBE
                                        : key.equals("xbox") ? Catalog.XBOX : key);
                    else if (foreground != null) foreground.remote(key);
                });
        return true;
    }

    /** Постоянный код приложения «Заметки»: создаётся один раз и не меняется при перезапуске. */
    static String appKey(SharedPreferences prefs) {
        String key = prefs.getString("appKey", "");
        if (!key.matches("\\d{8}")) {
            key = String.format(java.util.Locale.ROOT, "%08d", new java.security.SecureRandom().nextInt(100_000_000));
            prefs.edit().putString("appKey", key).commit();
        }
        return key;
    }

    private final Remote.Store planner =
            new Remote.Store() {
                @Override
                public String appKey() {
                    return AssistService.appKey(catalog.prefs);
                }

                @Override
                public String load() {
                    long now = System.currentTimeMillis();
                    String json =
                            Planner.toJson(
                                    Planner.fresh(Planner.notes(catalog.prefs.getString("notes", "[]")), now),
                                    Planner.freshEvents(
                                            Planner.events(catalog.prefs.getString("events", Planner.DEFAULT_EVENTS)), now));
                    // Номера записей и уборка старого должны сохраниться, иначе следующий ответ будет другим
                    String[] same = Planner.accept(json);
                    if (same != null)
                        catalog.prefs.edit().putString("notes", same[0]).putString("events", same[1]).commit();
                    return json;
                }

                @Override
                public String settings() {
                    return Backup.save(catalog.prefs);
                }

                @Override
                public boolean settings(String body) {
                    if (!Backup.load(catalog.prefs, body)) return false;
                    ui.post(
                            () -> {
                                HomeActivity home = foreground;
                                if (home != null) home.recreate();
                                else restored = true;
                            });
                    return true;
                }

                @Override
                public boolean save(String body) {
                    String[] clean = Planner.accept(body);
                    if (clean == null) return false;
                    catalog.prefs.edit().putString("notes", clean[0]).putString("events", clean[1]).commit();
                    ui.post(
                            () -> {
                                if (reminders.running()) reminders.check();
                                HomeActivity home = foreground;
                                if (home != null) home.plannerChanged();
                            });
                    return true;
                }
            };

    private void launch(String id) {
        if (foreground == null && !Settings.canDrawOverlays(this)) return;
        Intent launch =
                id.equals("home")
                        ? new Intent(this, HomeActivity.class)
                                .setAction(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_HOME)
                                .putExtra(HomeActivity.FROM_HOME_KEY, true)
                                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                        : catalog.launch(id);
        try {
            if (launch == null) throw new ActivityNotFoundException();
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            catalog.remember(id);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "Проверьте приложение или вход HDMI", Toast.LENGTH_SHORT).show();
        }
    }

    private NsdManager.RegistrationListener announced;

    /** Телефонное приложение находит ТВ по имени в сети, даже если адрес поменялся. */
    private void announce(boolean on) {
        ui.post(
                () -> {
                    NsdManager nsd = (NsdManager) getSystemService(NSD_SERVICE);
                    if (nsd == null) return;
                    if (announced != null) {
                        try {
                            nsd.unregisterService(announced);
                        } catch (IllegalArgumentException ignored) {
                        }
                        announced = null;
                    }
                    if (!on) return;
                    NsdServiceInfo info = new NsdServiceInfo();
                    info.setServiceName("Aurora TV");
                    info.setServiceType("_aurora._tcp");
                    info.setPort(8424);
                    announced =
                            new NsdManager.RegistrationListener() {
                                @Override
                                public void onRegistrationFailed(NsdServiceInfo s, int e) {}

                                @Override
                                public void onUnregistrationFailed(NsdServiceInfo s, int e) {}

                                @Override
                                public void onServiceRegistered(NsdServiceInfo s) {}

                                @Override
                                public void onServiceUnregistered(NsdServiceInfo s) {}
                            };
                    try {
                        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, announced);
                    } catch (RuntimeException e) {
                        announced = null;
                    }
                });
    }

    private void closeSocket() {
        announce(false);
        generation++;
        Remote server = active;
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
            }
        }
        status = "Пульт выключен";
    }

    private void stopRemote() {
        listening = false;
        network.unregisterNetworkCallback(changes);
        closeSocket();
    }

    @Override
    public void onDestroy() {
        if (watching) catalog.inputs.unregisterCallback(hdmi);
        if (listening) stopRemote();
        reminders.stop();
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
