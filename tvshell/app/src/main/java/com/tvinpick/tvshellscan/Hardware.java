package com.tvinpick.tvshellscan;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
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
import android.location.LocationManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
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
import android.os.StatFs;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.format.DateFormat;
import android.util.DisplayMetrics;
import android.util.Size;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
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

/** Собирает всё, что можно узнать об устройстве без root, в один текстовый отчёт. */
final class Hardware {
    private final Context ctx;
    private final StringBuilder sb = new StringBuilder();

    Hardware(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    interface Section { void fill() throws Throwable; }

    String run() {
        section("Время и язык", this::general);
        section("Устройство и Android (Build)", this::build);
        section("Экран", this::display);
        section("Процессор", this::cpu);
        section("Память (RAM)", this::memory);
        section("Хранилище", this::storage);
        section("Батарея", this::battery);
        section("Графика (OpenGL)", this::graphics);
        section("Датчики", this::sensors);
        section("Камеры", this::cameras);
        section("Звук и вибрация", this::audio);
        section("Мобильная связь", this::telephony);
        section("Сеть, Wi-Fi, Bluetooth, NFC, GPS", this::network);
        section("Кнопки и устройства ввода", this::input);
        section("Система и настройки", this::system);
        section("Возможности системы (features)", this::features);
        section("Медиакодеки", this::codecs);
        section("Установленные приложения", this::packages);
        section("Системные свойства (getprop)", this::props);
        return sb.toString();
    }

    private void section(String title, Section s) {
        sb.append("\n=== Железо: ").append(title).append(" ===\n");
        try {
            s.fill();
        } catch (Throwable t) {
            sb.append("!! Ошибка в разделе: ").append(t).append('\n');
        }
    }

    private void kv(String k, Object v) {
        sb.append(k).append(": ").append(v).append('\n');
    }

    private void line(String s) { sb.append(s).append('\n'); }

    // ---------- Разделы ----------

    private void general() {
        kv("Дата отчёта", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date()));
        try {
            PackageInfo me = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            kv("Версия программы", me.versionName);
        } catch (PackageManager.NameNotFoundException ignored) { }
        kv("Время работы с включения", duration(SystemClock.elapsedRealtime()));
        kv("Часовой пояс", TimeZone.getDefault().getID());
        kv("Язык (Locale)", Locale.getDefault());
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
        if (Build.VERSION.SDK_INT >= 23) {
            kv("Патч безопасности", Build.VERSION.SECURITY_PATCH);
            kv("Базовая ОС", Build.VERSION.BASE_OS);
        }
        kv("Сборка (DISPLAY)", Build.DISPLAY);
        kv("ID сборки", Build.ID);
        kv("Тип / теги", Build.TYPE + " / " + Build.TAGS);
        kv("Дата сборки", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(Build.TIME)));
        kv("Отпечаток (FINGERPRINT)", Build.FINGERPRINT);
        kv("Хост / пользователь сборки", Build.HOST + " / " + Build.USER);
        kv("Поддерживаемые ABI", Arrays.toString(Build.SUPPORTED_ABIS));
        kv("32-бит ABI", Arrays.toString(Build.SUPPORTED_32_BIT_ABIS));
        kv("64-бит ABI", Arrays.toString(Build.SUPPORTED_64_BIT_ABIS));
        kv("Ядро Linux", readFile("/proc/version"));
    }

    private void display() {
        WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        Display d = wm.getDefaultDisplay();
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
        kv("Имя дисплея", d.getName());
        kv("Поворот", d.getRotation() * 90 + "°");
        if (Build.VERSION.SDK_INT >= 23) {
            for (Display.Mode m : d.getSupportedModes()) {
                kv("Режим " + m.getModeId(), m.getPhysicalWidth() + "x" + m.getPhysicalHeight() + " @" + m.getRefreshRate());
            }
        }
        if (Build.VERSION.SDK_INT >= 24 && d.getHdrCapabilities() != null) {
            kv("HDR типы", Arrays.toString(d.getHdrCapabilities().getSupportedHdrTypes()));
        }

        Configuration c = ctx.getResources().getConfiguration();
        kv("screenWidthDp x screenHeightDp", c.screenWidthDp + " x " + c.screenHeightDp);
        kv("smallestScreenWidthDp", c.smallestScreenWidthDp);
        if (Build.VERSION.SDK_INT >= 23) kv("Круглый экран", c.isScreenRound());
        kv("Класс размера экрана", screenSize(c.screenLayout & Configuration.SCREENLAYOUT_SIZE_MASK));
        kv("Тип UI (uiMode)", uiType(c.uiMode & Configuration.UI_MODE_TYPE_MASK));
        kv("Ночной режим", (c.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
        kv("Масштаб шрифта", c.fontScale);
        kv("Ориентация", c.orientation == Configuration.ORIENTATION_LANDSCAPE ? "альбомная" : "портретная");
        kv("Тачскрин", c.touchscreen == Configuration.TOUCHSCREEN_FINGER ? "палец" : String.valueOf(c.touchscreen));
        kv("Строка состояния, px", dimen("status_bar_height"));
        kv("Панель навигации, px", dimen("navigation_bar_height"));
        kv("Яркость (0-255)", settingSystem(Settings.System.SCREEN_BRIGHTNESS));
        kv("Авто-яркость", settingSystem(Settings.System.SCREEN_BRIGHTNESS_MODE));
        kv("Тайм-аут экрана, мс", settingSystem(Settings.System.SCREEN_OFF_TIMEOUT));
    }

    private void cpu() {
        kv("Ядер (availableProcessors)", Runtime.getRuntime().availableProcessors());
        kv("os.arch", System.getProperty("os.arch"));
        kv("Ядра possible / online", readFile("/sys/devices/system/cpu/possible") + " / " + readFile("/sys/devices/system/cpu/online"));
        for (int i = 0; i < 16; i++) {
            String base = "/sys/devices/system/cpu/cpu" + i + "/cpufreq/";
            if (!new File("/sys/devices/system/cpu/cpu" + i).exists()) break;
            kv("cpu" + i + " частота мин/макс/сейчас, кГц",
                    readFile(base + "cpuinfo_min_freq") + " / " + readFile(base + "cpuinfo_max_freq") + " / " + readFile(base + "scaling_cur_freq")
                            + ", governor " + readFile(base + "scaling_governor"));
        }
        line("--- /proc/cpuinfo ---");
        line(readFile("/proc/cpuinfo"));
    }

    private void memory() {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        kv("Всего RAM", bytes(mi.totalMem));
        kv("Свободно RAM", bytes(mi.availMem));
        kv("Порог нехватки", bytes(mi.threshold));
        kv("Мало памяти сейчас", mi.lowMemory);
        kv("Low-RAM устройство", am.isLowRamDevice());
        kv("Лимит кучи приложения (memoryClass), МБ", am.getMemoryClass());
        kv("Лимит largeHeap, МБ", am.getLargeMemoryClass());
        Runtime rt = Runtime.getRuntime();
        kv("Java куча max / выделено / свободно", bytes(rt.maxMemory()) + " / " + bytes(rt.totalMemory()) + " / " + bytes(rt.freeMemory()));
        line("--- /proc/meminfo ---");
        line(readFile("/proc/meminfo"));
    }

    private void storage() {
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
        kv(name, "всего " + bytes(s.getTotalBytes()) + ", свободно " + bytes(s.getAvailableBytes()));
    }

    private void battery() {
        Intent b = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) { line("Нет данных о батарее"); return; }
        int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        kv("Заряд", scale > 0 ? (level * 100 / scale) + "%" : "?");
        kv("Состояние", batteryStatus(b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)));
        kv("Питание", plugged(b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)));
        kv("Здоровье", batteryHealth(b.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)));
        kv("Температура, °C", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0);
        if (!b.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)
                || (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)
                    == Configuration.UI_MODE_TYPE_TELEVISION) {
            line("Это телевизор: настоящей батареи нет, значения ниже условные.");
        }
        kv("Напряжение, мВ", b.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0));
        kv("Технология", b.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY));
        BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
        if (bm != null) {
            kv("Заряд (BatteryManager), %", known(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)));
            kv("Остаток заряда, мкАч", known(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)));
            kv("Ток сейчас, мкА", known(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)));
        }
        kv("Ёмкость (power_supply)", readFile("/sys/class/power_supply/battery/charge_full_design"));
    }

    private void graphics() {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        ConfigurationInfo ci = am.getDeviceConfigurationInfo();
        kv("OpenGL ES (заявлено)", ci.getGlEsVersion());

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

    private void cameras() throws Exception {
        kv("Камер (старый API)", android.hardware.Camera.getNumberOfCameras());
        CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
            Integer level = ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
            line("- Камера " + id + ": " + (facing == null ? "?" : facing == CameraCharacteristics.LENS_FACING_FRONT ? "фронтальная"
                    : facing == CameraCharacteristics.LENS_FACING_BACK ? "задняя" : "внешняя")
                    + ", уровень camera2 " + level + ", ориентация " + ch.get(CameraCharacteristics.SENSOR_ORIENTATION)
                    + "°, вспышка " + ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map != null) {
                Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
                line("    размеры фото (JPEG): " + Arrays.toString(sizes));
            }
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
        if (Build.VERSION.SDK_INT >= 23) {
            for (AudioDeviceInfo dev : am.getDevices(AudioManager.GET_DEVICES_ALL)) {
                line("- " + (dev.isSink() ? "выход" : "вход") + ": тип " + dev.getType() + ", " + dev.getProductName());
            }
        }
        Vibrator vib = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
        kv("Вибромотор", vib != null && vib.hasVibrator());
        if (Build.VERSION.SDK_INT >= 26 && vib != null) kv("Регулировка силы вибрации", vib.hasAmplitudeControl());
    }

    private void telephony() {
        TelephonyManager tm = (TelephonyManager) ctx.getSystemService(Context.TELEPHONY_SERVICE);
        if (tm == null) { line("Нет модуля связи"); return; }
        int type = tm.getPhoneType();
        kv("Тип телефона", type == TelephonyManager.PHONE_TYPE_GSM ? "GSM" : type == TelephonyManager.PHONE_TYPE_CDMA ? "CDMA"
                : type == TelephonyManager.PHONE_TYPE_NONE ? "нет" : String.valueOf(type));
        if (Build.VERSION.SDK_INT >= 23) kv("Слотов SIM", tm.getPhoneCount());
        kv("Состояние SIM", simState(tm.getSimState()));
        kv("Оператор SIM", tm.getSimOperatorName() + " (" + tm.getSimOperator() + ", " + tm.getSimCountryIso() + ")");
        kv("Сеть", tm.getNetworkOperatorName() + " (" + tm.getNetworkOperator() + ", " + tm.getNetworkCountryIso() + ")");
        kv("Роуминг", tm.isNetworkRoaming());
        kv("Мобильные данные (состояние)", tm.getDataState());
    }

    private void network() {
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm.getActiveNetworkInfo();
        kv("Активная сеть", ni == null ? "нет" : ni.getTypeName() + " " + ni.getSubtypeName() + ", подключено " + ni.isConnected());

        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            line("Wi-Fi: нет");
        } else {
            kv("Wi-Fi включён", wm.isWifiEnabled());
            kv("Wi-Fi 5 ГГц", wm.is5GHzBandSupported());
            WifiInfo wi = wm.getConnectionInfo();
            if (wi != null) kv("Wi-Fi скорость / сигнал", wi.getLinkSpeed() + " Мбит/с / " + wi.getRssi() + " дБм");
        }

        BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
        if (bt == null) {
            line("Bluetooth: нет");
        } else {
            kv("Bluetooth включён", bt.isEnabled());
            // На Android 12+ имя и сопряжённые устройства требуют отдельного разрешения — не нужны для оболочки
            if (Build.VERSION.SDK_INT < 31) {
                kv("Имя Bluetooth", bt.getName());
                for (BluetoothDevice d : bt.getBondedDevices()) line("- сопряжено: " + d.getName());
            }
        }

        NfcAdapter nfc = NfcAdapter.getDefaultAdapter(ctx);
        kv("NFC", nfc == null ? "нет" : "есть, включён " + nfc.isEnabled());

        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        for (String p : lm.getAllProviders()) kv("Геолокация " + p, lm.isProviderEnabled(p) ? "включено" : "выключено");
    }

    private void input() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null) continue;
            line("- " + d.getName() + (d.isVirtual() ? " (виртуальное)" : "") + ": " + sources(d.getSources())
                    + ", vendor " + d.getVendorId() + ", product " + d.getProductId());
        }
        int[] keys = {KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_POWER,
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_CAMERA, KeyEvent.KEYCODE_CALL,
                KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_STEM_PRIMARY};
        for (int k : keys) kv("Кнопка " + KeyEvent.keyCodeToString(k), KeyCharacterMap.deviceHasKey(k) ? "есть" : "нет");
        kv("Аппаратная кнопка меню", ViewConfiguration.get(ctx).hasPermanentMenuKey());
    }

    private void system() {
        kv("Java VM", System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version"));
        PackageManager pm = ctx.getPackageManager();
        String webview = "?";
        if (Build.VERSION.SDK_INT >= 26) {
            PackageInfo wv = WebView.getCurrentWebViewPackage();
            if (wv != null) webview = wv.packageName + " " + wv.versionName;
        } else {
            for (String p : new String[]{"com.google.android.webview", "com.android.webview"}) {
                try { webview = p + " " + pm.getPackageInfo(p, 0).versionName; break; } catch (PackageManager.NameNotFoundException ignored) { }
            }
        }
        kv("WebView", webview);
        ResolveInfo home = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        kv("Лаунчер по умолчанию", home == null ? "?" : home.activityInfo.packageName);
        kv("Режим разработчика", settingGlobal(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED));
        kv("Отладка по USB (adb)", settingGlobal(Settings.Global.ADB_ENABLED));
        kv("Скорость анимации", settingGlobal(Settings.Global.ANIMATOR_DURATION_SCALE));
        kv("Клавиатура по умолчанию", Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD));
        kv("SELinux", readFile("/sys/fs/selinux/enforce").equals("1") ? "enforcing" : readFile("/sys/fs/selinux/enforce"));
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
            String row = "- " + ai.loadLabel(pm) + " | " + p.packageName + " | " + p.versionName + " (" + p.versionCode + ")"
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
        Process p = new ProcessBuilder("getprop").redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) line(l);
        } finally {
            p.destroy();
        }
    }

    // ---------- Помощники ----------

    private static String known(int v) {
        return v == Integer.MIN_VALUE ? "нет данных" : String.valueOf(v);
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

    static String bytes(long b) {
        if (b < 1024) return b + " Б";
        if (b < 1024L * 1024) return String.format(Locale.US, "%.1f КБ", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f МБ", b / 1048576.0);
        return String.format(Locale.US, "%.2f ГБ", b / 1073741824.0);
    }

    private static String duration(long ms) {
        long m = ms / 60000;
        return (m / 1440) + " д " + (m / 60 % 24) + " ч " + (m % 60) + " мин";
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
