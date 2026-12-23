package app.aurora.tv;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.view.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.util.ReflectionHelpers;

import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31, qualifiers = "w960dp-h540dp-land-xhdpi", shadows = HomeActivityTest.Inputs.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class HomeActivityTest {
    @Implements(TvInputManager.class)
    public static class Inputs {
        static TvInputManager.TvInputCallback callback;
        static boolean present;
        static boolean denied;
        static int inputState;

        @Implementation
        public List<TvInputInfo> getTvInputList() {
            if (denied) throw new SecurityException("Restricted TV inputs");
            if (!present) return Collections.emptyList();
            TvInputInfo port = org.robolectric.shadow.api.Shadow.newInstanceOf(TvInputInfo.class);
            ReflectionHelpers.setField(port, "mId", "test/HDMI1");
            ReflectionHelpers.setField(port, "mLabel", "Xbox");
            ReflectionHelpers.setField(port, "mType", TvInputInfo.TYPE_HDMI);
            return Collections.singletonList(port);
        }

        @Implementation
        public int getInputState(String id) {
            if (denied) throw new SecurityException("Restricted TV inputs");
            return inputState;
        }

        @Implementation
        public void registerCallback(
                TvInputManager.TvInputCallback listener, android.os.Handler handler) {
            callback = listener;
        }

        @Implementation
        public void unregisterCallback(TvInputManager.TvInputCallback listener) {
            callback = null;
        }
    }

    @Test
    public void hdmiOnlySwitchesOnceOnConnection() {
        Inputs.present = true;
        activity.getSharedPreferences("aurora", 0)
                .edit()
                .putString("port", "test/HDMI1")
                .putBoolean("auto", true)
                .commit();
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        Intent launch = catalog.launch("hdmi");
        assertEquals(Intent.ACTION_VIEW, launch.getAction());
        assertEquals(TvContract.buildChannelUriForPassthroughInput("test/HDMI1"), launch.getData());
        AssistService service = Robolectric.setupService(AssistService.class);
        service.onStartCommand(new Intent(), 0, 1);
        Inputs.callback.onInputStateChanged("test/HDMI1", TvInputManager.INPUT_STATE_CONNECTED);
        assertNull(shadowOf(service).getNextStartedActivity());
        Inputs.callback.onInputStateChanged("test/HDMI1", TvInputManager.INPUT_STATE_DISCONNECTED);
        Inputs.callback.onInputStateChanged("test/HDMI2", TvInputManager.INPUT_STATE_CONNECTED);
        assertNull(shadowOf(service).getNextStartedActivity());
        Inputs.callback.onInputStateChanged("test/HDMI1", TvInputManager.INPUT_STATE_CONNECTED);
        assertEquals(launch.getData(), shadowOf(service).getNextStartedActivity().getData());
        Inputs.callback.onInputStateChanged("test/HDMI1", TvInputManager.INPUT_STATE_CONNECTED);
        assertNull(shadowOf(service).getNextStartedActivity());
        service.onDestroy();
        assertNull(Inputs.callback);
    }

    @Test
    public void removableMedia() {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        StorageManager storage = activity.getSystemService(StorageManager.class);
        assertFalse(catalog.hasUsb());
        StorageVolume usb =
                new org.robolectric.shadows.StorageVolumeBuilder(
                                "usb",
                                new File("/storage/AAAA-BBBB"),
                                "Флешка",
                                android.os.Process.myUserHandle(),
                                android.os.Environment.MEDIA_MOUNTED_READ_ONLY)
                        .setIsRemovable(true)
                        .setFsUuid("AAAA-BBBB")
                        .build();
        shadowOf(storage).addStorageVolume(usb);
        assertTrue(catalog.hasUsb());
        shadowOf(storage).resetStorageVolumeList();
        assertFalse(catalog.hasUsb());
    }

    ActivityController<HomeActivity> controller;
    HomeActivity activity;
    Dashboard screen;
    Panel panel;

    void key(int action, int code, int repeat) {
        activity.dispatchKeyEvent(new KeyEvent(100, 100 + repeat * 500, action, code, repeat));
    }

    void press(int code) {
        key(0, code, 0);
        key(1, code, 0);
    }

    @Before
    public void setup() {
        Inputs.present = false;
        Inputs.denied = false;
        Inputs.inputState = TvInputManager.INPUT_STATE_CONNECTED;
        shadowOf(RuntimeEnvironment.getApplication())
                .setSystemService(
                        Context.TV_INPUT_SERVICE,
                        org.robolectric.shadow.api.Shadow.newInstanceOf(TvInputManager.class));
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("aurora", 0)
                .edit()
                .clear()
                .putBoolean("layout.weather.hidden", true)
                .commit();
        for (String pkg :
                new String[] {Catalog.YOUTUBE, Catalog.SEND, Catalog.CAST, Catalog.LEARN}) {
            Intent intent =
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            ResolveInfo info = new ResolveInfo();
            info.activityInfo = new ActivityInfo();
            info.activityInfo.packageName = pkg;
            info.activityInfo.name = pkg + ".Main";
            info.activityInfo.exported = true;
            info.activityInfo.applicationInfo = new ApplicationInfo();
            info.activityInfo.applicationInfo.packageName = pkg;
            shadowOf(context.getPackageManager()).addResolveInfoForIntent(intent, info);
        }
        controller = Robolectric.buildActivity(HomeActivity.class).setup();
        activity = controller.get();
        screen = ReflectionHelpers.getField(activity, "screen");
        panel = ReflectionHelpers.getField(activity, "panel");
    }

    @After
    public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
    }

    void capture(String name) throws Exception {
        Bitmap bmp = snapshot(name);
        assertNotEquals(bmp.getPixel(10, 10), bmp.getPixel(1300, 550));
    }

    Bitmap snapshot(String name) throws Exception {
        View root = (View) screen.getParent().getParent();
        root.measure(
                View.MeasureSpec.makeMeasureSpec(1920, 1073741824),
                View.MeasureSpec.makeMeasureSpec(1080, 1073741824));
        root.layout(0, 0, 1920, 1080);
        Bitmap bmp = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bmp));
        writeImage(bmp, name);
        return bmp;
    }

    private void writeImage(Bitmap bmp, String name) throws IOException {
        File directory = new File("build/screenshots");
        directory.mkdirs();
        try (FileOutputStream file = new FileOutputStream(new File(directory, name + ".png"))) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, file);
        }
    }

    private void toggleIntro() {
        activity.remote("menu");
        for (int i = 0; i < 6; i++) press(20);
        press(23);
        for (int i = 0; i < 3; i++) press(20);
        press(23);
    }

    // Supply precise frame timestamps independently of Robolectric's automatic vsync.
    private void frameAt(SonyIntro intro, long ms) {
        Choreographer.getInstance().removeFrameCallback(intro);
        intro.doFrame(1_000_000_000L + ms * 1_000_000L);
    }

    @Test
    public void sonyAnimationAndCleanup() throws Exception {
        SonyIntro intro = ReflectionHelpers.getField(activity, "intro");
        View home = (View) screen.getParent();
        assertFalse(intro.playing());
        toggleIntro();
        assertFalse(panel.open());
        assertTrue(intro.playing());
        assertEquals(0f, home.getAlpha(), 0f);
        frameAt(intro, 0);
        Bitmap wave = snapshot("Wave");
        frameAt(intro, 500);
        Bitmap mark = snapshot("Sony");
        assertFalse(wave.sameAs(mark));
        assertTrue(
                Bitmap.createBitmap(wave, 0, 510, 1920, 570)
                        .sameAs(Bitmap.createBitmap(mark, 0, 510, 1920, 570)));
        assertSame(screen.gallery.scene().base, ReflectionHelpers.getField(intro, "wave"));
        frameAt(intro, 1600);
        assertTrue(mark.sameAs(snapshot("Hold")));
        frameAt(intro, 2350);
        assertEquals(128, (int) ReflectionHelpers.getField(intro, "opacity"));
        assertEquals(0f, home.getAlpha(), 0f);
        frameAt(intro, 2600);
        assertTrue(wave.sameAs(snapshot("Between")));
        assertEquals(0f, home.getAlpha(), 0f);
        frameAt(intro, 3000);
        assertEquals(0, (int) ReflectionHelpers.getField(intro, "opacity"));
        assertEquals(.5f, home.getAlpha(), .001f);
        assertFalse(mark.sameAs(snapshot("Fade")));
        frameAt(intro, 3400);
        assertEquals(1f, home.getAlpha(), 0f);
        frameAt(intro, 3500);
        assertFalse(intro.playing());
        assertEquals(View.GONE, intro.getVisibility());
        assertNull(ReflectionHelpers.getField(intro, "badge"));
        assertNull(ReflectionHelpers.getField(intro, "wave"));
    }

    private Intent homeIntent() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    private SonyIntro relaunch(Intent intent) {
        controller.pause().stop().destroy();
        controller =
                Robolectric.buildActivity(HomeActivity.class, intent).create().start().resume();
        activity = controller.get();
        screen = ReflectionHelpers.getField(activity, "screen");
        panel = ReflectionHelpers.getField(activity, "panel");
        return ReflectionHelpers.getField(activity, "intro");
    }

    @Test
    public void sonyBootOnlyOnceAndNeverOnHomeKey() {
        Settings.Global.putInt(activity.getContentResolver(), Settings.Global.BOOT_COUNT, 42);
        prefs().edit().putBoolean("intro", true).putInt("launcherBoot", 41).commit();
        SonyIntro intro = relaunch(homeIntent());
        assertTrue(intro.playing());
        assertEquals(42, prefs().getInt("launcherBoot", -1));
        controller.visible();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(4200, TimeUnit.MILLISECONDS);
        assertFalse(intro.playing());
        assertEquals(View.GONE, intro.getVisibility());
        assertFalse(relaunch(homeIntent()).playing());
        Settings.Global.putInt(activity.getContentResolver(), Settings.Global.BOOT_COUNT, 43);
        assertFalse(relaunch(homeIntent().putExtra(HomeActivity.FROM_HOME_KEY, true)).playing());
        Settings.Global.putInt(activity.getContentResolver(), Settings.Global.BOOT_COUNT, 44);
        assertFalse(relaunch(new Intent(Intent.ACTION_MAIN)).playing());
        assertFalse(relaunch(homeIntent()).playing());
        prefs().edit().remove("launcherBoot").commit();
        assertFalse(relaunch(homeIntent()).playing());
        assertTrue(prefs().getBoolean("intro", false));
    }

    @Test
    public void sonyHomeCancelsRunningAndPendingIntro() {
        SonyIntro intro = ReflectionHelpers.getField(activity, "intro");
        toggleIntro();
        assertTrue(intro.playing());
        controller.newIntent(homeIntent());
        assertFalse(intro.playing());
        assertEquals(1f, ((View) screen.getParent()).getAlpha(), 0f);
        press(22);
        assertNotEquals(screen.first(), screen.selected);
        intro.play();
        activity.remote("home");
        assertFalse(intro.playing());
        assertEquals(screen.first(), screen.selected);
        intro.play();
        frameAt(intro, 0);
        frameAt(intro, 3000);
        press(KeyEvent.KEYCODE_HOME);
        assertFalse(intro.playing());
        assertEquals(1f, ((View) screen.getParent()).getAlpha(), 0f);
        controller.pause();
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        shadowOf(android.os.Looper.getMainLooper()).idle();
        controller.newIntent(homeIntent());
        controller.resume();
        assertFalse(intro.playing());
        activity.remote("menu");
        assertTrue(panel.open());
        controller.newIntent(homeIntent());
        assertFalse(panel.open());
        assertFalse(intro.playing());
    }

    @Test
    public void sonyKeepsSelectedThemeAndDoesNotTriggerOnUnpairedScreenOn() throws Exception {
        openGallery();
        awaitScene();
        press(23);
        ThemeGallery.Scene chosen = screen.gallery.scene();
        assertNotNull(chosen.front);
        toggleIntro();
        SonyIntro intro = ReflectionHelpers.getField(activity, "intro");
        assertTrue(intro.playing());
        Bitmap wave = ReflectionHelpers.getField(intro, "wave");
        assertNotSame(chosen.base, wave);
        assertTrue(
                wave.sameAs(
                        BitmapFactory.decodeResource(activity.getResources(), R.drawable.aurora)));
        frameAt(intro, 0);
        frameAt(intro, 500);
        controller.newIntent(homeIntent());
        assertSame(chosen, screen.gallery.scene());
        assertEquals(4, prefs().getInt("theme", -1));
        assertNull(ReflectionHelpers.getField(intro, "wave"));
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(intro.playing());
    }

    @Test
    public void sonyWakeSkipAndPause() {
        SonyIntro intro = ReflectionHelpers.getField(activity, "intro");
        toggleIntro();
        press(23);
        assertFalse(intro.playing());
        assertNull(shadowOf(activity).getNextStartedActivity());
        controller.pause().resume();
        assertFalse(intro.playing());
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        shadowOf(android.os.Looper.getMainLooper()).idle();
        controller.pause();
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(intro.playing());
        controller.resume();
        assertTrue(intro.playing());
        activity.remote("ok");
        assertFalse(intro.playing());
        assertNull(shadowOf(activity).getNextStartedActivity());
        intro.play();
        controller.pause();
        assertFalse(intro.playing());
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        shadowOf(android.os.Looper.getMainLooper()).idleFor(5000, TimeUnit.MILLISECONDS);
        controller.resume();
        assertFalse(intro.playing());
        toggleIntro();
        assertFalse(activity.getSharedPreferences("aurora", 0).getBoolean("intro", true));
        assertFalse(intro.playing());
        assertTrue(panel.open());
    }

    @Test
    public void screenAndRemote() throws Exception {
        assertEquals(Catalog.YOUTUBE, screen.selected);
        assertEquals(9, screen.parts.size());
        screen.parts.get("network").hidden = false;
        screen.parts.get("network").apply(false, 2, 2);
        screen.temperature = "3°";
        screen.wifi = true;
        shadowOf(android.os.Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        capture("Android");
        press(22);
        assertEquals("hdmi", screen.selected);
        key(0, 23, 0);
        assertFalse(panel.open());
        key(0, 23, 1);
        assertTrue(panel.open());
        key(1, 23, 0);
        assertEquals("Быстрое меню", ReflectionHelpers.getField(panel, "title"));
        capture("Quick");
        press(20);
        press(23);
        assertEquals("Вид", ReflectionHelpers.getField(panel, "title"));
        press(23);
        assertTrue(screen.isEditing());
        assertFalse(panel.open());
        press(23);
        press(22);
        press(23);
        press(22);
        press(4);
        assertTrue(screen.isEditing());
        press(4);
        assertFalse(panel.open());
        assertFalse(screen.isEditing());
        assertEquals(8, screen.parts.get("clock").dx);
        assertEquals(105, screen.parts.get("clock").size);
        resetEditor();
        assertEquals(0, screen.parts.get("clock").dx);
        controller.newIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        assertEquals(Catalog.YOUTUBE, screen.selected);
        press(22);
        key(0, 23, 0);
        assertFalse(panel.open());
        key(1, 23, 0);
        assertTrue(panel.open());
        assertEquals("Выберите вход Xbox", ReflectionHelpers.getField(panel, "title"));
        shadowOf(android.os.Looper.getMainLooper()).idleFor(31, TimeUnit.SECONDS);
        assertFalse(panel.open());
    }

    @Test
    public void parsing() throws Exception {
        String titles =
                Feeds.titles(
                        "<div class='tgme_widget_message_text'>Первая"
                            + " новость<br>Продолжение</div><div class='tgme_widget_message_text"
                            + " js-message_text'><b>Вторая &amp; третья</b><br/>Ещё</div>");
        assertTrue(titles.startsWith("Байройт 24"));
        assertTrue(titles.indexOf("Вторая & третья") < titles.indexOf("Первая новость"));
        assertFalse(titles.contains("Продолжение"));
        assertFalse(titles.contains("<"));
        assertEquals(3, titles.split("•").length);
    }

    @Test
    public void appsAndMenu() {
        control(ControlBar.Action.APPS);
        assertEquals("Все приложения", ReflectionHelpers.getField(panel, "title"));
        press(4);
        control(ControlBar.Action.SETTINGS);
        assertEquals("Быстрое меню", ReflectionHelpers.getField(panel, "title"));
        press(23);
        press(23);
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        assertEquals(5, catalog.tiles().size());
    }

    private void enterEditor() {
        activity.remote("menu");
        press(20);
        press(23);
        press(23);
        assertTrue(screen.isEditing());
        assertFalse(panel.open());
        assertTrue(screen.getKeepScreenOn());
    }

    private void resetEditor() {
        activity.remote("menu");
        press(20);
        press(23);
        press(20);
        press(23);
        assertFalse(panel.open());
    }

    private void selectWidget(String id) {
        for (int i = 0; i < 8 && !screen.current().id.equals(id); i++) press(22);
        assertEquals(id, screen.current().id);
    }

    private SharedPreferences prefs() {
        return activity.getSharedPreferences("aurora", 0);
    }

    @Test
    public void hiddenControlsRemainRecoverable() {
        prefs().edit()
                .putString("lay_menu", "0,0,1.0,1.0,0")
                .putString("lay_tiles", "0,0,1.0,1.0,false")
                .putString("lay_clock", "bad,0,0,NaN,0")
                .commit();
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        screen.reload(catalog.tiles());
        assertFalse(screen.parts.get("clock").hidden);
        enterEditor();
        for (String id : new String[] {"tiles"}) {
            selectWidget(id);
            press(23);
            press(23);
            press(23);
            press(20);
            assertFalse(screen.current().hidden);
            assertTrue(
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
                            .contains("нельзя скрыть"));
            press(4);
        }
        press(4);
        assertEquals(Catalog.YOUTUBE, screen.selected);
        assertFalse(screen.isEditing());
        assertFalse(screen.getKeepScreenOn());
    }

    @Test
    public void editorPreservesMultipleGroupsAndLeavesVolumeToSystem() throws Exception {
        enterEditor();
        press(23);
        press(22);
        press(4);
        selectWidget("network");
        press(23);
        press(20);
        press(23);
        press(21);
        press(23);
        press(21);
        Widget net = screen.current();
        for (int code :
                new int[] {
                    KeyEvent.KEYCODE_VOLUME_UP,
                    KeyEvent.KEYCODE_VOLUME_DOWN,
                    KeyEvent.KEYCODE_VOLUME_MUTE
                }) press(code);
        assertSame(net, screen.current());
        assertEquals(90, net.alpha);
        assertEquals(95, net.size);
        assertEquals(8, net.dy);
        View usb = net.members[0], wifi = net.members[1];
        assertEquals(usb.getPivotX() + usb.getLeft(), wifi.getPivotX() + wifi.getLeft(), .01);
        capture("EditorNetwork");
        press(4);
        press(4);
        assertEquals("8,0,1.0,1.0,1", prefs().getString("lay_clock", ""));
        assertEquals("0,8,0.95,0.9,1", prefs().getString("lay_network", ""));
        controller.pause().resume();
        assertEquals(.9f, wifi.getAlpha(), .001);
        assertEquals(16f, wifi.getTranslationY(), .001);
        assertEquals(.95f, usb.getScaleX(), .001);
        assertEquals(16f, screen.parts.get("clock").members[0].getTranslationX(), .001);
    }

    @Test
    public void preferencesSurviveHomeAndRestart() {
        enterEditor();
        press(23);
        key(0, 22, 3);
        assertEquals(8, screen.current().dx);
        key(0, 22, 4);
        assertEquals(32, screen.current().dx);
        press(20);
        press(23);
        press(19);
        press(23);
        press(21);
        controller.pause().stop();
        assertEquals("32,8,1.05,0.9,1", prefs().getString("lay_clock", ""));
        controller.restart().start().resume();
        controller.recreate();
        Dashboard restarted = ReflectionHelpers.getField(controller.get(), "screen");
        assertEquals(32, restarted.parts.get("clock").dx);
        assertEquals(90, restarted.parts.get("clock").alpha);
        assertFalse(restarted.isEditing());
    }

    @Test
    public void editorSelectionAndGroupPivot() throws Exception {
        enterEditor();
        assertEquals("clock", screen.current().id);
        capture("Editor");
        press(21);
        assertEquals("tiles", screen.current().id);
        press(20);
        assertEquals("clock", screen.current().id);
        press(19);
        assertEquals("tiles", screen.current().id);
        press(22);
        press(23);
        press(22);
        press(19);
        press(23);
        for (int i = 0; i < 4; i++) press(22);
        capture("EditorSize");
        Widget w = screen.current();
        assertEquals(120, w.size);
        View clock = w.members[0], date = w.members[1];
        assertEquals(16, clock.getTranslationX(), 0f);
        assertEquals(-16, date.getTranslationY(), 0f);
        assertEquals(1.2f, date.getScaleX(), .001);
        assertEquals(1.2f, clock.getScaleY(), .001);
        assertEquals(clock.getLeft() + clock.getPivotX(), date.getLeft() + date.getPivotX(), .001);
        assertEquals(clock.getTop() + clock.getPivotY(), date.getTop() + date.getPivotY(), .001);
        assertEquals(488, w.bounds.centerX(), .01);
        assertEquals(186, w.bounds.centerY(), .01);
        press(23);
        press(21);
        press(21);
        press(21);
        assertEquals(70, w.alpha);
        capture("EditorAlpha");
        press(20);
        assertEquals(.18f, date.getAlpha(), .001);
        capture("EditorHidden");
        press(4);
        press(22);
        assertEquals("network", screen.current().id);
        assertEquals(.18f, date.getAlpha(), .001);
        press(4);
        assertEquals(0f, date.getAlpha(), 0f);
        assertEquals(View.VISIBLE, date.getVisibility());
        assertEquals(
                "Расположение сохранено",
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        assertEquals("8,-8,1.2,0.7,0", prefs().getString("lay_clock", ""));
        enterEditor();
        assertEquals(.18f, clock.getAlpha(), .001);
        press(23);
        press(23);
        press(23);
        press(19);
        press(23);
        assertEquals(.7f, clock.getAlpha(), .001);
        press(4);
        assertFalse(screen.isEditing());
        resetEditor();
        for (String key : prefs().getAll().keySet())
            assertFalse(key.startsWith("lay_") || key.startsWith("layout."));
        assertEquals(1, clock.getAlpha(), 0);
        assertEquals(0, clock.getTranslationX(), 0);
    }

    @Test
    public void editorSkipsUnavailableAndShowsTrack() throws Exception {
        enterEditor();
        press(22);
        assertEquals("network", screen.current().id);
        press(22);
        assertEquals("label", screen.current().id);
        screen.newsEnabled(true);
        screen.playing("Nils Frahm – Says");
        press(21);
        assertEquals("playing", screen.current().id);
        capture("EditorMusic");
        screen.playing("");
        assertEquals("label", screen.current().id);
        press(21);
        assertEquals("news", screen.current().id);
        screen.newsEnabled(false);
        assertEquals("label", screen.current().id);
        capture("EditorLabel");
        press(22);
        assertEquals("forecast", screen.current().id);
        press(22);
        assertEquals("countdown", screen.current().id);
        press(22);
        assertEquals("notes", screen.current().id);
        press(22);
        assertEquals("tiles", screen.current().id);
        press(23);
        press(23);
        for (int i = 0; i < 24; i++) press(22);
        assertEquals(200, screen.current().size);
        capture("EditorTiles");
        press(4);
        press(4);
        press(22);
        press(22);
        press(22);
        press(22);
        press(22);
        capture("LargeTiles");
        assertEquals(Catalog.LEARN, screen.selected);
        Widget row = screen.parts.get("tiles"), title = screen.parts.get("label");
        assertTrue(title.bounds.top > row.bounds.bottom);
        assertTrue(title.bounds.centerX() > 820 && title.bounds.right <= 960);
    }

    @Test
    public void limitsAndAnimationRestore() throws Exception {
        enterEditor();
        Widget w = screen.current();
        press(23);
        for (int i = 0; i < 45; i++) {
            key(0, 21, 6);
            key(0, 20, 6);
        }
        assertTrue(w.bounds.left >= 0 && w.bounds.bottom <= 540);
        press(23);
        for (int i = 0; i < 30; i++) press(22);
        assertEquals(200, w.size);
        assertTrue(w.bounds.left >= 0 && w.bounds.bottom <= 540);
        for (int i = 0; i < 40; i++) press(20);
        assertEquals(50, w.size);
        press(23);
        for (int i = 0; i < 20; i++) press(21);
        assertEquals(10, w.alpha);
        for (int i = 0; i < 20; i++) press(22);
        assertEquals(100, w.alpha);
        press(21);
        prefs().edit().putBoolean("intro", true).commit();
        SonyIntro intro = ReflectionHelpers.getField(activity, "intro");
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));
        activity.sendBroadcast(new Intent(Intent.ACTION_SCREEN_ON));
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(intro.playing());
        press(4);
        press(4);
        intro.play();
        frameAt(intro, 0);
        frameAt(intro, 3000);
        frameAt(intro, 3500);
        assertEquals(.9f, w.members[0].getAlpha(), .001);
        assertEquals(.5f, w.members[0].getScaleX(), .001);
        assertEquals(w.dx * 2, w.members[0].getTranslationX(), .1);
    }

    private void openGallery() {
        activity.remote("menu");
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertEquals("Темы и фон", ReflectionHelpers.getField(panel, "title"));
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue(screen.gallery.open());
        assertFalse(panel.open());
    }

    private void awaitScene() throws Exception {
        java.util.concurrent.ExecutorService worker =
                ReflectionHelpers.getField(screen.gallery, "worker");
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    @Test
    public void themesPreviewApplyAndRestore() throws Exception {
        screen.wifi = true;
        screen.temperature = "3°";
        screen.parts.get("network").hidden = false;
        screen.parts.get("network").apply(false, 2, 2);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        assertEquals(0, screen.gallery.scene().id);
        assertFalse(prefs().getBoolean("live", false));
        Set<Integer> accents = new HashSet<>();
        for (int i = 4; i < 10; i++) {
            openGallery();
            if (i != 4) press(22);
            awaitScene();
            ThemeGallery.Scene scene = screen.gallery.scene();
            assertEquals(i, scene.id);
            assertEquals(i == 4 ? 0 : i - 1, prefs().getInt("theme", 0));
            assertEquals(1920, scene.base.getWidth());
            assertEquals(1080, scene.base.getHeight());
            assertEquals(1920, scene.front.getWidth());
            assertEquals(1080, scene.front.getHeight());
            assertTrue(scene.front.hasAlpha());
            assertTrue(scene.base.getByteCount() + scene.front.getByteCount() <= 16 * 1024 * 1024);
            assertTrue(accents.add(scene.accent));
            if (i == 4) capture("Gallery");
            press(23);
            assertFalse(screen.gallery.open());
            assertEquals(i, prefs().getInt("theme", 0));
            assertEquals(Catalog.YOUTUBE, screen.selected);
            capture("Theme" + i);
        }
        enterEditor();
        ScreenEditor editor = ReflectionHelpers.getField(screen, "editor");
        assertEquals(ThemeGallery.accent(9), (int) ReflectionHelpers.getField(editor, "accent"));
        press(4);
        controller.recreate();
        Dashboard restarted = ReflectionHelpers.getField(controller.get(), "screen");
        assertEquals(9, restarted.gallery.scene().id);
        assertNotNull(restarted.gallery.scene().front);
        assertFalse(restarted.gallery.open());
    }

    @Test
    public void liveThemesDrawClocksAndBurst() throws Exception {
        String[] names = {"Space", "Forest", "Water", "Granite", "Glass", "Metal", "Music", "Kids"};
        openGallery();
        for (int i = ThemeGallery.FIRST_SCENE; i < ThemeGallery.FIRST_LIVE; i++) {
            press(22);
            awaitScene();
        }
        for (int k = 0; k < names.length; k++) {
            assertEquals(ThemeGallery.FIRST_LIVE + k, screen.gallery.scene().id);
            assertNotNull(ThemeGallery.live(screen.gallery.scene().id));
            capture("Live" + names[k]);
            if (k < names.length - 1) {
                press(22);
                awaitScene();
            }
        }
        press(23);
        assertEquals(ThemeGallery.FIRST_LIVE + 7, prefs().getInt("theme", -1));
        press(22);
        LiveScene live = ReflectionHelpers.getField(screen, "liveScene");
        assertNotNull(live);
        assertTrue(live.bursting());
        capture("LiveKidsBurst");
        shadowOf(android.os.Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS);
        prefs().edit().putBoolean("themeFxOff", true).commit();
        screen.refreshFx();
        capture("LiveKidsStill");
    }

    @Test
    public void newYearAndNewBackgroundsOpen() throws Exception {
        openGallery();
        for (int i = 0; i < 5; i++) {
            press(21);
            awaitScene();
        }
        assertEquals("newyear", ThemeGallery.live(screen.gallery.scene().id));
        capture("NewYear");
        press(21);
        awaitScene();
        assertEquals(52, screen.gallery.scene().id);
        capture("Corridor");
        for (int i = 0; i < 4; i++) {
            press(21);
            awaitScene();
        }
        assertEquals(48, screen.gallery.scene().id);
        capture("Spiral");
        for (int i = 0; i < 13; i++) {
            press(21);
            awaitScene();
        }
        assertNotNull(screen.gallery.scene().front);
        capture("FrameGraphite");
        press(23);
        assertEquals(35, prefs().getInt("theme", -1));
        capture("FrameGraphiteHome");
    }

    @Test
    public void plannerWidgetsShowNotesCountdownAndForecast() throws Exception {
        java.util.Calendar now = java.util.Calendar.getInstance();
        now.set(2026, java.util.Calendar.DECEMBER, 23, 10, 0, 0);
        String[] ny = Planner.countdown(Planner.events(Planner.DEFAULT_EVENTS), now);
        assertEquals("Новый год", ny[0]);
        assertEquals("через 8 дн 14 ч", ny[1]);
        now.set(2027, java.util.Calendar.JANUARY, 1, 15, 0, 0);
        assertEquals("Сегодня!", Planner.countdown(Planner.events(Planner.DEFAULT_EVENTS), now)[1]);
        assertNull(Planner.accept("{bad"));
        now.set(2026, java.util.Calendar.DECEMBER, 23, 10, 0, 0);
        java.util.List<String[]> list = Planner.upcoming(Planner.events(
                "[{\"name\":\"Мама\",\"date\":\"05-11\"},{\"name\":\"НГ\",\"date\":\"01-01\"},{\"name\":\"Папа\",\"date\":\"04-29\"}]"), now, 10);
        assertEquals(3, list.size());
        assertEquals("НГ", list.get(0)[0]);
        assertEquals("Папа", list.get(1)[0]);
        assertEquals("127 дн", list.get(1)[2]);
        String[] clean = Planner.accept("{\"notes\":[{\"text\":\"  Купить молоко \",\"at\":0},{\"text\":\"\"}],"
                + "\"events\":[{\"name\":\"ДР Николь\",\"date\":\"05-14\"},{\"name\":\"x\",\"date\":\"bad\"}]}");
        assertEquals(1, Planner.notes(clean[0]).size());
        assertEquals("Купить молоко", Planner.notes(clean[0]).get(0).text);
        assertEquals(1, Planner.events(clean[1]).size());

        assertFalse(screen.widgetOn("forecast"));
        assertFalse(screen.widgetOn("notes"));
        long soon = System.currentTimeMillis() + 3600_000L;
        prefs().edit()
                .putString("notes", "[{\"text\":\"Тренировка\",\"at\":" + soon + "},{\"text\":\"Купить молоко и хлеб\",\"at\":0}]")
                .putString("events", "[{\"name\":\"День рождения Мамы\",\"date\":\"05-11\"},{\"name\":\"Новый год\",\"date\":\"01-01\"},"
                        + "{\"name\":\"День рождения Папы\",\"date\":\"04-29\"},{\"name\":\"Отпуск\",\"date\":\"2027-07-15\"}]")
                .commit();
        screen.planner();
        screen.dayIcons = new int[] {R.drawable.sun, R.drawable.snow, R.drawable.rain};
        screen.dayRange = new String[] {"3° / -2°", "1° / -4°", "5° / 0°"};
        assertTrue(screen.toggleWidget("forecast"));
        assertTrue(screen.toggleWidget("notes"));
        assertTrue(screen.toggleWidget("countdown"));
        capture("PlannerWidgets");
        controller.pause().resume();
        Dashboard again = ReflectionHelpers.getField(activity, "screen");
        assertTrue(again.widgetOn("notes"));
        assertTrue(again.parts.get("countdown").available());
    }

    /** Докрутить плавную прокрутку: в тесте кадры идут только при отрисовке. */
    private void settle(ThemeGrid grid) {
        Canvas c = new Canvas(Bitmap.createBitmap(1920, 1080, Bitmap.Config.RGB_565));
        for (int i = 0; i < 40; i++) grid.draw(c);
    }

    private ThemeGrid openGrid() throws Exception {
        activity.remote("menu");
        press(20);
        press(20);
        press(23);
        press(23);
        ThemeGrid grid = ReflectionHelpers.getField(activity, "grid");
        assertTrue(grid.open());
        java.util.concurrent.ExecutorService worker = ReflectionHelpers.getField(grid, "worker");
        worker.submit(() -> {}).get(60, TimeUnit.SECONDS);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS);
        return grid;
    }

    @Test
    public void themeGridShowsEveryThemeAndApplies() throws Exception {
        Set<Integer> ids = new HashSet<>();
        int total = 0;
        for (ThemeGallery.Section section : ThemeGallery.sections())
            for (int id : section.ids) {
                ids.add(id);
                total++;
            }
        assertEquals(ThemeGallery.count(), total);
        assertEquals(ThemeGallery.count(), ids.size());

        ThemeGrid grid = openGrid();
        android.util.SparseArray<Bitmap> thumbs = ReflectionHelpers.getField(grid, "thumbs");
        assertEquals(ThemeGallery.count(), thumbs.size());
        assertEquals(0, grid.selected());
        capture("GridClassic");
        for (int i = 0; i < 40; i++) press(19);
        assertEquals("newyear", ThemeGallery.live(grid.selected()));
        settle(grid);
        capture("GridTop");
        press(20);
        assertEquals(ThemeGallery.FIRST_LIVE, grid.selected());
        press(22);
        press(20);
        assertEquals(ThemeGallery.FIRST_LIVE + 6, grid.selected());
        for (int i = 0; i < 4; i++) press(20);
        settle(grid);
        capture("GridStrict");
        press(4);
        assertFalse(grid.open());
        assertTrue(panel.open());
        press(4);
        press(4);
        assertEquals(0, screen.gallery.scene().id);

        grid = openGrid();
        for (int i = 0; i < 40; i++) press(19);
        press(23);
        awaitScene();
        assertFalse(grid.open());
        assertFalse(screen.gallery.open());
        assertEquals(ThemeGallery.count() - 1, prefs().getInt("theme", -1));
        assertEquals(ThemeGallery.count() - 1, screen.gallery.scene().id);
    }

    @Test
    public void nightModeDimsAndStopsMotion() throws Exception {
        assertTrue(Dashboard.isNight(23, 22, 7));
        assertTrue(Dashboard.isNight(3, 22, 7));
        assertFalse(Dashboard.isNight(7, 22, 7));
        assertTrue(Dashboard.isNight(14, 13, 15));
        assertFalse(Dashboard.isNight(5, 6, 6));
        assertFalse(screen.night());
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        prefs().edit()
                .putInt("theme", ThemeGallery.count() - 1)
                .putString("themeName", "Новый год")
                .putBoolean("night", true)
                .putInt("nightFrom", hour)
                .putInt("nightTo", (hour + 2) % 24)
                .commit();
        activity.recreate();
        shadowOf(android.os.Looper.getMainLooper()).idle();
        Dashboard now = new Dashboard(activity, prefs());
        assertTrue(now.night());
        assertFalse((boolean) ReflectionHelpers.getField(now, "liveMoving"));
        LiveScene live = ReflectionHelpers.getField(now, "liveScene");
        assertTrue(live.still);
        prefs().edit().putBoolean("night", false).commit();
        now.updateNight();
        assertFalse(now.night());
        assertTrue((boolean) ReflectionHelpers.getField(now, "liveMoving"));
        assertFalse(live.still);
        now.gallery.destroy();
    }

    @Test
    public void nightScreenStaysReadable() throws Exception {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        prefs().edit().putBoolean("night", true).putInt("nightFrom", hour).putInt("nightTo", (hour + 2) % 24).commit();
        screen.updateNight();
        assertTrue(screen.night());
        capture("NightHome");
        ReflectionHelpers.callInstanceMethod(activity, "nightMenu");
        capture("NightMenu");
        press(20);
        press(23);
        assertEquals((hour + 1) % 24, prefs().getInt("nightFrom", -1));
        assertFalse(screen.night());
        prefs().edit().putBoolean("remote", true).putBoolean("reminders", true).commit();
        ReflectionHelpers.callInstanceMethod(activity, "phone");
        capture("PhoneMenu");
    }

    @Test
    public void remindersFireOnceAndOldNotesAreForgotten() throws Exception {
        long now = 1_798_000_000_000L, hour = 3600_000L;
        Planner.Note soon = new Planner.Note("s", "Скоро", now + hour);
        Planner.Note late = new Planner.Note("l", "Недавно", now - hour);
        Planner.Note old = new Planner.Note("o", "Вчера", now - 25 * hour);
        Planner.Note plain = new Planner.Note("p", "Без времени", 0);
        List<Planner.Note> all = Arrays.asList(soon, late, old, plain);
        Set<String> shown = new HashSet<>();
        assertEquals(Collections.singletonList(late), Planner.due(all, 0, now, shown));
        shown.add(late.mark());
        assertTrue(Planner.due(all, 0, now, shown).isEmpty());
        assertEquals(Collections.singletonList(soon), Planner.due(all, hour, now, shown));
        assertEquals(soon.at, Planner.nextDue(all, 0, now));
        assertEquals(0, Planner.nextDue(Arrays.asList(late, plain), 0, now));
        assertEquals(Arrays.asList(soon, late, plain), Planner.fresh(all, now));
        StringBuilder many = new StringBuilder("{\"notes\":[");
        for (int i = 0; i < 201; i++) many.append(i == 0 ? "" : ",").append("{\"text\":\"n").append(i).append("\"}");
        assertNull(Planner.accept(many + "]}"));

        ShadowSettings.setCanDrawOverlays(true);
        long real = System.currentTimeMillis();
        prefs().edit().putString("notes", "[{\"id\":\"t\",\"text\":\"Тренировка\",\"at\":" + (real - 1000) + "}]").commit();
        Reminders reminders = new Reminders(activity, prefs(), new android.os.Handler(android.os.Looper.getMainLooper()));
        reminders.start();
        android.widget.LinearLayout card = ReflectionHelpers.getField(reminders, "card");
        assertNotNull(card);
        assertTrue(((android.widget.TextView) card.getChildAt(1)).getText().toString().endsWith("Тренировка"));
        shadowOf(android.os.Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        card.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY), 0);
        card.layout(0, 0, 720, card.getMeasuredHeight());
        Bitmap image = Bitmap.createBitmap(720, card.getHeight(), Bitmap.Config.ARGB_8888);
        card.draw(new Canvas(image));
        writeImage(image, "ReminderCard");
        shadowOf(android.os.Looper.getMainLooper()).idleFor(25, TimeUnit.SECONDS);
        assertNull(ReflectionHelpers.getField(reminders, "card"));
        reminders.check();
        assertNull(ReflectionHelpers.getField(reminders, "card"));
        reminders.stop();
    }

    private static long time(int year, int month, int day, int hour, int minute) {
        Calendar c = new GregorianCalendar(year, month - 1, day, hour, minute, 0);
        return c.getTimeInMillis();
    }

    @Test
    public void repeatingNotesFindNextDay() {
        // 22 декабря 2026 — вторник
        long start = time(2026, 12, 22, 19, 0);
        Planner.Note trash = new Planner.Note("t", "Мусор", start, "w25");
        assertEquals(start, Planner.occurrence(trash, start - 5));
        assertEquals(time(2026, 12, 25, 19, 0), Planner.occurrence(trash, start + 1));
        assertEquals(time(2026, 12, 29, 19, 0), Planner.occurrence(trash, time(2026, 12, 25, 19, 1)));
        Planner.Note daily = new Planner.Note("d", "Зарядка", start, "d");
        // переход на летнее время не сдвигает часы
        assertEquals(time(2027, 3, 28, 19, 0), Planner.occurrence(daily, time(2027, 3, 27, 20, 0)));
        Planner.Note rent = new Planner.Note("m", "Счёт", time(2027, 1, 31, 9, 0), "m");
        assertEquals(time(2027, 2, 28, 9, 0), Planner.occurrence(rent, time(2027, 2, 1, 0, 0)));
        assertEquals(time(2027, 3, 31, 9, 0), Planner.occurrence(rent, time(2027, 3, 1, 0, 0)));
        assertEquals("", new Planner.Note("x", "x", 0, "d").rep);
        assertEquals("", new Planner.Note("x", "x", start, "w9").rep);

        List<Planner.Note> all = Collections.singletonList(trash);
        long friday = time(2026, 12, 25, 19, 0);
        List<Planner.Note> due = Planner.due(all, 0, friday + 60_000, new HashSet<>());
        assertEquals(1, due.size());
        assertEquals(friday, due.get(0).at);
        assertTrue(Planner.due(all, 0, friday + 60_000, Collections.singleton(due.get(0).mark())).isEmpty());
        assertEquals(friday, Planner.nextDue(all, 0, start + 1));
        assertTrue(Planner.recent(due.get(0).mark(), friday + 60_000));
        assertFalse(Planner.recent(due.get(0).mark(), friday + 86_400_000L));
        assertEquals(1, Planner.fresh(all, time(2027, 6, 1, 0, 0)).size());
        assertTrue(Planner.board(all, time(2026, 12, 23, 12, 0)).isEmpty());
        assertEquals("завтра 19:00", Planner.board(all, time(2026, 12, 24, 20, 0)).get(0)[0]);
        String[] kept = Planner.accept("{\"notes\":[{\"id\":\"t\",\"text\":\"Мусор\",\"at\":" + start + ",\"rep\":\"w25\"}]}");
        assertEquals("w25", Planner.notes(kept[0]).get(0).rep);
    }

    @Test
    public void newYearComesAndGoesByCalendar() {
        Calendar december = new GregorianCalendar(2026, Calendar.DECEMBER, 1);
        Calendar january = new GregorianCalendar(2027, Calendar.JANUARY, 7);
        Calendar after = new GregorianCalendar(2027, Calendar.JANUARY, 8);
        Calendar next = new GregorianCalendar(2027, Calendar.DECEMBER, 5);
        SharedPreferences p = prefs();
        p.edit().putInt("theme", 17).commit();
        assertEquals(17, ThemeGallery.effective(p, december));
        p.edit().putBoolean("season", true).commit();
        assertEquals(ThemeGallery.newYear(), ThemeGallery.effective(p, december));
        assertEquals(ThemeGallery.newYear(), ThemeGallery.effective(p, january));
        assertEquals(17, ThemeGallery.effective(p, after));
        ThemeGallery.save(p, ThemeGallery.newYear(), december);
        assertEquals(17, p.getInt("theme", 0));
        ThemeGallery.save(p, 21, december);
        assertEquals(21, ThemeGallery.effective(p, december));
        assertEquals(21, ThemeGallery.effective(p, january));
        assertEquals(ThemeGallery.newYear(), ThemeGallery.effective(p, next));

        Set<String> names = new HashSet<>();
        for (int i = 0; i < ThemeGallery.count(); i++) assertTrue(ThemeGallery.name(i), names.add(ThemeGallery.name(i)));
        // тему убрали из списка, номера съехали: находим по имени
        p.edit().putInt("theme", 40).putString("themeName", ThemeGallery.name(37)).commit();
        assertEquals(37, ThemeGallery.saved(p));
        p.edit().putInt("theme", 999).commit();
        assertEquals(37, ThemeGallery.saved(p));
    }

    @Test
    public void weatherSurvivesOffline() throws Exception {
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd").format(new Date());
        long now = System.currentTimeMillis();
        String json = "{\"current\":{\"temperature_2m\":-3.4,\"weather_code\":71},\"daily\":{\"time\":[\"2020-01-01\",\"" + today
                + "\",\"2099-01-01\"],\"weather_code\":[0,71,3],\"temperature_2m_max\":[9,1,2],\"temperature_2m_min\":[8,-5,0]}}";
        prefs().edit().putString("weatherCache", json).putLong("weatherTime", now - 2 * 3600_000L).commit();
        Feeds feeds = new Feeds(screen, prefs());
        assertEquals("-3°", screen.temperature);
        assertEquals(R.drawable.snow, screen.weatherIcon);
        assertEquals(2, screen.dayIcons.length);
        assertEquals("1° / -5°", screen.dayRange[0]);
        assertFalse(screen.weatherTime.isEmpty());
        screen.parts.get("network").hidden = false;
        screen.parts.get("network").apply(false, 2, 2);
        capture("WeatherOffline");
        assertFalse(feeds.cached(now + 13 * 3600_000L));
        feeds.destroy();
    }

    @Test
    public void artShowsPhotosWithFade() throws Exception {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
        Bitmap tall = Bitmap.createBitmap(60, 90, Bitmap.Config.ARGB_8888);
        tall.eraseColor(Color.rgb(200, 90, 40));
        Bitmap framed = Media.frame(tall, 0);
        assertEquals(1920, framed.getWidth());
        assertEquals(Color.rgb(200, 90, 40), framed.getPixel(960, 540));
        assertNotEquals(Color.rgb(200, 90, 40), framed.getPixel(100, 540));
        // повёрнутый телефон: тот же снимок становится широким и заполняет экран
        assertEquals(Color.rgb(200, 90, 40), Media.frame(tall, 90).getPixel(100, 540));
        screen.art(true);
        screen.slide(framed);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(1500, TimeUnit.MILLISECONDS);
        capture("ArtPhoto");
        screen.slide(null);
        screen.art(false);
        assertNull(ReflectionHelpers.getField(screen, "slide"));
    }

    @Test
    public void updaterReadsBuildStatus() {
        String sha = "e388b05c7185b230b8e23b6987a36f111360fd1b";
        assertEquals(23, Updater.parse("success · 23 · " + sha + "\n"));
        assertEquals(0, Updater.parse("failure · 24 · " + sha));
        assertEquals(-1, Updater.parse("<html>"));
        ReflectionHelpers.callInstanceMethod(activity, "offer",
                ReflectionHelpers.ClassParameter.from(int.class, 9999999));
        capture2("UpdateMenu");
        press(4);
        capture2("ExtrasMenu");
    }

    private void capture2(String name) {
        try {
            capture(name);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void settingsCopyRestoresAfterReinstall() throws Exception {
        prefs().edit().clear()
                .putInt("theme", 17).putBoolean("night", true).putString("favorites", "a,b")
                .putString("appKey", "11112222").putString("notes", "[]").commit();
        String copy = Backup.save(prefs());
        assertFalse(copy.contains("11112222"));
        prefs().edit().clear().putString("appKey", "33334444").putInt("theme", 0).putBoolean("extra", true).commit();
        assertTrue(Backup.load(prefs(), copy));
        assertEquals(17, prefs().getInt("theme", 0));
        assertTrue(prefs().getBoolean("night", false));
        assertEquals("a,b", prefs().getString("favorites", ""));
        assertEquals("33334444", prefs().getString("appKey", ""));
        assertFalse(prefs().contains("extra"));
        assertFalse(Backup.load(prefs(), "{\"aurora\":1,\"values\":{\"theme\":\"text\"}}"));
        assertFalse(Backup.load(prefs(), "мусор"));
        assertEquals(17, prefs().getInt("theme", 0));
    }

    @Test
    public void themesCancelKeepsPhotoAndRapidSelectionCommitsOnlyLast() throws Exception {
        Bitmap image = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.BLUE);
        screen.photo = image;
        prefs().edit()
                .putString("wall", "content://test/photo")
                .putString("lay_clock", "16,8,1.2,0.8,1")
                .commit();
        openGallery();
        awaitScene();
        assertEquals(4, screen.gallery.scene().id);
        assertEquals("content://test/photo", prefs().getString("wall", ""));
        press(22);
        press(4);
        awaitScene();
        assertEquals(0, screen.gallery.scene().id);
        assertFalse(screen.gallery.open());
        assertTrue(panel.open());
        assertSame(image, screen.photo);
        assertEquals("content://test/photo", prefs().getString("wall", ""));
        press(20);
        press(23);
        for (int i = 0; i < 15; i++) activity.remote("right");
        activity.remote("ok");
        awaitScene();
        assertFalse(screen.gallery.open());
        assertEquals(19, prefs().getInt("theme", -1));
        assertEquals("", prefs().getString("wall", ""));
        assertNull(screen.photo);
        assertEquals("16,8,1.2,0.8,1", prefs().getString("lay_clock", ""));
        openGallery();
        for (int id = 20; id < 24; id++) {
            press(22);
            awaitScene();
            assertEquals(id, screen.gallery.scene().id);
            assertNull(screen.gallery.scene().front);
        }
        press(23);
        assertEquals(23, prefs().getInt("theme", -1));
    }

    @Test
    public void themesPauseHomeAndTimeoutCancelPendingPreview() throws Exception {
        openGallery();
        press(22);
        controller.pause();
        awaitScene();
        assertFalse(screen.gallery.open());
        controller.resume();
        openGallery();
        press(22);
        controller.newIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));
        awaitScene();
        assertFalse(screen.gallery.open());
        openGallery();
        awaitScene();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(31, TimeUnit.SECONDS);
        assertFalse(screen.gallery.open());
        assertEquals(0, screen.gallery.scene().id);
        assertFalse(prefs().contains("theme"));
    }

    @Test
    public void themesKeepExistingVideoUntilConfirmed() throws Exception {
        prefs().edit().putString("wall", "content://test/video").putBoolean("movie", true).commit();
        screen.video = true;
        openGallery();
        assertFalse(screen.gallery.previewing());
        awaitScene();
        assertTrue(screen.gallery.previewing());
        assertTrue(screen.video);
        press(4);
        assertFalse(screen.gallery.previewing());
        assertTrue(screen.video);
        assertEquals("content://test/video", prefs().getString("wall", ""));
        assertTrue(prefs().getBoolean("movie", false));
        press(23);
        press(23);
        awaitScene();
        assertFalse(screen.video);
        assertEquals("", prefs().getString("wall", ""));
        assertFalse(prefs().getBoolean("movie", true));
    }

    @Test
    public void themesMotionIsOptInAndLeavesTilesInPlace() throws Exception {
        // A continuous animation never empties Robolectric's instant-vsync queue.
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
        openGallery();
        press(22);
        press(23);
        awaitScene();
        shadowOf(android.os.Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        Bitmap a = snapshot("Still");
        shadowOf(android.os.Looper.getMainLooper()).idleFor(750, TimeUnit.MILLISECONDS);
        Bitmap b = snapshot("Still");
        assertEquals(a.getPixel(320, 352), b.getPixel(320, 352));
        Widget row = screen.parts.get("tiles");
        RectF original = new RectF(row.bounds);
        activity.remote("menu");
        press(20);
        press(20);
        press(23);
        press(20);
        press(20);
        press(23);
        assertTrue(prefs().getBoolean("live", false));
        press(4);
        press(4);
        Bitmap c = snapshot("Motion");
        press(22);
        press(22);
        press(22);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(750, TimeUnit.MILLISECONDS);
        Bitmap d = snapshot("MotionEnd");
        assertFalse(
                Bitmap.createBitmap(c, 120, 245, 300, 225)
                        .sameAs(Bitmap.createBitmap(d, 120, 245, 300, 225)));
        assertEquals(original, row.bounds);
    }

    @Test
    public void focusedTileFitsItsOwnLayer() throws Exception {
        Widget row = screen.parts.get("tiles");
        View strip = row.members[0];
        shadowOf(android.os.Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        for (int i = 0; i < 6; i++) {
            if (i > 0) press(KeyEvent.KEYCODE_DPAD_RIGHT);
            for (long ms : new long[] {112, 500}) {
                ReflectionHelpers.setField(
                        screen, "focusTime", android.os.SystemClock.uptimeMillis() - ms);
                // A TV can composite this View into a layer no larger than its measured bounds.
                Bitmap layer = renderLayer(strip);
                if (i == 0 && ms == 112) writeImage(layer, "FocusLayer");
                int center = (180 + i * 104 + 40) * 2 - strip.getLeft();
                Rect focus = focusedPixels(layer, center);
                String at = "tile " + i + " at " + ms + " ms: " + focus;
                assertTrue(at, focus.top > 0 && focus.bottom < layer.getHeight());
                assertTrue(at, focus.left > 0 && focus.right < layer.getWidth());
                assertTrue(at, focus.width() >= 172 && focus.height() >= 172);
                assertEquals(at, focus.width(), focus.height(), 1);
                assertEquals(at, center, focus.exactCenterX(), 1);
            }
            if (i == 1) capture("Focus");
        }
    }

    private Bitmap renderLayer(View strip) {
        Bitmap layer =
                Bitmap.createBitmap(strip.getWidth(), strip.getHeight(), Bitmap.Config.ARGB_8888);
        strip.draw(new Canvas(layer));
        return layer;
    }

    @Test
    public void focusedTileFitsAtScreenEdgesAfterEditorZoom() throws Exception {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        Widget row = screen.parts.get("tiles");
        View strip = row.members[0];
        for (int count : new int[] {1, 6}) {
            List<Catalog.Item> page = catalog.tiles().subList(0, count);
            for (float scale : new float[] {.5f, 1f, 1.55f, 1.6f, 2f}) {
                for (int direction : new int[] {-1, 1}) {
                    int offset = direction * 999;
                    prefs().edit()
                            .putString("lay_tiles", offset + "," + offset + "," + scale + ",0.6,1")
                            .commit();
                    screen.reload(page);
                    screen.select("apps");
                    screen.select(page.get(direction < 0 ? 0 : count - 1).id);
                    int exact = View.MeasureSpec.EXACTLY;
                    screen.measure(
                            View.MeasureSpec.makeMeasureSpec(1920, exact),
                            View.MeasureSpec.makeMeasureSpec(1080, exact));
                    screen.layout(0, 0, 1920, 1080);
                    ReflectionHelpers.setField(
                            screen, "focusTime", android.os.SystemClock.uptimeMillis() - 112L);
                    assertEquals(.6f, strip.getAlpha(), .001);
                    assertEquals(80 * scale, row.bounds.height(), .1);
                    float visible = Math.min(row.bounds.width(), 938);
                    int center = Math.round(strip.getPivotX() + direction * (visible / scale - 80));
                    Rect pixels = focusedPixels(renderLayer(strip), center);
                    assertTrue(pixels.width() >= 174 && pixels.height() >= 174);
                    RectF onScreen = new RectF(pixels);
                    strip.getMatrix().mapRect(onScreen);
                    onScreen.offset(strip.getLeft(), strip.getTop());
                    assertTrue(
                            onScreen.toString(),
                            onScreen.left > 0
                                    && onScreen.right < 1920
                                    && onScreen.top > 0
                                    && onScreen.bottom < 1080);
                    if (scale == 2 && count == 6)
                        capture(direction < 0 ? "FocusLeft" : "FocusRight");
                }
            }
        }
    }

    private Rect focusedPixels(Bitmap image, int center) {
        Rect bounds = new Rect();
        int[] line = new int[image.getWidth()];
        for (int y = 0; y < image.getHeight(); y++) {
            image.getPixels(line, 0, line.length, 0, y, line.length, 1);
            for (int x = Math.max(0, center - 100); x < Math.min(line.length, center + 100); x++) {
                int pixel = line[x];
                if (Color.alpha(pixel) > 160 && Color.red(pixel) >= 180)
                    bounds.union(x, y, x + 1, y + 1);
            }
        }
        return bounds;
    }

    @Test
    public void centeredPagesAndControls() throws Exception {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        List<Catalog.Item> favorites = catalog.tiles();
        for (int count = 1; count <= 6; count++) {
            screen.reload(favorites.subList(0, count));
            snapshot("Page");
            Widget row = screen.parts.get("tiles");
            assertEquals(480, row.bounds.centerX(), .1);
            assertEquals((count - 1) * 104 + 80, row.bounds.width(), .1);
        }
        favorites.add(
                new Catalog.Item(
                        "new.app", "Дополнительное приложение", R.drawable.apps, 0x5577aa));
        screen.reload(favorites);
        for (int n = 0; n < 6; n++) press(22);
        snapshot("LastPage");
        assertEquals(80, screen.parts.get("tiles").bounds.width(), .1);
        assertEquals("new.app", screen.selected);
        press(19);
        assertEquals("new.app", screen.selected);
        press(21);
        assertEquals(Catalog.LEARN, screen.selected);
    }

    @Test
    public void previousLayoutAndHiddenTiles() {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        catalog.prefs
                .edit()
                .putInt("layout.clock.size", 85)
                .putInt("layout.clock.alpha", 75)
                .putInt("layout.clock.x", -80)
                .putBoolean("layout.usb.hidden", true)
                .commit();
        screen.reload(catalog.tiles());
        Widget clock = screen.parts.get("clock");
        assertEquals(85, clock.size);
        assertEquals(75, clock.alpha);
        assertEquals(-80, clock.dx);
        press(22);
        press(22);
        assertEquals(Catalog.SEND, screen.selected);
        Widget.reset(catalog.prefs);
        screen.reload(catalog.tiles());
        assertEquals(100, clock.size);
        assertEquals(0, clock.dx);
    }

    @Test
    public void defaultsAndInput() {
        for (String flag : new String[] {"news", "auto", "remote", "sounds", "intro", "live"})
            assertFalse(activity.getSharedPreferences("aurora", 0).getBoolean(flag, false));
        key(0, 23, 0);
        KeyEvent cancel = new KeyEvent(1, 2, 1, 23, 0, 0, 0, 0, KeyEvent.FLAG_CANCELED);
        activity.dispatchKeyEvent(cancel);
        assertFalse(panel.open());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test
    public void appsAndSettingsLiveInControlBar() throws Exception {
        assertNull(screen.parts.get("menu"));
        press(19);
        assertEquals(Catalog.YOUTUBE, screen.selected);
        control(ControlBar.Action.SETTINGS);
        assertTrue(panel.open());
        press(4);
        assertFalse(panel.open());
        key(0, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0);
        key(0, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1);
        key(1, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1);
        assertTrue(bar().open());
        assertEquals(ControlBar.Action.APPS, bar().selected());
        capture("ControlBarApps");
        press(23);
        assertFalse(bar().open());
    }

    @Test
    public void auditTickerCaptionOverlap() throws Exception {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
        prefs().edit()
                .putBoolean("news", true)
                .putString("lay_news", "0,176,1.0,1.0,1")
                .putString("lay_label", "8,0,1.0,1.0,1")
                .commit();
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        screen.headlines =
                "Байройт 24   •   Погода в Байройте   •   Движение автобусов на выходных";
        screen.reload(catalog.tiles());
        shadowOf(android.os.Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS);
        capture("TickerAtBottom");
        Widget label = screen.parts.get("label"),
                news = screen.parts.get("news"),
                row = screen.parts.get("tiles");
        assertFalse("Label overlaps ticker", RectF.intersects(label.bounds, news.bounds));
        assertFalse(RectF.intersects(label.bounds, row.bounds));
        assertEquals(8, label.dx);
        assertEquals(0, label.dy);
        press(22);
        capture("TickerXbox");
        assertFalse(RectF.intersects(label.bounds, news.bounds));
        assertEquals(332, label.bounds.centerX(), .1);
        screen.newsEnabled(false);
        capture("TickerOff");
        assertEquals(461, label.bounds.centerY(), .1);
        assertEquals("8,0,1.0,1.0,1", prefs().getString("lay_label", ""));
    }

    @Test
    public void auditMissingSavedHdmiDoesNotLaunchAnotherDevice() {
        Inputs.present = true;
        prefs().edit().putString("port", "test/HDMI4").commit();
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        assertNull("Selected port disappeared", catalog.xbox());
        assertNull(catalog.launch(Catalog.XBOX));
        press(22);
        press(23);
        assertTrue(panel.open());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test
    public void auditNewestHeadlineWins() {
        String a = "<div class='tgme_widget_message_text'><b>Важное событие</b><br/>Текст</div>";
        String b = "<div class='tgme_widget_message_text'>Второй заголовок<br />Текст</div>";
        String result = Feeds.titles(a + b + a);
        assertEquals("Байройт 24     •     Важное событие     •     Второй заголовок", result);
    }

    private void awaitMedia(Media media) throws Exception {
        java.util.concurrent.ExecutorService worker = ReflectionHelpers.getField(media, "worker");
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    @Test
    public void auditInvalidPhotoKeepsPreviousWallpaper() throws Exception {
        Media media = ReflectionHelpers.getField(activity, "media");
        Bitmap previous = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888);
        previous.eraseColor(Color.BLUE);
        File file = File.createTempFile("aurora", ".png", activity.getCacheDir());
        try (FileOutputStream out = new FileOutputStream(file)) {
            previous.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        android.net.Uri uri = android.net.Uri.fromFile(file);
        media.wallpaper(uri, false);
        awaitMedia(media);
        assertEquals(uri.toString(), prefs().getString("wall", ""));
        Bitmap loaded = screen.photo;
        assertNotNull(loaded);
        media.wallpaper(
                android.net.Uri.fromFile(new File(activity.getCacheDir(), "unavailable.png")),
                false);
        awaitMedia(media);
        assertEquals("Last working background", uri.toString(), prefs().getString("wall", ""));
        assertSame(loaded, screen.photo);
    }

    @Test
    public void auditCancelPendingMediaOnPause() throws Exception {
        Media media = ReflectionHelpers.getField(activity, "media");
        media.wallpaper(
                android.net.Uri.fromFile(new File(activity.getCacheDir(), "removed.png")), false);
        controller.pause();
        awaitMedia(media);
        assertTrue(prefs().getString("wall", "").isEmpty());
        assertNull(screen.photo);
        controller.resume();
    }

    @Test
    public void auditNetworkRecoveryResumesFeedsOnce() {
        android.net.ConnectivityManager cm =
                activity.getSystemService(android.net.ConnectivityManager.class);
        android.net.NetworkInfo info =
                org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                        android.net.NetworkInfo.DetailedState.CONNECTED,
                        android.net.ConnectivityManager.TYPE_WIFI,
                        0,
                        true,
                        true);
        shadowOf(cm).setActiveNetworkInfo(info);
        android.net.Network net = cm.getActiveNetwork();
        assertNotNull(net);
        android.net.NetworkCapabilities caps =
                org.robolectric.shadows.ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(cm).setNetworkCapabilities(net, caps);
        android.net.ConnectivityManager.NetworkCallback callback =
                ReflectionHelpers.getField(activity, "networks");
        callback.onAvailable(net);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(screen.wifi);
        Feeds feeds = ReflectionHelpers.getField(activity, "feeds");
        int prev = ReflectionHelpers.getField(feeds, "generation");
        shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        shadowOf(cm).setNetworkCapabilities(net, caps);
        callback.onCapabilitiesChanged(net, caps);
        callback.onCapabilitiesChanged(net, caps);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals(prev + 1, (int) ReflectionHelpers.getField(feeds, "generation"));
        controller.pause();
        callback.onLost(net);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        controller.resume();
        assertEquals(prev + 1, (int) ReflectionHelpers.getField(feeds, "generation"));
    }

    @Test
    public void auditSystemPickerWhilePausedAndThemeSupersedesPhoto() throws Exception {
        Media media = ReflectionHelpers.getField(activity, "media");
        Bitmap image = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888);
        image.eraseColor(Color.GREEN);
        File file = File.createTempFile("photo", ".png", activity.getCacheDir());
        try (FileOutputStream output = new FileOutputStream(file)) {
            image.compress(Bitmap.CompressFormat.PNG, 100, output);
        }
        android.net.Uri uri = android.net.Uri.fromFile(file);
        controller.pause();
        media.wallpaper(uri, false);
        assertTrue(prefs().getString("wall", "").isEmpty());
        controller.resume();
        awaitMedia(media);
        assertEquals(uri.toString(), prefs().getString("wall", ""));
        assertEquals(Color.GREEN, screen.photo.getPixel(1, 1));
        media.wallpaper(uri, false);
        media.wallpaper(null, false);
        awaitMedia(media);
        assertNull(screen.photo);
        assertEquals("", prefs().getString("wall", ""));
    }

    @Test
    public void auditEmptyFavoritesStillReachSettings() throws Exception {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        screen.reload(Collections.emptyList());
        assertEquals("", screen.selected);
        assertFalse(screen.parts.get("tiles").available());
        press(19);
        press(23);
        assertTrue(panel.open());
        press(20);
        press(23);
        press(23);
        assertTrue(screen.isEditing());
        for (int i = 0; i < 8; i++) {
            press(22);
            assertTrue(screen.current().available());
        }
        press(4);
        screen.reload(catalog.tiles());
        assertEquals(Catalog.YOUTUBE, screen.selected);
        control(ControlBar.Action.SETTINGS);
        assertTrue(panel.open());
        press(4);
        capture("FavoritesRestored");
    }

    @Test
    public void auditHideNewsRestoresCaptionAndTickerAfterFeedChange() throws Exception {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true);
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
        prefs().edit().putBoolean("news", true).putString("lay_news", "0,176,1.0,1.0,1").commit();
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        screen.reload(catalog.tiles());
        shadowOf(android.os.Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS);
        Widget caption = screen.parts.get("label");
        assertEquals(461, caption.bounds.centerY(), .1);
        screen.headlines("Заголовок новости");
        assertTrue(caption.bounds.bottom < screen.parts.get("tiles").bounds.top);
        screen.headlines("");
        assertEquals(461, caption.bounds.centerY(), .1);
        assertEquals(0, caption.dy);
    }

    private ControlBar bar() {
        ControlCenter controls = ReflectionHelpers.getField(activity, "controls");
        return controls.bar;
    }

    private void control(ControlBar.Action action) {
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(bar().open());
        for (int i = 0; i < action.ordinal(); i++) press(22);
        assertEquals(action, bar().selected());
        press(23);
        assertFalse(bar().open());
    }

    @Test
    public void controlBarRestrictedInputsAndStandby() {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        Inputs.present = true;
        Inputs.inputState = TvInputManager.INPUT_STATE_CONNECTED_STANDBY;
        assertEquals("в ожидании", catalog.inputStatus("test/HDMI1"));
        assertFalse(catalog.connected("test/HDMI1"));
        Inputs.inputState = TvInputManager.INPUT_STATE_DISCONNECTED;
        assertEquals("не подключён", catalog.inputStatus("test/HDMI1"));
        Inputs.denied = true;
        assertTrue(catalog.hdmiPorts().isEmpty());
        assertEquals("статус недоступен", catalog.inputStatus("test/HDMI1"));
        control(ControlBar.Action.INPUTS);
        assertTrue(panel.open());
        List<String> labels = ReflectionHelpers.getField(panel, "labels");
        assertEquals(1, labels.size());
        assertTrue(labels.get(0).contains("Флешка"));
    }

    @Test
    public void controlBarArtCleanPhotoAndWakeWithArrows() throws Exception {
        Bitmap photo = Bitmap.createBitmap(96, 54, Bitmap.Config.ARGB_8888);
        photo.eraseColor(Color.rgb(205, 213, 224));
        screen.photo = photo;
        prefs().edit().putBoolean("artInfo", false).commit();
        control(ControlBar.Action.ART);
        press(23);
        Bitmap visible = snapshot("CleanArt");
        for (int x = 20; x < 1920; x += 130)
            for (int y = 20; y < 1080; y += 91)
                assertEquals(photo.getPixel(0, 0), visible.getPixel(x, y));
        key(0, 22, 0);
        key(0, 22, 5);
        key(1, 22, 0);
        assertEquals(Catalog.YOUTUBE, screen.selected);
        assertFalse(screen.inArt());
        assertSame(photo, screen.photo);
        press(22);
        assertEquals(Catalog.XBOX, screen.selected);
    }

    @Test
    public void controlBarNavigationAndRealInputs() throws Exception {
        Inputs.present = true;
        prefs().edit().putString("port", "test/other").commit();
        press(22);
        activity.remote("down");
        assertTrue(bar().open());
        activity.remote("right");
        activity.remote("left");
        assertEquals(ControlBar.Action.INPUTS, bar().selected());
        shadowOf(android.os.Looper.getMainLooper()).idleFor(230, TimeUnit.MILLISECONDS);
        capture("Controls");
        activity.remote("ok");
        assertTrue(panel.open());
        capture("Sources");
        activity.remote("back");
        assertTrue(bar().open());
        press(23);
        press(23);
        Intent launch = shadowOf(activity).getNextStartedActivity();
        assertNotNull(launch);
        assertEquals(TvContract.buildChannelUriForPassthroughInput("test/HDMI1"), launch.getData());
        assertEquals("test/other", prefs().getString("port", ""));
        assertFalse(prefs().contains("recent"));
        press(20);
        press(19);
        assertFalse(bar().open());
        assertEquals(Catalog.XBOX, screen.selected);
        press(20);
        shadowOf(android.os.Looper.getMainLooper()).idleFor(21, TimeUnit.SECONDS);
        assertFalse(bar().open());
        press(20);
        controller.newIntent(homeIntent());
        assertFalse(bar().open());
        assertEquals(Catalog.YOUTUBE, screen.selected);
    }

    @Test
    public void controlBarSettingsShortcuts() {
        control(ControlBar.Action.BLUETOOTH);
        assertEquals(
                Settings.ACTION_BLUETOOTH_SETTINGS,
                shadowOf(activity).getNextStartedActivity().getAction());
        control(ControlBar.Action.NETWORK);
        assertEquals(
                Settings.ACTION_WIFI_SETTINGS,
                shadowOf(activity).getNextStartedActivity().getAction());
    }

    @Test
    public void controlBarHistoryLocalOptInAndErase() {
        Inputs.present = true;
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        catalog.remember(Catalog.SEND);
        assertFalse(prefs().contains("recent"));
        control(ControlBar.Action.RECENT);
        press(23);
        assertTrue(prefs().getBoolean("history", false));
        press(4);
        press(4);
        for (String id : catalog.favorites) catalog.remember(id);
        catalog.remember(Catalog.SEND);
        assertEquals(5, catalog.recent().size());
        assertEquals(Catalog.SEND, catalog.recent().get(0).id);
        assertEquals(5, new HashSet<>(catalog.recent()).size());
        activity.launch(Catalog.XBOX);
        assertNotNull(shadowOf(activity).getNextStartedActivity());
        assertEquals(Catalog.XBOX, catalog.recent().get(0).id);
        activity.launch("test.does.not.exist");
        assertEquals(Catalog.XBOX, catalog.recent().get(0).id);
        control(ControlBar.Action.RECENT);
        for (int i = 0; i < 5; i++) press(20);
        press(23);
        assertTrue(prefs().getBoolean("history", false));
        assertFalse(prefs().contains("recent"));
        press(23);
        assertFalse(prefs().getBoolean("history", false));
    }

    @Test
    public void controlBarOrderCommitRollbackAndKeepHiddenSlots() throws Exception {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        prefs().edit()
                .putBoolean("layout.usb.hidden", true)
                .putString("lay_clock", "16,0,1.0,0.5,1")
                .commit();
        screen.reload(catalog.tiles());
        control(ControlBar.Action.ORDER);
        assertTrue(screen.arranging());
        press(22);
        press(22);
        assertEquals(Catalog.YOUTUBE, screen.selected);
        capture("Order");
        press(4);
        assertFalse(screen.arranging());
        assertEquals(Catalog.YOUTUBE, screen.first());
        assertFalse(prefs().contains("favorites"));
        control(ControlBar.Action.ORDER);
        press(22);
        press(22);
        press(23);
        String saved =
                String.join(
                        ",",
                        Catalog.XBOX,
                        Catalog.SEND,
                        Catalog.USB,
                        Catalog.YOUTUBE,
                        Catalog.CAST,
                        Catalog.LEARN);
        assertEquals(saved, prefs().getString("favorites", ""));
        assertEquals(Catalog.XBOX, screen.first());
        assertEquals("16,0,1.0,0.5,1", prefs().getString("lay_clock", ""));
        control(ControlBar.Action.ORDER);
        press(21);
        activity.remote("home");
        assertEquals(saved, prefs().getString("favorites", ""));
        assertEquals(Catalog.XBOX, screen.selected);
        assertFalse(screen.arranging());
        relaunch(homeIntent());
        assertEquals(Catalog.XBOX, screen.first());
        assertEquals(saved, prefs().getString("favorites", ""));
    }

    @Test
    public void controlBarOrderAcrossPagesAndCancelOnPause() throws Exception {
        Catalog catalog = ReflectionHelpers.getField(activity, "catalog");
        catalog.apps.put(
                "extra", new Catalog.Item("extra", "Приложение", R.drawable.apps, 0x444444));
        catalog.toggle("extra");
        screen.reload(catalog.tiles());
        control(ControlBar.Action.ORDER);
        for (int i = 0; i < 9; i++) press(22);
        assertEquals(1, (int) ReflectionHelpers.getField(screen, "page"));
        capture("OrderPage2");
        controller.pause().resume();
        assertFalse(screen.arranging());
        assertEquals(Catalog.YOUTUBE, screen.first());
        assertTrue(prefs().getString("favorites", "").endsWith(",extra"));
    }

    @Test
    public void controlBarArtManualWakeAndEditorRestore() throws Exception {
        screen.parts.get("network").hidden = false;
        screen.temperature = "12°";
        press(22);
        control(ControlBar.Action.ART);
        capture("ArtMenu");
        press(23);
        assertTrue(screen.inArt());
        assertFalse(screen.getKeepScreenOn());
        Bitmap bright = snapshot("Art");
        activity.dispatchKeyEvent(new KeyEvent(0, KeyEvent.KEYCODE_VOLUME_UP));
        assertTrue(screen.inArt());
        key(0, 23, 0);
        key(0, 23, 1);
        key(1, 23, 0);
        assertFalse(screen.inArt());
        assertFalse(panel.open());
        assertNull(shadowOf(activity).getNextStartedActivity());
        assertEquals(Catalog.XBOX, screen.selected);
        control(ControlBar.Action.ART);
        press(20);
        press(20);
        press(23);
        press(20);
        press(23);
        press(19);
        press(19);
        press(19);
        press(23);
        assertTrue(screen.inArt());
        assertFalse(prefs().getBoolean("artInfo", true));
        assertTrue(prefs().getBoolean("artDim", false));
        assertFalse(bright.sameAs(snapshot("ArtDim")));
        activity.remote("ok");
        assertFalse(screen.inArt());
        assertNull(shadowOf(activity).getNextStartedActivity());
        enterEditor();
        press(4);
        assertFalse(screen.isEditing());
    }

    @Test
    public void controlBarArtIdleTimeoutGuardsAndResume() {
        assertFalse(prefs().contains("artMinutes"));
        control(ControlBar.Action.ART);
        press(20);
        press(23);
        press(20);
        press(23);
        assertEquals(2, prefs().getInt("artMinutes", 0));
        press(4);
        press(4);
        org.robolectric.shadows.ShadowLooper loop = shadowOf(android.os.Looper.getMainLooper());
        loop.idleFor(105, TimeUnit.SECONDS);
        assertFalse(screen.inArt());
        press(22);
        loop.idleFor(16, TimeUnit.SECONDS);
        assertFalse(screen.inArt());
        loop.idleFor(105, TimeUnit.SECONDS);
        assertTrue(screen.inArt());
        controller.newIntent(homeIntent());
        assertFalse(screen.inArt());
        enterEditor();
        loop.idleFor(121, TimeUnit.SECONDS);
        assertFalse(screen.inArt());
        assertTrue(screen.isEditing());
        press(4);
        controller.pause();
        loop.idleFor(121, TimeUnit.SECONDS);
        assertFalse(screen.inArt());
        controller.resume();
        loop.idleFor(121, TimeUnit.SECONDS);
        assertTrue(screen.inArt());
        controller.pause().resume();
        assertFalse(screen.inArt());
    }
}
