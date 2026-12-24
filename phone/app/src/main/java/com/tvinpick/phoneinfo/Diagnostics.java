package com.tvinpick.phoneinfo;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.app.usage.StorageStatsManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.ImageFormat;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.display.DisplayManager;
import android.location.LocationManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaDrm;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.nfc.NfcAdapter;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.os.Vibrator;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.util.Size;
import android.util.SizeF;
import android.view.Display;
import android.view.InputDevice;
import android.webkit.WebView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

/** Собирает всё, что можно узнать о телефоне без root: плитки с главным и подробные разделы. */
class Diagnostics {
    /** Раздел отчёта: заголовок и строки «название: значение». */
    static final class Section {
        final String title;
        final StringBuilder body = new StringBuilder();
        Section(String title) { this.title = title; }
    }

    /** Плитка на главном экране; used от 0 до 1 рисуется полоской, -1 — без полоски. */
    static final class Tile {
        final String name, value, note;
        final float used;
        Tile(String name, String value, String note, float used) {
            this.name = name; this.value = value; this.note = note; this.used = used;
        }
    }

    interface Fill { void fill() throws Throwable; }
    interface MakeTile { Tile make() throws Throwable; }

    final List<Section> sections = new ArrayList<>();
    final List<Tile> tiles = new ArrayList<>();
    String name, subtitle;

    private final Context ctx;
    private StringBuilder sb;

    Diagnostics(Context ctx) { this.ctx = ctx; }

    Diagnostics run() {
        name = phoneName();
        subtitle = "Android " + Build.VERSION.RELEASE + shell();
        tile("Процессор", this::cpuTile);
        tile("Память", this::memoryTile);
        tile("Накопитель", this::storageTile);
        tile("Батарея", this::batteryTile);
        tile("Экран", this::displayTile);
        tile("Камера", this::cameraTile);

        section("Общее", this::general);
        section("Модель и Android", this::build);
        section("Процессор", this::cpu);
        section("Память", this::memory);
        section("Накопитель", this::storage);
        section("Батарея и нагрев", this::battery);
        section("Экран", this::display);
        section("Камеры", this::cameras);
        section("Графика", this::graphics);
        section("Датчики", this::sensors);
        section("Звук и вибрация", this::audio);
        section("Мобильная связь", this::telephony);
        section("Wi-Fi, Bluetooth, NFC, GPS", this::network);
        section("Защита", this::security);
        section("Система и настройки", this::system);
        section("Устройства ввода", this::input);
        section("Возможности системы", this::features);
        section("Медиакодеки", this::codecs);
        section("Приложения", this::packages);
        section("Системные свойства", this::props);
        return this;
    }

    String text() {
        StringBuilder t = new StringBuilder("ИНФО ТЕЛЕФОНА\n").append(name).append('\n').append(subtitle).append("\n\n=== Коротко ===\n");
        for (Tile x : tiles) t.append(x.name).append(": ").append(x.value).append(" (").append(x.note).append(")\n");
        for (Section s : sections) t.append("\n=== ").append(s.title).append(" ===\n").append(s.body);
        return t.append("\n=== Конец отчёта ===\n").toString();
    }

    private void section(String title, Fill f) {
        Section s = new Section(title);
        sections.add(s);
        sb = s.body;
        try {
            f.fill();
        } catch (Throwable t) {
            line("Не удалось прочитать: " + t);
        }
    }

    private void tile(String name, MakeTile m) {
        try {
            tiles.add(m.make());
        } catch (Throwable t) {
            tiles.add(new Tile(name, "нет данных", "телефон не отдал сведения", -1));
        }
    }

    private void kv(String k, Object v) {
        line(k + ": " + (v == null ? "нет данных" : v instanceof Boolean ? ((Boolean) v ? "да" : "нет") : v));
    }

    private void line(String s) { sb.append(s).append('\n'); }

    // ---------- Главное ----------

    private static String phoneName() {
        String market = prop("ro.product.marketname");
        if (market.isEmpty()) market = prop("ro.product.vendor.marketname");
        String n = market.isEmpty() ? Build.MODEL : market;
        String brand = Build.MANUFACTURER;
        return n.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT)) ? n
                : brand.substring(0, Math.min(1, brand.length())).toUpperCase(Locale.ROOT) + brand.substring(Math.min(1, brand.length())) + " " + n;
    }

    /** Оболочка Xiaomi: HyperOS или MIUI; у других телефонов пусто. */
    private static String shell() {
        String hyper = prop("ro.mi.os.version.name"), miui = prop("ro.miui.ui.version.name");
        if (!hyper.isEmpty()) return ", HyperOS " + hyper.replaceFirst("^OS", "");
        return miui.isEmpty() ? "" : ", MIUI " + miui.replaceFirst("^V", "");
    }

    private static long[] maxFreqs() {
        long[] f = new long[Runtime.getRuntime().availableProcessors()];
        for (int i = 0; i < f.length; i++) {
            try {
                long khz = Long.parseLong(readFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"));
                if (khz >= 100_000) f[i] = khz; // меньше 100 МГц — заглушка, а не частота
            } catch (NumberFormatException ignored) { }
        }
        return f;
    }

    private static String soc() {
        return Build.VERSION.SDK_INT >= 31 && !Build.UNKNOWN.equals(Build.SOC_MODEL) ? Fmt.chip(Build.SOC_MODEL) : Build.HARDWARE;
    }

    private Tile cpuTile() {
        long[] f = maxFreqs();
        long top = 0;
        for (long x : f) top = Math.max(top, x);
        return new Tile("Процессор", soc(), "Ядер: " + f.length + (top > 0 ? ", до " + Fmt.ghz(top) : ""), -1);
    }

    private ActivityManager.MemoryInfo ram() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        return mi;
    }

    private Tile memoryTile() {
        ActivityManager.MemoryInfo mi = ram();
        return new Tile("Память", Fmt.ramGb(mi.totalMem) + " ГБ", "Свободно " + Fmt.bytes(mi.availMem),
                1 - (float) mi.availMem / mi.totalMem);
    }

    /** Полный объём накопителя вместе с системой и свободное место. */
    private long[] disk() throws Exception {
        StorageStatsManager sm = (StorageStatsManager) ctx.getSystemService(Context.STORAGE_STATS_SERVICE);
        return new long[]{sm.getTotalBytes(StorageManager.UUID_DEFAULT), sm.getFreeBytes(StorageManager.UUID_DEFAULT)};
    }

    private Tile storageTile() throws Exception {
        long[] d = disk();
        return new Tile("Накопитель", Fmt.disk(d[0]), "Свободно " + Fmt.disk(d[1]), 1 - (float) d[1] / d[0]);
    }

    private Intent batteryIntent() {
        return ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    private static int level(Intent b) {
        int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 0);
        return scale > 0 ? b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale : 0;
    }

    private Tile batteryTile() {
        Intent b = batteryIntent();
        int level = level(b);
        return new Tile("Батарея", level + "%", String.format(Locale.US, "%.1f °C, %s",
                b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0,
                batteryStatus(b.getIntExtra(BatteryManager.EXTRA_STATUS, -1))), level / 100f);
    }

    private Tile displayTile() {
        Display d = screen();
        DisplayMetrics m = new DisplayMetrics();
        d.getRealMetrics(m);
        float hz = 0;
        for (Display.Mode x : d.getSupportedModes()) hz = Math.max(hz, x.getRefreshRate());
        double w = m.widthPixels / m.xdpi, h = m.heightPixels / m.ydpi;
        return new Tile("Экран", String.format(Locale.US, "%.1f″, %d Гц", Math.sqrt(w * w + h * h), Math.round(hz)),
                Math.min(m.widthPixels, m.heightPixels) + " × " + Math.max(m.widthPixels, m.heightPixels), -1);
    }

    private Display screen() {
        return ((DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
    }

    private Tile cameraTile() throws Exception {
        CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        double back = 0, front = 0;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            double mp = megapixels(ch);
            if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) front = Math.max(front, mp);
            else back = Math.max(back, mp);
        }
        return new Tile("Камера", back > 0 ? Math.round(back) + " Мп" : "нет", front > 0 ? "Фронтальная " + Math.round(front) + " Мп" : "Фронтальной нет", -1);
    }

    /** Полное разрешение матрицы, если телефон его сообщает; иначе обычный размер снимка. */
    private static double megapixels(CameraCharacteristics ch) {
        Size s = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
        double mp = s == null ? 0 : s.getWidth() * (double) s.getHeight() / 1e6;
        if (Build.VERSION.SDK_INT >= 31) {
            Size full = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION);
            if (full != null) mp = Math.max(mp, full.getWidth() * (double) full.getHeight() / 1e6);
        }
        return mp;
    }

    // ---------- Разделы ----------

    private void general() throws Exception {
        kv("Дата отчёта", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date()));
        kv("Версия программы", ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName);
        kv("Телефон работает без перезагрузки", Fmt.duration(SystemClock.elapsedRealtime()));
        kv("Часовой пояс", TimeZone.getDefault().getID());
        kv("Язык", Locale.getDefault());
        kv("24-часовой формат", DateFormat.is24HourFormat(ctx));
    }

    private void build() {
        kv("Производитель (MANUFACTURER)", Build.MANUFACTURER);
        kv("Бренд (BRAND)", Build.BRAND);
        kv("Модель (MODEL)", Build.MODEL);
        kv("Устройство (DEVICE)", Build.DEVICE);
        kv("Продукт (PRODUCT)", Build.PRODUCT);
        kv("Плата (BOARD)", Build.BOARD);
        kv("Железо (HARDWARE)", Build.HARDWARE);
        kv("Загрузчик (BOOTLOADER)", Build.BOOTLOADER);
        kv("Радио (baseband)", Build.getRadioVersion());
        kv("Android версия", Build.VERSION.RELEASE);
        kv("API уровень (SDK_INT)", Build.VERSION.SDK_INT);
        kv("Кодовое имя", Build.VERSION.CODENAME);
        kv("Инкремент сборки", Build.VERSION.INCREMENTAL);
        kv("Патч безопасности", Build.VERSION.SECURITY_PATCH);
        kv("Базовая ОС", Build.VERSION.BASE_OS);
        kv("Сборка (DISPLAY)", Build.DISPLAY);
        kv("ID сборки", Build.ID);
        kv("Тип / теги", Build.TYPE + " / " + Build.TAGS);
        kv("Дата сборки", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(Build.TIME)));
        kv("Отпечаток (FINGERPRINT)", Build.FINGERPRINT);
        kv("Хост / пользователь сборки", Build.HOST + " / " + Build.USER);
        if (Build.VERSION.SDK_INT >= 31) {
            kv("Чип (SOC)", Build.SOC_MANUFACTURER + " " + Build.SOC_MODEL);
            kv("Артикул (SKU)", Build.SKU);
            kv("Класс производительности Android", Build.VERSION.MEDIA_PERFORMANCE_CLASS);
        }
        kv("Поддерживаемые ABI", Arrays.toString(Build.SUPPORTED_ABIS));
        kv("32-бит ABI", Arrays.toString(Build.SUPPORTED_32_BIT_ABIS));
        kv("64-бит ABI", Arrays.toString(Build.SUPPORTED_64_BIT_ABIS));
        kv("Ядро Linux", readFile("/proc/version"));
    }

    private void cpu() {
        kv("Чип", soc());
        long[] max = maxFreqs();
        kv("Ядер", max.length);
        String groups = Fmt.clusters(max);
        kv("Группы ядер", groups.isEmpty() ? "телефон не сообщает" : groups);
        for (int i = 0; i < max.length; i++) {
            String base = "/sys/devices/system/cpu/cpu" + i + "/cpufreq/";
            kv("Ядро " + i + ", кГц (мин / макс / сейчас)", readFile(base + "cpuinfo_min_freq") + " / "
                    + readFile(base + "cpuinfo_max_freq") + " / " + readFile(base + "scaling_cur_freq"));
        }
        kv("Архитектура", System.getProperty("os.arch"));
        line("[/proc/cpuinfo]");
        line(readFile("/proc/cpuinfo"));
    }

    private void memory() {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        kv("Всего RAM", Fmt.bytes(mi.totalMem));
        kv("Свободно RAM", Fmt.bytes(mi.availMem));
        kv("Порог нехватки", Fmt.bytes(mi.threshold));
        kv("Мало памяти сейчас", mi.lowMemory);
        kv("Low-RAM устройство", am.isLowRamDevice());
        kv("Лимит кучи приложения (memoryClass), МБ", am.getMemoryClass());
        kv("Лимит largeHeap, МБ", am.getLargeMemoryClass());
        Runtime rt = Runtime.getRuntime();
        kv("Java куча max / выделено / свободно", Fmt.bytes(rt.maxMemory()) + " / " + Fmt.bytes(rt.totalMemory()) + " / " + Fmt.bytes(rt.freeMemory()));
        line("--- /proc/meminfo ---");
        line(readFile("/proc/meminfo"));
    }

    private void storage() throws Exception {
        long[] disk = disk();
        kv("Накопитель", Fmt.disk(disk[0]) + ", свободно " + Fmt.disk(disk[1]));
        stat("Внутренняя (data)", Environment.getDataDirectory());
        stat("Система (system)", Environment.getRootDirectory());
        File ext = Environment.getExternalStorageDirectory();
        stat("Общая память (" + ext.getPath() + ")", ext);
        kv("Состояние общей памяти", Environment.getExternalStorageState());
        kv("Общая память эмулирована", Environment.isExternalStorageEmulated());
        kv("Общая память съёмная", Environment.isExternalStorageRemovable());
        File[] dirs = ctx.getExternalFilesDirs(null);
        kv("Томов для приложений (вкл. SD-карту)", dirs.length);
        for (File f : dirs) if (f != null) stat("  Том " + f.getPath(), f);
    }

    private void stat(String name, File f) {
        StatFs s = new StatFs(f.getPath());
        kv(name, "всего " + Fmt.bytes(s.getTotalBytes()) + ", свободно " + Fmt.bytes(s.getAvailableBytes()));
    }

    private void battery() {
        Intent b = batteryIntent();
        int level = level(b);
        BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
        kv("Заряд", level + "%");
        kv("Состояние", batteryStatus(b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)));
        kv("Питание", plugged(b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)));
        kv("Здоровье по данным системы", batteryHealth(b.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)));
        kv("Температура", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0 + " °C");
        kv("Напряжение", b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) + " мВ");
        kv("Технология", b.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY));

        double design = designCapacity();
        kv("Ёмкость по паспорту", design > 0 ? Math.round(design) + " мАч" : "телефон не сообщает");
        long charge = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        kv("Остаток заряда", charge > 0 ? charge / 1000 + " мАч" : "телефон не сообщает");
        int real = Fmt.realCapacity(charge, level, design);
        kv("Реальная ёмкость (примерно)", real == 0 ? "нельзя оценить"
                : real + " мАч, это " + Math.round(real * 100 / design) + "% от паспортной");
        if (Build.VERSION.SDK_INT >= 34) {
            int cycles = b.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1);
            kv("Циклов зарядки", cycles > 0 ? cycles : "телефон не сообщает");
        }
        long now = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        kv("Ток сейчас (как отдаёт датчик)", now == Long.MIN_VALUE ? "телефон не сообщает" : now);
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        kv("Энергосбережение", pm.isPowerSaveMode() ? "включено" : "выключено");
        if (Build.VERSION.SDK_INT >= 29) kv("Перегрев", thermal(pm.getCurrentThermalStatus()));
    }

    /** Паспортная ёмкость есть только во внутреннем классе Android; если он закрыт, возвращаем 0. */
    private double designCapacity() {
        try {
            Class<?> c = Class.forName("com.android.internal.os.PowerProfile");
            Object profile = c.getConstructor(Context.class).newInstance(ctx);
            return (Double) c.getMethod("getBatteryCapacity").invoke(profile);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String thermal(int s) {
        String[] names = {"нет", "лёгкий", "умеренный", "сильный", "критический", "аварийный", "телефон отключается"};
        return s >= 0 && s < names.length ? names[s] : String.valueOf(s);
    }

    private void display() {
        Display d = screen();
        DisplayMetrics real = new DisplayMetrics();
        d.getRealMetrics(real);
        DisplayMetrics app = new DisplayMetrics();
        d.getMetrics(app);

        kv("Разрешение (физическое), px", real.widthPixels + " x " + real.heightPixels);
        kv("Доступно приложению, px", app.widthPixels + " x " + app.heightPixels);
        kv("Размер в dp", Math.round(real.widthPixels / real.density) + " x " + Math.round(real.heightPixels / real.density));
        kv("densityDpi", real.densityDpi + " (" + densityBucket(real.densityDpi) + ")");
        kv("density (коэф. dp→px)", real.density);
        kv("scaledDensity (шрифты)", real.scaledDensity);
        kv("Реальные xdpi / ydpi", real.xdpi + " / " + real.ydpi);
        double wIn = real.widthPixels / real.xdpi, hIn = real.heightPixels / real.ydpi;
        kv("Физический размер (по xdpi/ydpi), мм", Math.round(wIn * 25.4) + " x " + Math.round(hIn * 25.4)
                + String.format(Locale.US, ", диагональ %.2f\"", Math.sqrt(wIn * wIn + hIn * hIn)));
        kv("Частота обновления, Гц", d.getRefreshRate());
        kv("Широкий цветовой охват", d.isWideColorGamut());
        kv("Имя дисплея", d.getName());
        kv("Поворот", d.getRotation() * 90 + "°");
        for (Display.Mode m : d.getSupportedModes()) {
            kv("Режим " + m.getModeId(), m.getPhysicalWidth() + "x" + m.getPhysicalHeight() + " @" + m.getRefreshRate());
        }
        if (d.getHdrCapabilities() != null) {
            kv("HDR", Fmt.hdr(d.getHdrCapabilities().getSupportedHdrTypes()));
        }

        Configuration c = ctx.getResources().getConfiguration();
        kv("screenWidthDp x screenHeightDp", c.screenWidthDp + " x " + c.screenHeightDp);
        kv("smallestScreenWidthDp", c.smallestScreenWidthDp);
        kv("Круглый экран", c.isScreenRound());
        kv("Класс размера экрана", screenSize(c.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK));
        kv("Тип UI (uiMode)", uiType(c.uiMode & Configuration.UI_MODE_TYPE_MASK));
        kv("Ночной режим", (c.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
        kv("Масштаб шрифта", c.fontScale);
        kv("Ориентация", c.orientation == Configuration.ORIENTATION_LANDSCAPE ? "альбомная" : "портретная");
        kv("Тачскрин", c.touchscreen == Configuration.TOUCHSCREEN_FINGER ? "палец" : String.valueOf(c.touchscreen));
        kv("Строка состояния, px", dimen("status_bar_height"));
        kv("Панель навигации, px", dimen("navigation_bar_height"));
        kv("Яркость (0-255)", settingSystem(Settings.System.SCREEN_BRIGHTNESS));
        kv("Авто-яркость", "1".equals(settingSystem(Settings.System.SCREEN_BRIGHTNESS_MODE)));
        kv("Тайм-аут экрана, мс", settingSystem(Settings.System.SCREEN_OFF_TIMEOUT));
    }

    private void cameras() throws Exception {
        CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        String[] ids = cm.getCameraIdList();
        kv("Камер открыто для приложений", ids.length);
        line("Производитель может скрывать от приложений часть камер и полное разрешение матрицы.");
        for (String id : ids) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            line("");
            line("[Камера " + id + ", " + (facing == null ? "?" : facing == CameraCharacteristics.LENS_FACING_FRONT ? "фронтальная"
                    : facing == CameraCharacteristics.LENS_FACING_BACK ? "основная" : "внешняя") + "]");
            lens(ch);
            kv("Вспышка", Boolean.TRUE.equals(ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)) ? "есть" : "нет");
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map == null ? null : map.getOutputSizes(ImageFormat.JPEG);
            if (sizes != null) kv("Размеры фото", Arrays.toString(sizes));
            if (Build.VERSION.SDK_INT >= 28) {
                for (String part : ch.getPhysicalCameraIds()) {
                    line("[Объектив " + part + " в составе камеры " + id + "]");
                    lens(cm.getCameraCharacteristics(part));
                }
            }
        }
    }

    private void lens(CameraCharacteristics ch) {
        kv("Матрица", String.format(Locale.US, "%.1f Мп", megapixels(ch)));
        SizeF mm = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (mm != null) kv("Размер матрицы", String.format(Locale.US, "%.1f × %.1f мм", mm.getWidth(), mm.getHeight()));
        float[] f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
        if (f != null) kv("Диафрагма", "f/" + Arrays.toString(f).replaceAll("[\\[\\]]", "").replace(", ", ", f/"));
        float[] focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        if (focal != null) kv("Фокусное расстояние, мм", Arrays.toString(focal).replaceAll("[\\[\\]]", ""));
        int[] ois = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
        boolean stab = false;
        if (ois != null) for (int m : ois) stab |= m == CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON;
        kv("Оптическая стабилизация", stab ? "есть" : "нет");
    }

    private void graphics() {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ConfigurationInfo ci = am.getDeviceConfigurationInfo();
        kv("OpenGL ES (заявлено)", ci.getGlEsVersion());

        for (FeatureInfo f : ctx.getPackageManager().getSystemAvailableFeatures()) {
            if (PackageManager.FEATURE_VULKAN_HARDWARE_VERSION.equals(f.name)) kv("Vulkan", Fmt.vulkan(f.version));
        }
        EGLDisplay dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(dpy, ver, 0, ver, 1)) { line("EGL не запустился"); return; }
        EGLContext ctxGl = EGL14.EGL_NO_CONTEXT;
        EGLSurface surf = EGL14.EGL_NO_SURFACE;
        try {
            kv("EGL", ver[0] + "." + ver[1] + ", " + EGL14.eglQueryString(dpy, EGL14.EGL_VENDOR));
            int[] attrs = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(dpy, attrs, 0, cfg, 0, 1, n, 0) || n[0] == 0) { line("Нет подходящей конфигурации EGL"); return; }
            ctxGl = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            surf = EGL14.eglCreatePbufferSurface(dpy, cfg[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (ctxGl == EGL14.EGL_NO_CONTEXT || surf == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(dpy, surf, surf, ctxGl)) {
                line("Не удалось создать OpenGL контекст");
                return;
            }
            kv("GPU (GL_RENDERER)", GLES20.glGetString(GLES20.GL_RENDERER));
            kv("Производитель GPU", GLES20.glGetString(GLES20.GL_VENDOR));
            kv("Версия GL", GLES20.glGetString(GLES20.GL_VERSION));
            kv("Версия GLSL", GLES20.glGetString(GLES20.GL_SHADING_LANGUAGE_VERSION));
            int[] v = new int[2];
            GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, v, 0);
            kv("Макс. размер текстуры", v[0]);
            GLES20.glGetIntegerv(GLES20.GL_MAX_VIEWPORT_DIMS, v, 0);
            kv("Макс. viewport", v[0] + " x " + v[1]);
            kv("Расширения GL", GLES20.glGetString(GLES20.GL_EXTENSIONS));
        } finally {
            EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf);
            if (ctxGl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctxGl);
            EGL14.eglTerminate(dpy);
        }
    }

    private void sensors() {
        SensorManager sm = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
        List<Sensor> list = sm.getSensorList(Sensor.TYPE_ALL);
        kv("Всего датчиков", list.size());
        for (Sensor s : list) {
            line("- " + s.getName() + " [" + s.getStringType() + ", тип " + s.getType() + "]");
            line("    производитель " + s.getVendor() + ", диапазон " + s.getMaximumRange() + ", точность " + s.getResolution()
                    + ", " + s.getPower() + " мА, мин. задержка " + s.getMinDelay() + " мкс");
        }
    }

    private void audio() {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int[] streams = {AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_RING,
                AudioManager.STREAM_MUSIC, AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION};
        String[] names = {"Разговор", "Система", "Звонок", "Медиа", "Будильник", "Уведомления"};
        for (int i = 0; i < streams.length; i++) {
            kv("Громкость " + names[i], am.getStreamVolume(streams[i]) + " из " + am.getStreamMaxVolume(streams[i]));
        }
        kv("Режим звонка", am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL ? "обычный"
                : am.getRingerMode() == AudioManager.RINGER_MODE_VIBRATE ? "вибрация" : "без звука");
        kv("Частота вывода, Гц", am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE));
        kv("Кадров в буфере", am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER));
        for (AudioDeviceInfo dev : am.getDevices(AudioManager.GET_DEVICES_ALL)) {
            line("- " + (dev.isSink() ? "выход" : "вход") + ": " + Fmt.audioDevice(dev.getType()) + ", " + dev.getProductName());
        }
        Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        kv("Вибромотор", vib != null && vib.hasVibrator());
        if (vib != null) kv("Регулировка силы вибрации", vib.hasAmplitudeControl());
    }

    private void telephony() {
        TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
        if (tm == null || tm.getPhoneType() == TelephonyManager.PHONE_TYPE_NONE) { line("Модуля связи нет"); return; }
        kv("Слотов SIM", Build.VERSION.SDK_INT >= 30 ? tm.getActiveModemCount() : tm.getPhoneCount());
        kv("eSIM", ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY_EUICC) ? "поддерживается" : "нет");
        kv("SIM-карта", simState(tm.getSimState()));
        kv("Оператор SIM", tm.getSimOperatorName() + " (" + tm.getSimOperator() + ", " + tm.getSimCountryIso() + ")");
        kv("Сеть", tm.getNetworkOperatorName() + " (" + tm.getNetworkOperator() + ", " + tm.getNetworkCountryIso() + ")");
        kv("Роуминг", tm.isNetworkRoaming() ? "да" : "нет");
        // Тип сети без запроса разрешения у пользователя доступен с Android 13
        if (Build.VERSION.SDK_INT >= 33) kv("Тип мобильной сети", netType(tm.getDataNetworkType()));
    }

    private static String netType(int t) {
        switch (t) {
            case TelephonyManager.NETWORK_TYPE_NR: return "5G";
            case TelephonyManager.NETWORK_TYPE_LTE: return "4G (LTE), в том числе 5G поверх LTE";
            case TelephonyManager.NETWORK_TYPE_UNKNOWN: return "нет подключения";
            case TelephonyManager.NETWORK_TYPE_GPRS:
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_GSM: return "2G";
            default: return "3G или другой (" + t + ")";
        }
    }

    private void network() {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
        kv("Интернет через", nc == null ? "нет подключения" : nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
                : nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "мобильную сеть" : "другое подключение");
        kv("VPN", nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "включён" : "выключен");

        WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            line("Wi-Fi: нет");
        } else {
            kv("Wi-Fi", wm.isWifiEnabled() ? "включён" : "выключен");
            kv("Wi-Fi 5 ГГц", yes(wm.is5GHzBandSupported()));
            if (Build.VERSION.SDK_INT >= 30) {
                kv("Wi-Fi 6 ГГц", yes(wm.is6GHzBandSupported()));
                kv("Wi-Fi 6 (ax)", yes(wm.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11AX)));
            }
            if (Build.VERSION.SDK_INT >= 33) kv("Wi-Fi 7 (be)", yes(wm.isWifiStandardSupported(ScanResult.WIFI_STANDARD_11BE)));
            WifiInfo wi = wm.getConnectionInfo();
            if (wi != null && wi.getLinkSpeed() > 0) {
                kv("Скорость и сигнал Wi-Fi", wi.getLinkSpeed() + " Мбит/с, " + wi.getRssi() + " дБм, " + wi.getFrequency() + " МГц");
            }
        }

        PackageManager pm = ctx.getPackageManager();
        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) {
            line("Bluetooth: нет");
        } else {
            kv("Bluetooth", bt.isEnabled() ? "включён" : "выключен");
            kv("Bluetooth LE", yes(pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)));
        }
        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(ctx);
        kv("NFC", nfc == null ? "нет" : nfc.isEnabled() ? "есть, включён" : "есть, выключен");
        kv("ИК-порт", yes(pm.hasSystemFeature(PackageManager.FEATURE_CONSUMER_IR)));
        kv("UWB", yes(pm.hasSystemFeature("android.hardware.uwb")));
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        kv("GPS", !pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS) ? "нет"
                : lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ? "есть, включён" : "есть, выключен");
    }

    private void security() {
        PackageManager pm = ctx.getPackageManager();
        kv("Патч безопасности", Build.VERSION.SECURITY_PATCH);
        KeyguardManager kg = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        kv("Блокировка экрана", kg.isDeviceSecure() ? "настроена" : "не настроена");
        kv("Сканер отпечатка", yes(pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)));
        DevicePolicyManager dp = (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
        int enc = dp == null ? -1 : dp.getStorageEncryptionStatus();
        kv("Шифрование памяти", enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER || enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE
                ? "включено" : "не подтверждено (" + enc + ")");
        String boot = prop("ro.boot.verifiedbootstate");
        kv("Загрузчик", boot.equals("green") ? "заблокирован, прошивка заводская" : boot.equals("orange") ? "разблокирован"
                : boot.isEmpty() ? "телефон не сообщает" : boot);
        boolean su = false;
        for (String p : new String[]{"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su"}) su |= new File(p).exists();
        kv("Root", su ? "найден файл su" : "следов не найдено");
        kv("Widevine (качество онлайн-кино)", widevine());
    }

    private static String widevine() {
        MediaDrm drm = null;
        try {
            drm = new MediaDrm(new UUID(0xEDEF8BA979D64ACEL, 0xA3C827DCD51D21EDL));
            String l = drm.getPropertyString("securityLevel");
            return l.equals("L1") ? "L1, доступны HD и 4K" : l + ", обычно только до 480p";
        } catch (Exception e) {
            return "нет";
        } finally {
            if (drm != null) drm.release();
        }
    }

    private void system() {
        kv("Java VM", System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version"));
        PackageManager pm = ctx.getPackageManager();
        PackageInfo wv = WebView.getCurrentWebViewPackage();
        kv("WebView", wv == null ? "?" : wv.packageName + " " + wv.versionName);
        ResolveInfo home = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        kv("Лаунчер по умолчанию", home == null ? "?" : home.activityInfo.packageName);
        kv("Режим разработчика", "1".equals(settingGlobal(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED)));
        kv("Отладка по USB (adb)", "1".equals(settingGlobal(Settings.Global.ADB_ENABLED)));
        kv("Скорость анимации", settingGlobal(Settings.Global.ANIMATOR_DURATION_SCALE));
        kv("Клавиатура по умолчанию", Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD));
        kv("SELinux", readFile("/sys/fs/selinux/enforce").equals("1") ? "enforcing" : readFile("/sys/fs/selinux/enforce"));
    }

    private void input() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null) line("- " + d.getName() + ": " + sources(d.getSources()));
        }
    }

    private void features() {
        FeatureInfo[] list = ctx.getPackageManager().getSystemAvailableFeatures();
        List<String> names = new ArrayList<>();
        for (FeatureInfo f : list) {
            names.add(f.name != null ? f.name + (f.version != 0 ? " (v" + f.version + ")" : "")
                    : "OpenGL ES " + f.getGlEsVersion());
        }
        java.util.Collections.sort(names);
        kv("Всего", names.size());
        for (String n : names) line("- " + n);
    }

    private void codecs() {
        for (MediaCodecInfo ci : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
            line("- " + (ci.isEncoder() ? "кодер " : "декодер ") + ci.getName() + ": " + Arrays.toString(ci.getSupportedTypes()));
        }
    }

    private void packages() {
        PackageManager pm = ctx.getPackageManager();
        List<PackageInfo> list = pm.getInstalledPackages(0);
        List<String> user = new ArrayList<>(), sys = new ArrayList<>();
        for (PackageInfo p : list) {
            ApplicationInfo ai = p.applicationInfo;
            if (ai == null) continue;
            String row = "- " + ai.loadLabel(pm) + " | " + p.packageName + " | " + p.versionName + " (" + (Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode) + ")"
                    + (ai.enabled ? "" : " | ОТКЛЮЧЕНО");
            ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 ? sys : user).add(row);
        }
        java.util.Collections.sort(user);
        java.util.Collections.sort(sys);
        line("Установленные пользователем: " + user.size());
        for (String s : user) line(s);
        line("Системные: " + sys.size());
        for (String s : sys) line(s);
    }

    private void props() throws Exception {
        for (String l : exec("getprop")) line(Fmt.maskProp(l));
    }

    // ---------- Помощники ----------

    private static String yes(boolean b) { return b ? "есть" : "нет"; }

    private static String prop(String key) {
        try {
            List<String> out = exec("getprop", key);
            return out.isEmpty() ? "" : out.get(0).trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static List<String> exec(String... cmd) throws Exception {
        List<String> out = new ArrayList<>();
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) out.add(l);
        } finally {
            p.destroy();
        }
        return out;
    }

    private String settingSystem(String key) {
        String v = Settings.System.getString(ctx.getContentResolver(), key);
        return v == null ? "?" : v;
    }

    private String settingGlobal(String key) {
        String v = Settings.Global.getString(ctx.getContentResolver(), key);
        return v == null ? "?" : v;
    }

    private String dimen(String name) {
        Resources r = ctx.getResources();
        int id = r.getIdentifier(name, "dimen", "android");
        return id > 0 ? String.valueOf(r.getDimensionPixelSize(id)) : "?";
    }

    private static String readFile(String path) {
        File f = new File(path);
        if (!f.canRead()) return "нет доступа";
        StringBuilder out = new StringBuilder();
        char[] buf = new char[4096];
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8)) {
            int n;
            while ((n = r.read(buf)) > 0 && out.length() < 256 * 1024) out.append(buf, 0, n);
        } catch (Exception e) {
            return "нет доступа";
        }
        return out.toString().trim();
    }

    private static String densityBucket(int dpi) {
        if (dpi <= 120) return "ldpi";
        if (dpi <= 160) return "mdpi";
        if (dpi <= 240) return "hdpi";
        if (dpi <= 320) return "xhdpi";
        if (dpi <= 480) return "xxhdpi";
        return "xxxhdpi";
    }

    private static String screenSize(int s) {
        switch (s) {
            case Configuration.SCREENLAYOUT_SIZE_SMALL: return "small";
            case Configuration.SCREENLAYOUT_SIZE_NORMAL: return "normal";
            case Configuration.SCREENLAYOUT_SIZE_LARGE: return "large";
            case Configuration.SCREENLAYOUT_SIZE_XLARGE: return "xlarge";
            default: return "не задан";
        }
    }

    private static String uiType(int t) {
        switch (t) {
            case Configuration.UI_MODE_TYPE_NORMAL: return "обычный";
            case Configuration.UI_MODE_TYPE_WATCH: return "часы";
            case Configuration.UI_MODE_TYPE_TELEVISION: return "ТВ";
            case Configuration.UI_MODE_TYPE_CAR: return "авто";
            case Configuration.UI_MODE_TYPE_DESK: return "док";
            case Configuration.UI_MODE_TYPE_APPLIANCE: return "прибор";
            default: return String.valueOf(t);
        }
    }

    private static String batteryStatus(int s) {
        switch (s) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "заряжается";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "разряжается";
            case BatteryManager.BATTERY_STATUS_FULL: return "полная";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "не заряжается";
            default: return "неизвестно";
        }
    }

    private static String plugged(int p) {
        if (p == 0) return "от батареи";
        List<String> s = new ArrayList<>();
        if ((p & BatteryManager.BATTERY_PLUGGED_AC) != 0) s.add("сеть");
        if ((p & BatteryManager.BATTERY_PLUGGED_USB) != 0) s.add("USB");
        if ((p & BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0) s.add("беспроводная");
        return s.isEmpty() ? String.valueOf(p) : String.join(", ", s);
    }

    private static String batteryHealth(int h) {
        switch (h) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "хорошее";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "перегрев";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "изношена";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "перенапряжение";
            case BatteryManager.BATTERY_HEALTH_COLD: return "холодная";
            default: return "неизвестно";
        }
    }

    private static String simState(int s) {
        switch (s) {
            case TelephonyManager.SIM_STATE_ABSENT: return "нет SIM";
            case TelephonyManager.SIM_STATE_READY: return "готова";
            case TelephonyManager.SIM_STATE_PIN_REQUIRED: return "нужен PIN";
            case TelephonyManager.SIM_STATE_PUK_REQUIRED: return "нужен PUK";
            case TelephonyManager.SIM_STATE_NETWORK_LOCKED: return "заблокирована сетью";
            default: return "неизвестно (" + s + ")";
        }
    }

    private static String sources(int src) {
        List<String> s = new ArrayList<>();
        if ((src & InputDevice.SOURCE_TOUCHSCREEN) == InputDevice.SOURCE_TOUCHSCREEN) s.add("тачскрин");
        if ((src & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD) s.add("кнопки");
        if ((src & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD) s.add("D-pad");
        if ((src & InputDevice.SOURCE_ROTARY_ENCODER) == InputDevice.SOURCE_ROTARY_ENCODER) s.add("колёсико");
        if ((src & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE) s.add("мышь");
        return s.isEmpty() ? String.format("0x%08x", src) : String.join(", ", s);
    }
}
