package app.aurora.tv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class Catalog {
    static final String XBOX = "hdmi";
    static final String USB = "usb";
    static final String PLAYER = "com.mediatek.wwtv.mediaplayer";
    static final String YOUTUBE = "com.google.android.youtube.tv";
    static final String SEND = "com.yablio.sendfilestotv";
    static final String CAST = "com.instantbits.cast.webvideo";
    static final String LEARN = "app.lernzeit.tv";
    static final String DEFAULTS =
            android.text.TextUtils.join(",", new String[] {YOUTUBE, XBOX, USB, SEND, CAST, LEARN});

    static final class Item {
        final String id, label;
        final int art, color;

        Item(String id, String label, int art, int rgb) {
            this.id = id;
            this.label = label;
            this.art = art;
            this.color = 0xff000000 | rgb;
        }
    }

    private final Context context;
    private final PackageManager pm;
    final SharedPreferences prefs;
    final TvInputManager inputs;
    final Map<String, Item> apps = new LinkedHashMap<>();
    final Set<String> favorites = new LinkedHashSet<>();

    Catalog(Context context) {
        this.context = context;
        pm = context.getPackageManager();
        prefs = context.getSharedPreferences("aurora", Context.MODE_PRIVATE);
        inputs = context.getApplicationContext().getSystemService(TvInputManager.class);
        Collections.addAll(favorites, prefs.getString("favorites", DEFAULTS).split(","));
        favorites.remove("");
    }

    void reload() {
        apps.clear();
        apps.put(XBOX, new Item(XBOX, "Xbox · HDMI", R.drawable.xbox, 0x1ab267));
        apps.put(USB, new Item(USB, "Флешка", R.drawable.usb, 0x6ca9fa));
        Map<String, ResolveInfo> installed = new LinkedHashMap<>();
        for (String category :
                new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : pm.queryIntentActivities(intent, 0)) {
                if (info.activityInfo.exported)
                    installed.putIfAbsent(info.activityInfo.packageName, info);
            }
        }
        installed.remove(context.getPackageName());
        for (Map.Entry<String, ResolveInfo> entry : installed.entrySet()) {
            String id = entry.getKey();
            ResolveInfo info = entry.getValue();
            Item item;
            switch (id) {
                case YOUTUBE:
                    item = new Item(id, "YouTube", R.drawable.youtube, 0xf03348);
                    break;
                case SEND:
                    item = new Item(id, "Send Files", R.drawable.send, 0x098ffe);
                    break;
                case CAST:
                    item = new Item(id, "Web Video Caster", R.drawable.cast, 0xff8336);
                    break;
                case LEARN:
                    item = new Item(id, "Lernzeit", R.drawable.learn, 0x8762ff);
                    break;
                default:
                    item = new Item(id, info.loadLabel(pm).toString(), 0, 0x758eed);
            }
            apps.put(id, item);
        }
    }

    List<Item> tiles() {
        List<Item> list = new ArrayList<>();
        for (String id : favorites) {
            Item item = apps.get(id);
            if (item != null) list.add(item);
        }
        return list;
    }

    void toggle(String id) {
        if (!favorites.remove(id)) favorites.add(id);
        prefs.edit().putString("favorites", android.text.TextUtils.join(",", favorites)).apply();
    }

    // Replace only the on-screen slots. Hidden and temporarily unavailable apps keep theirs.
    void reorder(List<String> visible) {
        Set<String> changed = new LinkedHashSet<>(visible);
        if (changed.size() != visible.size() || !favorites.containsAll(changed)) return;
        List<String> next = new ArrayList<>();
        int i = 0;
        for (String id : favorites) next.add(changed.contains(id) ? visible.get(i++) : id);
        favorites.clear();
        favorites.addAll(next);
        prefs.edit().putString("favorites", android.text.TextUtils.join(",", next)).apply();
    }

    List<Item> recent() {
        List<Item> entries = new ArrayList<>();
        if (prefs.getBoolean("history", false)) {
            for (String id : prefs.getString("recent", "").split(",")) {
                Item item = apps.get(id);
                if (item != null) entries.add(item);
            }
        }
        return entries;
    }

    void remember(String id) {
        if (!prefs.getBoolean("history", false) || id.equals("home")) return;
        Set<String> ids = new LinkedHashSet<>();
        ids.add(id);
        for (String entry : prefs.getString("recent", "").split(",")) {
            if (ids.size() >= 5) break;
            if (!entry.isEmpty()) ids.add(entry);
        }
        prefs.edit().putString("recent", android.text.TextUtils.join(",", ids)).apply();
    }

    // A one-time source change is independent of the Xbox shortcut and auto-switch.
    Intent input(String id) {
        for (TvInputInfo port : hdmiPorts()) {
            if (port.getId().equals(id))
                return new Intent(
                        Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id));
        }
        return null;
    }

    List<TvInputInfo> hdmiPorts() {
        List<TvInputInfo> ports = new ArrayList<>();
        if (inputs == null) return ports;
        try {
            for (TvInputInfo port : inputs.getTvInputList()) {
                if (port.getType() == TvInputInfo.TYPE_HDMI && port.isPassthroughInput())
                    ports.add(port);
            }
        } catch (SecurityException unavailable) {
            // Some firmwares expose the input picker only to their system launcher.
            ports.clear();
        }
        return ports;
    }

    String label(TvInputInfo port) {
        CharSequence name = port.loadCustomLabel(context);
        if (name == null || name.length() == 0) name = port.loadLabel(context);
        return name == null ? port.getId() : name.toString();
    }

    String xbox() {
        List<TvInputInfo> ports = hdmiPorts();
        String selected = prefs.getString("port", "");
        if (!selected.isEmpty()) {
            for (TvInputInfo port : ports) if (selected.equals(port.getId())) return selected;
            // A saved port can be absent while the TV input service is starting. Never
            // silently switch to another console simply because only one input is listed.
            return null;
        }
        for (TvInputInfo port : ports) {
            if (label(port).toLowerCase(Locale.ROOT).contains("xbox")) return port.getId();
        }
        return ports.size() == 1 ? ports.get(0).getId() : null;
    }

    boolean connected(String id) {
        return inputState(id) == TvInputManager.INPUT_STATE_CONNECTED;
    }

    String inputStatus(String id) {
        switch (inputState(id)) {
            case TvInputManager.INPUT_STATE_CONNECTED:
                return "подключён";
            case TvInputManager.INPUT_STATE_CONNECTED_STANDBY:
                return "в ожидании";
            case TvInputManager.INPUT_STATE_DISCONNECTED:
                return "не подключён";
            default:
                return "статус недоступен";
        }
    }

    private int inputState(String id) {
        if (inputs == null || id == null) return -1;
        try {
            return inputs.getInputState(id);
        } catch (IllegalArgumentException | SecurityException removed) {
            return -1;
        }
    }

    static boolean mounted(StorageVolume vol) {
        String state = vol.getState();
        return vol.isRemovable()
                && (Environment.MEDIA_MOUNTED.equals(state)
                        || Environment.MEDIA_MOUNTED_READ_ONLY.equals(state));
    }

    boolean hasUsb() {
        StorageManager storage = context.getSystemService(StorageManager.class);
        for (StorageVolume vol : storage.getStorageVolumes()) if (mounted(vol)) return true;
        return false;
    }

    Intent launch(String id) {
        if (id.equals(XBOX)) {
            String port = xbox();
            if (port == null) return null;
            return new Intent(
                    Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(port));
        }
        String pkg = id.equals(USB) ? PLAYER : id;
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        return intent != null ? intent : pm.getLaunchIntentForPackage(pkg);
    }
}
