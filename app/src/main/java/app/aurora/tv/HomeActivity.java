package app.aurora.tv;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.tv.TvInputInfo;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class HomeActivity extends Activity {
    private static final int MEDIA = 17, PICK = 18;
    private static final int PHOTOS = 77;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Catalog catalog;
    private Dashboard screen;
    private SonyIntro intro;
    // Android TV sets this extra for a physical HOME press. The phone remote uses it too.
    static final String FROM_HOME_KEY = "android.intent.extra.FROM_HOME_KEY";
    private long introPendingUntil;
    private boolean awaitingWake;
    private Panel panel;
    private ControlCenter controls;
    private int wakeKey = KeyEvent.KEYCODE_UNKNOWN;
    private Feeds feeds;
    private Media media;
    private boolean pressed, held, musicRequest, resumed;
    private long nextFetch;
    private Network lastInternet;
    private int scan;
    private String previousDate = "";
    private final Runnable tick =
            new Runnable() {
                @Override
                public void run() {
                    if (!resumed) return;
                    String date =
                            android.text.format.DateFormat.format(
                                            "yyyyMMdd", System.currentTimeMillis())
                                    .toString();
                    screen.time();
                    if (!previousDate.equals(date)) {
                        // onResume already populated the dashboard for the first tick.
                        if (!previousDate.isEmpty() && !screen.isEditing()) reload();
                        previousDate = date;
                        calendarTheme();
                    }
                    status();
                    if (SystemClock.elapsedRealtime() >= nextFetch) refresh();
                    ui.postDelayed(this, 60020 - System.currentTimeMillis() % 60000);
                }
            };
    private final BroadcastReceiver power =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                        intro.finish();
                        controls.pause();
                        introPendingUntil = 0;
                        awaitingWake = true;
                    } else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                        if (awaitingWake) {
                            awaitingWake = false;
                            // Screen-on and onResume can arrive in either order.
                            introPendingUntil = SystemClock.elapsedRealtime() + 3000;
                        }
                        // A pending boot can also precede the first screen-on event.
                        showIntroIfPending();
                        if (resumed) controls.resetTimer();
                    }
                }
            };
    private final BroadcastReceiver devices =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent event) {
                    status();
                    if (!screen.usb && media.playing()) media.stopMusic();
                }
            };
    private final ConnectivityManager.NetworkCallback networks =
            new ConnectivityManager.NetworkCallback() {
                private void changed() {
                    ui.post(
                            () -> {
                                if (!resumed) return;
                                status();
                                // Wi-Fi often becomes usable after HOME is already visible on wake.
                                if (lastInternet != null
                                        && SystemClock.elapsedRealtime() >= nextFetch) refresh();
                            });
                }

                @Override
                public void onAvailable(Network n) {
                    changed();
                }

                @Override
                public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) {
                    changed();
                }

                @Override
                public void onLost(Network n) {
                    changed();
                }
            };
    private ThemeGrid grid;
    private Slides slides;
    private Updater updater;

    void slides(boolean on) {
        if (slides == null) return;
        if (on) slides.start(() -> message("Фото на флешке не найдены"));
        else slides.stop();
    }

    /** Доступ к снимкам. false — система спрашивает разрешение, пункт нужно нажать ещё раз. */
    boolean photoAccess() {
        String permission =
                Build.VERSION.SDK_INT < 33
                        ? Manifest.permission.READ_EXTERNAL_STORAGE
                        : Manifest.permission.READ_MEDIA_IMAGES;
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return true;
        message("Разрешите доступ к фото и включите пункт ещё раз");
        requestPermissions(new String[] {permission}, PHOTOS);
        return false;
    }

    /** Праздничная тема приходит и уходит сама, когда меняется дата. */
    private void calendarTheme() {
        if (browsing() || screen.isEditing() || screen.arranging()) return;
        int want = ThemeGallery.effective(prefs, java.util.Calendar.getInstance());
        if (want != screen.gallery.scene().id) screen.gallery.apply(want, () -> {});
    }
    private final Runnable remoteStatus =
            new Runnable() {
                @Override
                public void run() {
                    if (resumed && panel.open() && prefs.getBoolean("remote", false)) {
                        panel.detail(AssistService.status);
                        ui.postDelayed(this, 1000);
                    }
                }
            };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        catalog = new Catalog(this);
        prefs = catalog.prefs;
        if (isBootLaunch(state)) introPendingUntil = SystemClock.elapsedRealtime() + 3000;
        else if (getIntent().hasCategory(Intent.CATEGORY_HOME)) overridePendingTransition(0, 0);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(android.graphics.Color.BLACK);
        FrameLayout home = new FrameLayout(this);
        root.addView(home);
        TextureView movie = new TextureView(this);
        movie.setVisibility(View.GONE);
        home.addView(movie);
        screen = new Dashboard(this, prefs);
        home.addView(screen);
        panel = new Panel(this, screen);
        home.addView(panel);
        grid = new ThemeGrid(this, screen);
        home.addView(grid);
        controls = new ControlCenter(this, screen, catalog, panel);
        home.addView(controls.bar);
        intro = new SonyIntro(home, screen);
        // Fade HOME over the stationary artwork. No second fading layer to darken the wave.
        root.addView(intro, 0);
        setContentView(root);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(power, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(power, filter);
        media = new Media(screen, movie, prefs, this::message);
        feeds = new Feeds(screen, prefs);
        slides = new Slides(screen, media);
        updater = new Updater(this);
        // Старые версии хранили только номер темы
        if (prefs.contains("theme") && !prefs.contains("themeName"))
            prefs.edit().putString("themeName", ThemeGallery.name(prefs.getInt("theme", 0))).apply();
    }

    private boolean isBootLaunch(Bundle state) {
        int boot;
        try {
            boot = Settings.Global.getInt(getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (SecurityException unavailable) {
            return false;
        }
        if (boot < 0) return false;
        int seen = prefs.getInt("launcherBoot", -1);
        if (boot == seen) return false;
        prefs.edit().putInt("launcherBoot", boot).apply();
        // A process restart, first install, or manual launch must never masquerade as power-on.
        Intent launch = getIntent();
        return seen >= 0
                && state == null
                && launch.hasCategory(Intent.CATEGORY_HOME)
                && !launch.getBooleanExtra(FROM_HOME_KEY, false)
                && SystemClock.elapsedRealtime() <= 180_000;
    }

    private void showIntroIfPending() {
        if (!resumed
                || introPendingUntil == 0
                || !getSystemService(PowerManager.class).isInteractive()) return;
        if (!screen.isEditing()
                && SystemClock.elapsedRealtime() <= introPendingUntil
                && enabled("intro")) {
            close();
            intro.play();
        }
        introPendingUntil = 0;
    }

    private void reload() {
        screen.reload(catalog.tiles());
    }

    private void refresh() {
        nextFetch = SystemClock.elapsedRealtime() + 15 * 60 * 1000;
        screen.newsEnabled(enabled("news"));
        feeds.refresh(
                !screen.parts.get("network").hidden || screen.widgetOn("forecast"),
                enabled("news") && !screen.parts.get("news").hidden);
    }

    private void status() {
        screen.usb = catalog.hasUsb();
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        Network active = manager.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : manager.getNetworkCapabilities(active);
        Network online =
                caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                        ? active
                        : null;
        if (online != null && !online.equals(lastInternet)) nextFetch = 0;
        lastInternet = online;
        screen.wifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        String link =
                screen.wifi
                        ? "Wi-Fi"
                        : caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                                ? "Ethernet"
                                : "Сеть";
        String status =
                active == null
                        ? "Сеть отключена"
                        : link + (online == null ? " без интернета" : "  ·  онлайн");
        controls.bar.status(
                status + (screen.usb ? "     /     USB подключена" : "     /     USB нет"));
        screen.redraw();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        overridePendingTransition(0, 0);
        home();
    }

    private void home() {
        introPendingUntil = 0;
        awaitingWake = false;
        intro.finish();
        pressed = false;
        close();
        if (screen.isEditing()) saveEdit();
        screen.select(screen.first());
        if (resumed) controls.resetTimer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        AssistService.foreground = this;
        // One PackageManager scan per return, including the first launch.
        catalog.reload();
        reload();
        screen.visible(true);
        media.visible(true);
        showIntroIfPending();
        controls.resetTimer();
        if (enabled("sounds")) media.sound();
        IntentFilter filter = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        filter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        filter.addAction(Intent.ACTION_MEDIA_REMOVED);
        filter.addAction(Intent.ACTION_MEDIA_EJECT);
        filter.addDataScheme("file");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(devices, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(devices, filter);
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networks);
        tick.run();
        updateService();
        if (AssistService.restored) {
            AssistService.restored = false;
            ui.post(this::recreate);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        controls.pause();
        intro.finish();
        pressed = false;
        if (AssistService.foreground == this) AssistService.foreground = null;
        close();
        ui.removeCallbacks(tick);
        screen.visible(false);
        media.visible(false);
        unregisterReceiver(devices);
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networks);
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (screen.isEditing()) {
            screen.save();
            nextFetch = 0;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(power);
        ui.removeCallbacksAndMessages(null);
        feeds.destroy();
        screen.gallery.destroy();
        grid.destroy();
        slides.stop();
        updater.destroy();
        media.destroy();
        super.onDestroy();
    }

    boolean canShowArt() {
        return resumed
                && !grid.open()
                && !pressed
                && !intro.playing()
                && getSystemService(PowerManager.class).isInteractive();
    }

    void close() {
        grid.close();
        controls.close();
        scan++;
        screen.gallery.cancel();
        ui.removeCallbacks(remoteStatus);
        panel.close();
    }

    private void menu(String name, Runnable parent) {
        grid.close();
        controls.close();
        scan++;
        screen.gallery.cancel();
        ui.removeCallbacks(remoteStatus);
        panel.begin(name, parent);
    }

    void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private boolean enabled(String key) {
        return prefs.getBoolean(key, false);
    }

    private void updateService() {
        Intent service = new Intent(this, AssistService.class);
        if (enabled("remote") || enabled("auto") || enabled("reminders")) {
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
                else startService(service);
            } catch (IllegalStateException | SecurityException e) {
                AssistService.status = "Запуск службы запрещён";
                message("Проверьте разрешения фоновой службы");
            }
        } else stopService(service);
    }

    /** Открыт выбор темы: сетка или просмотр на весь экран. */
    private boolean browsing() {
        return screen.gallery.open() || grid.open();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (down) controls.resetTimer();
        if (key == KeyEvent.KEYCODE_HOME) {
            if (down && event.getRepeatCount() == 0) home();
            return true;
        }
        boolean navigationKey =
                key == KeyEvent.KEYCODE_BACK
                        || key == KeyEvent.KEYCODE_ENTER
                        || key == KeyEvent.KEYCODE_NUMPAD_ENTER
                        || (key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_CENTER);
        if (navigationKey && wakeKey == key) {
            if (!down || event.getRepeatCount() > 0) {
                if (!down) wakeKey = KeyEvent.KEYCODE_UNKNOWN;
                return true;
            }
            wakeKey = KeyEvent.KEYCODE_UNKNOWN;
        }
        if (down && navigationKey && (intro.playing() || controls.wake())) {
            wakeKey = key;
            pressed = false;
            intro.finish();
            return true;
        }
        switch (key) {
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                if (down && event.getRepeatCount() == 0) {
                    pressed = true;
                    held = false;
                    if (!screen.isEditing()
                            && !browsing()
                            && !panel.open()
                            && !controls.bar.open()
                            && screen.tileSelected()) screen.pressTile(true);
                } else if (down && pressed && !held && event.getRepeatCount() > 0) {
                    held = true;
                    screen.pressTile(false);
                    if (!screen.isEditing()
                            && !browsing()
                            && !screen.arranging()
                            && !controls.bar.open()) quick();
                } else if (!down && pressed) {
                    screen.pressTile(false);
                    pressed = false;
                    if (!event.isCanceled() && !held) ok();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down) move(0, -1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) move(0, 1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down) move(-1, 0, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) move(1, 0, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (down && event.getRepeatCount() == 0) back();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                // Долгое нажатие ▶❚❚ открывает панель с «Приложениями» и «Настройками»
                if (down && event.getRepeatCount() == 1
                        && !screen.isEditing()
                        && !browsing()
                        && !screen.arranging()
                        && !panel.open()
                        && !controls.bar.open()) {
                    media.sound();
                    controls.show(ControlBar.Action.APPS);
                    return true;
                }
                return event.getRepeatCount() > 0 || super.dispatchKeyEvent(event);
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    void remote(String key) {
        controls.resetTimer();
        if ("home".equals(key)) {
            home();
            return;
        }
        if (intro.playing()) {
            intro.finish();
            return;
        }
        if (controls.wake()) return;
        switch (key) {
            case "left":
                move(-1, 0);
                break;
            case "right":
                move(1, 0);
                break;
            case "up":
                move(0, -1);
                break;
            case "down":
                move(0, 1);
                break;
            case "ok":
                ok();
                break;
            case "back":
                back();
                break;
            case "menu":
                if (!screen.isEditing() && !screen.arranging()) quick();
                break;
            case "apps":
                if (!screen.isEditing() && !screen.arranging()) apps(false);
                break;
        }
    }

    private void move(int dx, int dy) {
        move(dx, dy, 0);
    }

    private void move(int dx, int dy, int repeats) {
        media.sound();
        if (controls.bar.open()) {
            if (dy < 0) controls.bar.close();
            else controls.bar.move(dx);
        } else if (screen.arranging()) {
            screen.shift(dx);
        } else if (grid.open()) {
            grid.move(dx, dy);
        } else if (screen.gallery.open()) {
            screen.gallery.step(dx + dy);
        } else if (panel.open()) {
            if (dx < 0) panel.back();
            else panel.move(dx == 0 ? dy : 5);
        } else if (dy > 0 && !screen.isEditing()) {
            if (repeats == 0) controls.show(ControlBar.Action.INPUTS);
        } else if (!screen.move(dx, dy, repeats) && repeats == 0) {
            message("«" + screen.current().name + "» нельзя скрыть");
        }
    }

    private void back() {
        if (controls.bar.open()) controls.bar.close();
        else if (screen.arranging()) screen.endOrder(catalog, false);
        else if (grid.open()) appearance();
        else if (screen.gallery.open()) {
            screen.gallery.cancel();
            appearance();
        } else if (panel.open()) panel.back();
        else if (screen.isEditing()) {
            media.sound();
            if (!screen.backToSelection()) saveEdit();
        } else if (media.playing()) media.stopMusic();
        else home();
    }

    private void ok() {
        media.sound();
        if (controls.bar.open()) controls.choose();
        else if (screen.arranging()) {
            screen.endOrder(catalog, true);
            message("Порядок сохранён");
        } else if (grid.open()) grid.choose();
        else if (screen.gallery.open()) screen.gallery.confirm();
        else if (panel.open()) panel.choose();
        else if (screen.isEditing()) screen.nextMode();
        else
            switch (screen.selected) {
                case "settings":
                case "":
                    quick();
                    break;
                case "apps":
                    apps(false);
                    break;
                default:
                    launch(screen.selected);
            }
    }

    void launch(String id) {
        if (id.equals(Catalog.XBOX) && catalog.xbox() == null) {
            ports(true);
            return;
        }
        if (tryOpen(catalog.launch(id))) catalog.remember(id);
        else message("Приложение или вход недоступны");
    }

    private void open(Intent intent) {
        if (!tryOpen(intent)) message("Телевизор не смог открыть этот пункт");
    }

    boolean tryOpen(Intent intent) {
        if (intent == null) return false;
        try {
            close();
            startActivity(intent);
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    void quick() {
        menu("Быстрое меню", null);
        panel.add(R.drawable.menu_favorite, "Изменить избранное", () -> apps(true));
        panel.add(R.drawable.menu_edit, "Вид", this::viewOptions);
        panel.add(R.drawable.menu_theme, "Темы и фон", this::appearance);
        panel.add(R.drawable.menu_hdmi, "Вход Xbox · HDMI", () -> ports(false));
        panel.add(R.drawable.menu_phone, "Пульт на телефоне", this::phone);
        panel.add(R.drawable.menu_music, "Музыка с флешки", this::music);
        panel.add(R.drawable.menu_controls, "Дополнительные функции", this::extras);
        panel.add(
                R.drawable.menu_tv,
                "Настройки телевизора",
                () -> open(new Intent(Settings.ACTION_SETTINGS)));
        panel.add(
                R.drawable.menu_controls,
                "Панель управления  ·  ▼",
                () -> controls.show(ControlBar.Action.INPUTS));
        panel.add(R.drawable.menu_close, "Закрыть", this::close);
    }

    void apps(boolean change) {
        menu(change ? "Избранное" : "Все приложения", change ? this::quick : null);
        List<Catalog.Item> entries = new ArrayList<>(catalog.apps.values());
        entries.sort(Comparator.comparing(item -> item.label, String.CASE_INSENSITIVE_ORDER));
        if (change) panel.detail("OK · добавить или убрать");
        for (Catalog.Item item : entries) {
            String prefix = change ? (catalog.favorites.contains(item.id) ? "✓    " : "　   ") : "";
            panel.add(
                    prefix + item.label,
                    () -> {
                        if (!change) {
                            launch(item.id);
                            return;
                        }
                        int position = panel.index;
                        catalog.toggle(item.id);
                        if (catalog.favorites.contains(item.id)) {
                            prefs.edit().remove("layout." + item.id + ".hidden").apply();
                        }
                        reload();
                        apps(true);
                        panel.move(position);
                    });
        }
    }

    private void ports(boolean play) {
        menu("Выберите вход Xbox", play ? null : this::quick);
        String port = catalog.xbox();
        List<TvInputInfo> ports = catalog.hdmiPorts();
        for (TvInputInfo info : ports) {
            String id = info.getId();
            String state = catalog.connected(id) ? "  ·  подключён" : "";
            panel.add(
                    (id.equals(port) ? "✓  " : "") + catalog.label(info) + state,
                    () -> {
                        prefs.edit().putString("port", id).apply();
                        updateService();
                        if (play) launch(Catalog.XBOX);
                        else close();
                    });
        }
        if (ports.isEmpty()) panel.add("HDMI не найден · Назад", panel::back);
    }

    private void viewOptions() {
        menu("Вид", this::quick);
        panel.add(
                R.drawable.menu_edit,
                "Редактор экрана",
                () -> {
                    close();
                    intro.finish();
                    screen.edit();
                    if (!enabled("sounds")) media.sound();
                });
        panel.add(
                "Сбросить расположение",
                () -> {
                    Widget.reset(prefs);
                    reload();
                    refresh();
                    close();
                    message("Стандартное расположение восстановлено");
                });
        widgetItem("forecast", "Прогноз на 3 дня");
        widgetItem("countdown", "Обратный отсчёт до события");
        widgetItem("notes", "Заметки семьи");
        appearanceItem("brand", "Логотип", true);
        appearanceItem("date", "Дата", true);
        appearanceItem("title", "Заголовок «Избранное»", false);
        appearanceItem("hint", "Подсказка для OK", false);
    }

    /** Виджеты со своим местом и размером: двигаются в «Редакторе экрана», данные — с телефона. */
    private void widgetItem(String id, String label) {
        boolean on = screen.widgetOn(id);
        panel.add(
                label + (on ? "  ·  вкл" : "  ·  выкл"),
                () -> {
                    int index = panel.index;
                    boolean now = screen.toggleWidget(id);
                    if (now && !id.equals("forecast") && !enabled("remote"))
                        message("Заметки и события добавляются с телефона: включите «Пульт на телефоне»");
                    else if (now) message("Место и размер — в «Редакторе экрана»");
                    if (now && id.equals("forecast")) refresh();
                    viewOptions();
                    panel.move(index);
                });
    }

    void plannerChanged() {
        screen.planner();
    }

    private void appearanceItem(String id, String label, boolean initial) {
        String key = "layout." + id + ".hidden";
        boolean hidden = prefs.getBoolean(key, !initial);
        panel.add(
                label + (hidden ? "  ·  выкл" : "  ·  вкл"),
                () -> {
                    int index = panel.index;
                    prefs.edit().putBoolean(key, !hidden).apply();
                    reload();
                    viewOptions();
                    panel.move(index);
                });
    }

    private void saveEdit() {
        screen.save();
        refresh();
        message("Расположение сохранено");
    }

    private void toggle(String key, String label, Runnable next) {
        panel.add(
                label + (enabled(key) ? "  ·  вкл" : "  ·  выкл"),
                () -> {
                    int index = panel.index;
                    prefs.edit().putBoolean(key, !enabled(key)).apply();
                    next.run();
                    if (panel.open()) panel.move(index);
                });
    }

    private void extras() {
        menu("Дополнительные функции", this::quick);
        toggle(
                "auto",
                "Автопереход на Xbox",
                () -> {
                    if (enabled("auto") && catalog.xbox() == null)
                        message("Выберите вход Xbox в меню HDMI");
                    else if (enabled("auto") && !Settings.canDrawOverlays(this))
                        message("Для запуска из фона нужен доступ поверх окон");
                    updateService();
                    extras();
                });
        toggle(
                "news",
                "Новости «Байройт 24»",
                () -> {
                    refresh();
                    extras();
                });
        toggle(
                "sounds",
                "Звуки интерфейса",
                () -> {
                    media.sound();
                    extras();
                });
        toggle(
                "intro",
                "Заставка Sony",
                () -> {
                    if (enabled("intro")) {
                        close();
                        intro.play();
                    } else extras();
                });
        panel.add("Обновление Авроры  ·  сборка " + updater.current(), this::updates);
        panel.add(
                "Погода · Open-Meteo.com",
                () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))));
    }

    private void updates() {
        menu("Обновление Авроры", this::extras);
        panel.detail("Проверяю…");
        panel.add("Назад", panel::back);
        int request = scan;
        updater.check(
                build -> {
                    if (request != scan || !panel.open()) return;
                    offer(build);
                });
    }

    private void offer(int build) {
        menu("Обновление Авроры", this::extras);
        int installed = updater.current();
        if (build > installed) {
            panel.detail("Есть сборка " + build + ", стоит " + installed);
            panel.add("Скачать и установить", this::installUpdate);
        } else {
            panel.detail(
                    build < 0
                            ? "Нет связи с GitHub"
                            : build == 0 ? "Новая сборка не готова" : "Стоит последняя сборка " + installed);
            panel.add("Проверить ещё раз", this::updates);
        }
        panel.add("Назад", panel::back);
    }

    private void installUpdate() {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            message("Разрешите Авроре устанавливать приложения");
            if (!tryOpen(
                    new Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName()))))
                open(new Intent(Settings.ACTION_SECURITY_SETTINGS));
            return;
        }
        int request = scan;
        updater.install(
                text -> {
                    if (request == scan && panel.open()) panel.detail(text);
                    else if (!text.startsWith("Скачиваю")) message(text);
                });
    }

    private void phone() {
        menu("Пульт на телефоне", this::quick);
        if (!enabled("remote")) panel.detail("Подключите телефон к домашней сети ТВ");
        toggle(
                "remote",
                "Пульт",
                () -> {
                    updateService();
                    phone();
                });
        if (enabled("remote")) {
            remoteStatus.run();
            String key = AssistService.appKey(prefs);
            String pretty = key.substring(0, 4) + " " + key.substring(4);
            panel.add("Код «Заметок»  ·  " + pretty, () -> message("Код для приложения «Заметки»: " + pretty));
            panel.add("Скрыть код", this::close);
        }
        toggle(
                "reminders",
                "Напоминания поверх видео",
                () -> {
                    AssistService.demo = enabled("reminders");
                    if (enabled("reminders") && !Settings.canDrawOverlays(this))
                        message("Для показа поверх видео нужен доступ поверх окон");
                    updateService();
                    phone();
                });
        if (enabled("reminders")) {
            int lead = Math.max(0, Math.min(Reminders.LEADS.length - 1, prefs.getInt("reminderLead", 0)));
            panel.add(
                    "Напоминать  ·  " + Reminders.LEAD_NAMES[lead],
                    () -> {
                        int index = panel.index;
                        prefs.edit().putInt("reminderLead", (lead + 1) % Reminders.LEADS.length).apply();
                        updateService();
                        phone();
                        panel.move(index);
                    });
        }
    }

    private void appearance() {
        menu("Темы и фон", this::quick);
        String current =
                prefs.getString("wall", "").isEmpty()
                        ? ThemeGallery.name(screen.gallery.scene().id)
                        : "Свой фон";
        panel.detail("Сейчас  ·  " + current);
        Runnable commit =
                () -> {
                    int id = screen.gallery.scene().id;
                    ThemeGallery.save(prefs, id, java.util.Calendar.getInstance());
                    media.wallpaper(null, false);
                    message("Тема «" + ThemeGallery.name(id) + "»");
                };
        panel.add(
                R.drawable.menu_theme,
                "Все темы",
                () -> {
                    close();
                    grid.show(screen.gallery.scene().id, id -> screen.gallery.apply(id, commit));
                });
        panel.add(
                "Листать на весь экран",
                () -> {
                    close();
                    screen.gallery.start(commit);
                });
        toggle(
                "live",
                "Движение фона",
                () -> {
                    screen.animateFrame();
                    appearance();
                });
        boolean fxOn = !prefs.getBoolean("themeFxOff", false);
        panel.add(
                "Листья, искры и блики  ·  " + (fxOn ? "вкл" : "выкл"),
                () -> {
                    int index = panel.index;
                    prefs.edit().putBoolean("themeFxOff", fxOn).apply();
                    screen.refreshFx();
                    appearance();
                    panel.move(index);
                });
        boolean season = enabled("season");
        panel.add(
                "«Новый год» сам в декабре  ·  " + (season ? "вкл" : "выкл"),
                () -> {
                    int index = panel.index;
                    prefs.edit().putBoolean("season", !season).remove("seasonSkip").apply();
                    calendarTheme();
                    appearance();
                    panel.move(index);
                });
        panel.add("Ночной режим  ·  " + (enabled("night") ? nightHours() : "выкл"), this::nightMenu);
        panel.add("Фото или видео с ТВ", () -> files(false));
        panel.add(
                "Выбрать файл через систему",
                () -> {
                    Intent pick =
                            new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                    .setType("*/*")
                                    .putExtra(
                                            Intent.EXTRA_MIME_TYPES,
                                            new String[] {"image/*", "video/*"})
                                    .addCategory(Intent.CATEGORY_OPENABLE);
                    try {
                        close();
                        startActivityForResult(pick, PICK);
                    } catch (ActivityNotFoundException e) {
                        files(false);
                    }
                });
    }

    private String nightHours() {
        return String.format(
                Locale.ROOT, "%02d:00–%02d:00", prefs.getInt("nightFrom", 22), prefs.getInt("nightTo", 7));
    }

    private void nightMenu() {
        menu("Ночной режим", this::appearance);
        panel.detail("Экран темнее, движение тем стоит");
        Runnable again =
                () -> {
                    int index = panel.index;
                    screen.updateNight();
                    screen.redraw();
                    nightMenu();
                    panel.move(index);
                };
        panel.add(
                "Ночной режим  ·  " + (enabled("night") ? "вкл" : "выкл"),
                () -> {
                    prefs.edit().putBoolean("night", !enabled("night")).apply();
                    again.run();
                });
        hourItem("Начало", "nightFrom", 22, again);
        hourItem("Конец", "nightTo", 7, again);
        int bright = prefs.getInt("nightBright", 45);
        panel.add(
                "Яркость  ·  " + bright + "%",
                () -> {
                    prefs.edit().putInt("nightBright", bright >= 60 ? 30 : bright + 15).apply();
                    again.run();
                });
    }

    private void hourItem(String label, String key, int initial, Runnable again) {
        int hour = prefs.getInt(key, initial);
        panel.add(
                String.format(Locale.ROOT, "%s  ·  %02d:00", label, hour),
                () -> {
                    prefs.edit().putInt(key, (hour + 1) % 24).apply();
                    again.run();
                });
    }

    private void music() {
        if (!screen.usb) {
            message("Подключите флешку с музыкой");
            return;
        }
        if (!media.playing()) {
            files(true);
            return;
        }
        menu("Музыка с флешки", this::quick);
        panel.add(
                "Следующий трек",
                () -> {
                    media.next();
                    close();
                });
        panel.add("Выбрать трек", () -> files(true));
        panel.add(
                "Остановить",
                () -> {
                    media.stopMusic();
                    close();
                });
    }

    private void files(boolean music) {
        if (!music
                && Build.VERSION.SDK_INT >= 34
                && checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                        == PackageManager.PERMISSION_GRANTED) {
            listFiles(false);
            return;
        }
        String[] permissions;
        if (Build.VERSION.SDK_INT < 33)
            permissions = new String[] {Manifest.permission.READ_EXTERNAL_STORAGE};
        else if (!music && Build.VERSION.SDK_INT >= 34) {
            permissions =
                    new String[] {
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                    };
        } else
            permissions =
                    music
                            ? new String[] {Manifest.permission.READ_MEDIA_AUDIO}
                            : new String[] {
                                Manifest.permission.READ_MEDIA_IMAGES,
                                Manifest.permission.READ_MEDIA_VIDEO
                            };
        for (String permission : permissions) {
            if (permission.equals(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) continue;
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                musicRequest = music;
                close();
                requestPermissions(permissions, MEDIA);
                return;
            }
        }
        listFiles(music);
    }

    private void listFiles(boolean music) {
        Runnable parent = music ? this::quick : this::appearance;
        String title = music ? "Музыка с флешки" : "Фото и видео";
        menu(title, parent);
        panel.add("Поиск файлов…", panel::back);
        int request = scan;
        media.scan(
                music,
                entries -> {
                    if (request != scan || !panel.open()) return;
                    menu(title, parent);
                    if (entries.isEmpty()) panel.add("Файлы не найдены · Назад", panel::back);
                    for (int i = 0; i < entries.size(); i++) {
                        int index = i;
                        Media.Entry entry = entries.get(i);
                        panel.add(
                                entry.name,
                                () -> {
                                    close();
                                    if (music) media.play(entries, index);
                                    else media.wallpaper(entry.uri, entry.video);
                                });
                    }
                });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code != MEDIA || results.length == 0) return;
        for (int result : results) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                ui.post(() -> listFiles(musicRequest));
                return;
            }
        }
        message("Нужен доступ к медиафайлам");
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) return;
        try {
            getContentResolver()
                    .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            String type = getContentResolver().getType(uri);
            media.wallpaper(uri, type != null && type.startsWith("video/"));
        } catch (SecurityException | IllegalArgumentException e) {
            message("Выберите файл из списка фото и видео");
        }
    }
}
