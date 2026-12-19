package com.tvinpick.tvshellscan;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Собирает всё, что нужно знать для разработки своей оболочки (лаунчера) для ТВ. */
final class Probe {
    private final Context c;
    private final PackageManager pm;
    private final StringBuilder sb = new StringBuilder();

    Probe(Context c) {
        this.c = c.getApplicationContext();
        this.pm = this.c.getPackageManager();
    }

    private interface Part { void run() throws Exception; }

    String run() {
        line("СКАН ДЛЯ ОБОЛОЧКИ — полный отчёт");
        line("############ ЧАСТЬ 1: ДЛЯ ОБОЛОЧКИ ############");
        section("Общее", this::general);
        section("1. Оболочка и кнопка Home", this::home);
        section("2. Перехват кнопок через спец. возможности", this::accessibility);
        section("3. Журнал нажатий и окон", this::keyLog);
        section("4. Приложения для главного экрана", this::apps);
        section("5. Автозапуск и постоянно работающие", this::background);
        section("6. Входы ТВ (HDMI, тюнер)", this::tvInputs);
        section("7. Системные экраны: открываются ли", this::intents);
        section("8. Экраны настроек Sony и Google (для ярлыков)", this::settingsActivities);
        section("9. Обои", this::wallpaper);
        section("10. Особые доступы", this::specialAccess);
        section("11. Кнопки пульта и устройства ввода", this::keys);
        section("12. Экран и память", this::screen);
        line("");
        line("############ ЧАСТЬ 2: ЖЕЛЕЗО И СИСТЕМА ############");
        try {
            sb.append(new Hardware(c).run());
        } catch (Throwable e) {
            line("!! Ошибка: " + e);
        }
        line("");
        line("=== Конец отчёта ===");
        return sb.toString();
    }

    // ---------- разделы ----------

    private void general() throws Exception {
        line("Дата: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date()));
        PackageInfo me = pm.getPackageInfo(c.getPackageName(), 0);
        line("Версия сканера: " + me.versionName);
        line("Устройство: " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")");
        line("Android " + Build.VERSION.RELEASE + ", API " + Build.VERSION.SDK_INT);
        line("Сборка: " + Build.FINGERPRINT);
        line("ABI: " + Arrays.toString(Build.SUPPORTED_ABIS));
        int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        line("Режим интерфейса ТВ: " + (ui == Configuration.UI_MODE_TYPE_TELEVISION));
        line("leanback: " + pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                + ", leanback_only: " + pm.hasSystemFeature("android.software.leanback_only")
                + ", live_tv: " + pm.hasSystemFeature(PackageManager.FEATURE_LIVE_TV));
    }

    private void home() throws Exception {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo def = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        line("Оболочка по умолчанию сейчас: " + name(def));
        if (def != null && "android".equals(def.activityInfo.packageName))
            line("  (это окно выбора: оболочка по умолчанию не закреплена)");

        int flags = 0;
        if (Build.VERSION.SDK_INT >= 23) flags |= PackageManager.MATCH_ALL;
        if (Build.VERSION.SDK_INT >= 24) flags |= PackageManager.MATCH_DISABLED_COMPONENTS;
        List<ResolveInfo> all = pm.queryIntentActivities(home, flags);
        line("Все приложения-оболочки (откликаются на Home): " + all.size());
        for (ResolveInfo ri : all) {
            ApplicationInfo ai = ri.activityInfo.applicationInfo;
            line("  - " + ri.loadLabel(pm) + " | " + name(ri)
                    + " | приоритет " + ri.priority
                    + " | " + kind(ai)
                    + (ri.activityInfo.enabled && ai.enabled ? "" : " | ВЫКЛЮЧЕНО"));
        }

        ComponentName test = new ComponentName(c, c.getPackageName() + ".HomeTest");
        int st = pm.getComponentEnabledSetting(test);
        line("Тест Home в этом сканере: "
                + (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ? "ВКЛЮЧЁН" : "выключен"));

        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager rm = c.getSystemService(RoleManager.class);
            if (rm == null) {
                line("RoleManager: нет");
            } else {
                boolean avail = rm.isRoleAvailable(RoleManager.ROLE_HOME);
                line("Роль «Оболочка» (ROLE_HOME) доступна: " + avail);
                if (avail) {
                    line("Роль у этого сканера: " + rm.isRoleHeld(RoleManager.ROLE_HOME));
                    Intent req = rm.createRequestRoleIntent(RoleManager.ROLE_HOME);
                    line("Окно запроса роли: " + name(pm.resolveActivity(req, 0)));
                }
            }
        }
        line("Экран выбора оболочки (HOME_SETTINGS): " + resolve(new Intent(Settings.ACTION_HOME_SETTINGS)));
    }

    private void accessibility() {
        AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
        line("Экран спец. возможностей: " + resolve(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        String enabled = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        line("Включённые сервисы: " + (enabled == null || enabled.isEmpty() ? "нет" : enabled));
        String mine = c.getPackageName() + "/" + KeyProbeService.class.getName();
        String mineShort = c.getPackageName() + "/.KeyProbeService";
        boolean on = enabled != null && (enabled.contains(mine) || enabled.contains(mineShort));
        line("Сервис кнопок этого сканера включён: " + on);
        if (am == null) return;
        List<AccessibilityServiceInfo> list = am.getInstalledAccessibilityServiceList();
        line("Установленные сервисы спец. возможностей: " + list.size());
        for (AccessibilityServiceInfo si : list) {
            boolean keys = (si.getCapabilities()
                    & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS) != 0;
            line("  - " + si.getId() + (keys ? " | может перехватывать кнопки" : ""));
        }
    }

    private void keyLog() {
        String log = KeyLog.read(c);
        if (log.isEmpty()) {
            line("Пусто. Включи сервис кнопок, нажми на пульте Home, Назад, Меню,");
            line("кнопку входов, настройки и другие, потом нажми «Обновить отчёт».");
        } else {
            for (String l : log.split("\n")) line("  " + l);
        }
    }

    private static final class App {
        String label, comp, kind, ver;
        boolean banner, tv, phone;
    }

    private void apps() {
        Map<String, App> found = new TreeMap<>();
        addLaunchables(found, Intent.CATEGORY_LEANBACK_LAUNCHER, true);
        addLaunchables(found, Intent.CATEGORY_LAUNCHER, false);
        List<App> sorted = new ArrayList<>(found.values());
        Collections.sort(sorted, (a, b) -> a.label.compareToIgnoreCase(b.label));
        line("Приложений с иконкой запуска: " + sorted.size()
                + " (ТВ = есть в меню ТВ, тел = только телефонный значок)");
        for (App a : sorted) {
            String tag = a.tv && a.phone ? "ТВ+тел" : a.tv ? "ТВ" : "тел";
            line("  - " + a.label + " [" + tag + "] " + a.comp + " | " + a.kind
                    + " | баннер: " + (a.banner ? "да" : "нет") + " | версия " + a.ver);
        }
        List<PackageInfo> pkgs = pm.getInstalledPackages(0);
        int disabled = 0;
        for (PackageInfo p : pkgs)
            if (p.applicationInfo != null && !p.applicationInfo.enabled) disabled++;
        line("Всего пакетов в системе: " + pkgs.size() + ", выключенных: " + disabled);
    }

    private void addLaunchables(Map<String, App> found, String category, boolean tv) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
            ActivityInfo a = ri.activityInfo;
            App app = found.get(a.packageName);
            if (app == null) {
                app = new App();
                ApplicationInfo ai = a.applicationInfo;
                app.label = String.valueOf(ri.loadLabel(pm));
                app.comp = a.packageName + "/" + a.name;
                app.kind = kind(ai);
                app.banner = a.banner != 0 || ai.banner != 0;
                try { app.ver = pm.getPackageInfo(a.packageName, 0).versionName; } catch (Exception e) { app.ver = "?"; }
                found.put(a.packageName, app);
            }
            if (tv) app.tv = true; else app.phone = true;
        }
    }

    private void background() {
        Intent boot = new Intent(Intent.ACTION_BOOT_COMPLETED);
        List<ResolveInfo> rs = pm.queryBroadcastReceivers(boot, 0);
        List<String> autostart = new ArrayList<>();
        for (ResolveInfo ri : rs) {
            String p = ri.activityInfo.packageName;
            if (!autostart.contains(p)) autostart.add(p);
        }
        Collections.sort(autostart);
        line("Запускаются при включении ТВ (BOOT_COMPLETED): " + autostart.size());
        for (String p : autostart) line("  - " + p + " | " + kindOf(p));
        List<String> persistent = new ArrayList<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0))
            if ((ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0) persistent.add(ai.packageName);
        Collections.sort(persistent);
        line("Работают постоянно (persistent): " + persistent.size());
        for (String p : persistent) line("  - " + p);
    }

    private void tvInputs() {
        TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
        if (tim == null) { line("TvInputManager: нет"); return; }
        List<TvInputInfo> list = tim.getTvInputList();
        line("Входов: " + list.size());
        String firstPass = null;
        for (TvInputInfo in : list) {
            StringBuilder s = new StringBuilder("  - ");
            s.append(in.loadLabel(c));
            if (Build.VERSION.SDK_INT >= 24) {
                CharSequence custom = in.loadCustomLabel(c);
                if (custom != null && custom.length() > 0) s.append(" («").append(custom).append("»)");
            }
            s.append(" | тип ").append(inputType(in.getType()));
            s.append(" | id ").append(in.getId());
            if (in.isPassthroughInput()) s.append(" | прямой вход");
            if (in.getParentId() != null) s.append(" | родитель ").append(in.getParentId());
            if (in.isHidden(c)) s.append(" | СКРЫТ");
            if (Build.VERSION.SDK_INT >= 24) s.append(" | состояние ").append(inputState(tim.getInputState(in.getId())));
            line(s.toString());
            if (firstPass == null && in.isPassthroughInput()) firstPass = in.getId();
        }
        if (firstPass != null) {
            Intent sw = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(firstPass));
            line("Кто открывает переключение на вход: " + resolve(sw));
        }
        line("Кто открывает эфирные каналы: "
                + resolve(new Intent(Intent.ACTION_VIEW, TvContract.Channels.CONTENT_URI)));
    }

    private void intents() {
        Map<String, Intent> m = new LinkedHashMap<>();
        m.put("Все настройки", new Intent(Settings.ACTION_SETTINGS));
        m.put("Wi-Fi", new Intent(Settings.ACTION_WIFI_SETTINGS));
        m.put("Bluetooth", new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        m.put("Экран", new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        m.put("Звук", new Intent(Settings.ACTION_SOUND_SETTINGS));
        m.put("Дата и время", new Intent(Settings.ACTION_DATE_SETTINGS));
        m.put("Язык", new Intent(Settings.ACTION_LOCALE_SETTINGS));
        m.put("Приложения", new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
        m.put("Клавиатура", new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        m.put("Спец. возможности", new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        m.put("Выбор оболочки", new Intent(Settings.ACTION_HOME_SETTINGS));
        m.put("Об устройстве", new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS));
        m.put("Хранилище", new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        m.put("Субтитры", new Intent(Settings.ACTION_CAPTIONING_SETTINGS));
        m.put("Поверх окон", new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        m.put("Доступ к истории", new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        m.put("Доступ к уведомлениям", new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        m.put("Неизвестные источники", new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES));
        m.put("Установить обои", new Intent(Intent.ACTION_SET_WALLPAPER));
        m.put("Все приложения", new Intent(Intent.ACTION_ALL_APPS));
        m.put("Голосовой помощник", new Intent(Intent.ACTION_VOICE_COMMAND));
        m.put("Ассистент", new Intent(Intent.ACTION_ASSIST));
        m.put("Поиск", new Intent("android.search.action.GLOBAL_SEARCH"));
        for (Map.Entry<String, Intent> e : m.entrySet())
            line("  " + e.getKey() + ": " + resolve(e.getValue()));
    }

    private void settingsActivities() {
        List<PackageInfo> pkgs = pm.getInstalledPackages(0);
        List<String> names = new ArrayList<>();
        for (PackageInfo p : pkgs) {
            String n = p.packageName;
            if (n.startsWith("com.sony.dtv") || n.contains("settings") || n.contains("tvlauncher")
                    || n.contains("launcherx") || n.contains("inputpicker") || n.contains("tv.input"))
                names.add(n);
        }
        Collections.sort(names);
        line("Пакетов: " + names.size() + " (показаны открываемые извне экраны, до 40 на пакет)");
        for (String n : names) {
            PackageInfo pi;
            try {
                pi = pm.getPackageInfo(n, PackageManager.GET_ACTIVITIES);
            } catch (Exception e) {
                line("  " + n + ": ошибка " + e.getClass().getSimpleName());
                continue;
            }
            List<String> open = new ArrayList<>();
            if (pi.activities != null)
                for (ActivityInfo a : pi.activities)
                    if (a.exported && a.enabled && a.permission == null) open.add(a.name);
            if (open.isEmpty()) continue;
            line("  " + n + " (" + open.size() + "):");
            for (int i = 0; i < open.size() && i < 40; i++) line("      " + open.get(i));
            if (open.size() > 40) line("      … ещё " + (open.size() - 40));
        }
    }

    private void wallpaper() {
        WallpaperManager wm = WallpaperManager.getInstance(c);
        if (Build.VERSION.SDK_INT >= 23) line("Обои поддерживаются: " + wm.isWallpaperSupported());
        if (Build.VERSION.SDK_INT >= 24) line("Менять обои разрешено: " + wm.isSetWallpaperAllowed());
        WallpaperInfo live = wm.getWallpaperInfo();
        line("Живые обои сейчас: " + (live == null ? "нет" : live.getComponent().flattenToShortString()));
        line("Желаемый размер обоев: " + wm.getDesiredMinimumWidth() + " x " + wm.getDesiredMinimumHeight());
        line("Своя оболочка может рисовать фон сама из любой картинки — это не зависит от системных обоев.");
    }

    private void specialAccess() {
        if (Build.VERSION.SDK_INT >= 23)
            line("Показ поверх окон разрешён: " + Settings.canDrawOverlays(c));
        AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        if (ops != null) {
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                    : ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            line("Доступ к истории использования: " + (mode == AppOpsManager.MODE_ALLOWED));
        }
        String nl = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        line("Доступ к уведомлениям есть у: " + (nl == null || nl.isEmpty() ? "никого" : nl));
        if (Build.VERSION.SDK_INT >= 26)
            line("Сканер может ставить APK: " + pm.canRequestPackageInstalls());
        PowerManager pw = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (pw != null && Build.VERSION.SDK_INT >= 23)
            line("Без ограничений энергосбережения: " + pw.isIgnoringBatteryOptimizations(c.getPackageName()));
    }

    private void keys() {
        int[] codes = {
                KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_GUIDE,
                KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_TV, KeyEvent.KEYCODE_ALL_APPS,
                KeyEvent.KEYCODE_BOOKMARK, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_LAST_CHANNEL, KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_PROG_GREEN,
                KeyEvent.KEYCODE_PROG_YELLOW, KeyEvent.KEYCODE_PROG_BLUE, KeyEvent.KEYCODE_0,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_ASSIST,
                KeyEvent.KEYCODE_VOICE_ASSIST, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_CAPTIONS,
                KeyEvent.KEYCODE_TV_TELETEXT, KeyEvent.KEYCODE_DVR, KeyEvent.KEYCODE_APP_SWITCH,
                KeyEvent.KEYCODE_NOTIFICATION, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_MODE
        };
        boolean[] has = KeyCharacterMap.deviceHasKeys(codes);
        List<String> yes = new ArrayList<>(), no = new ArrayList<>();
        for (int i = 0; i < codes.length; i++)
            (has[i] ? yes : no).add(KeyEvent.keyCodeToString(codes[i]).replace("KEYCODE_", ""));
        line("Есть: " + String.join(", ", yes));
        line("Нет: " + String.join(", ", no));
        line("Точные коды кнопок видны в журнале нажатий (раздел 3).");
        line("Устройства ввода:");
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null) continue;
            line("  - " + d.getName() + " | " + sources(d.getSources())
                    + " | vendor " + d.getVendorId() + ", product " + d.getProductId()
                    + (d.isVirtual() ? " | виртуальное" : ""));
        }
    }

    private void screen() {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        Configuration cf = c.getResources().getConfiguration();
        line("Интерфейс, px: " + dm.widthPixels + " x " + dm.heightPixels
                + ", dp: " + cf.screenWidthDp + " x " + cf.screenHeightDp
                + ", плотность " + dm.density + " (" + dm.densityDpi + " dpi)");
        line("Масштаб шрифта: " + cf.fontScale);
        WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null && Build.VERSION.SDK_INT >= 23) {
            Display d = wm.getDefaultDisplay();
            Display.Mode cur = d.getMode();
            line("Режим вывода: " + cur.getPhysicalWidth() + "x" + cur.getPhysicalHeight()
                    + " @" + cur.getRefreshRate());
            StringBuilder modes = new StringBuilder();
            for (Display.Mode md : d.getSupportedModes()) {
                if (modes.length() > 0) modes.append(", ");
                modes.append(md.getPhysicalWidth()).append('x').append(md.getPhysicalHeight())
                        .append('@').append(Math.round(md.getRefreshRate()));
            }
            line("Все режимы: " + modes);
        }
        line("Безопасные поля ТВ (рекомендация Google): 48 dp по бокам, 27 dp сверху и снизу");
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            line("RAM: всего " + mb(mi.totalMem) + ", свободно " + mb(mi.availMem)
                    + ", мало памяти: " + mi.lowMemory);
            line("Лимит памяти приложения: " + am.getMemoryClass() + " МБ (largeHeap "
                    + am.getLargeMemoryClass() + " МБ), слабое устройство: " + am.isLowRamDevice());
        }
    }

    // ---------- помощники ----------

    private void section(String title, Part p) {
        line("");
        line("=== " + title + " ===");
        try {
            p.run();
        } catch (Throwable e) {
            line("!! Ошибка в разделе: " + e);
        }
    }

    private void line(String s) { sb.append(s).append('\n'); }

    private String resolve(Intent i) {
        try {
            return name(pm.resolveActivity(i, 0));
        } catch (Throwable e) {
            return "ошибка " + e.getClass().getSimpleName();
        }
    }

    private static String name(ResolveInfo ri) {
        if (ri == null || ri.activityInfo == null) return "НЕТ";
        return ri.activityInfo.packageName + "/" + ri.activityInfo.name;
    }

    private static String kind(ApplicationInfo ai) {
        if ((ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return "системное (обновлено)";
        if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) return "системное";
        return "установлено";
    }

    private String kindOf(String pkg) {
        try {
            return kind(pm.getApplicationInfo(pkg, 0));
        } catch (Exception e) {
            return "?";
        }
    }

    private static String inputType(int t) {
        switch (t) {
            case TvInputInfo.TYPE_TUNER: return "тюнер";
            case TvInputInfo.TYPE_HDMI: return "HDMI";
            case TvInputInfo.TYPE_COMPOSITE: return "композитный";
            case TvInputInfo.TYPE_COMPONENT: return "компонентный";
            case TvInputInfo.TYPE_SCART: return "SCART";
            case TvInputInfo.TYPE_VGA: return "VGA";
            case TvInputInfo.TYPE_DVI: return "DVI";
            case TvInputInfo.TYPE_SVIDEO: return "S-Video";
            case TvInputInfo.TYPE_DISPLAY_PORT: return "DisplayPort";
            case TvInputInfo.TYPE_OTHER: return "другой";
            default: return String.valueOf(t);
        }
    }

    private static String inputState(int s) {
        switch (s) {
            case TvInputManager.INPUT_STATE_CONNECTED: return "подключён";
            case TvInputManager.INPUT_STATE_CONNECTED_STANDBY: return "подключён (спит)";
            case TvInputManager.INPUT_STATE_DISCONNECTED: return "не подключён";
            default: return String.valueOf(s);
        }
    }

    private static String sources(int s) {
        List<String> out = new ArrayList<>();
        if ((s & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD) out.add("кнопки");
        if ((s & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) out.add("D-pad");
        if ((s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) out.add("геймпад");
        if ((s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) out.add("джойстик");
        if ((s & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE) out.add("мышь");
        if ((s & InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN) out.add("сенсор");
        return out.isEmpty() ? "0x" + Integer.toHexString(s) : String.join(", ", out);
    }

    private static String mb(long bytes) {
        return String.format(Locale.US, "%.0f МБ", bytes / 1048576.0);
    }
}
