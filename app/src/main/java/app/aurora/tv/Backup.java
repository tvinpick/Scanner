package app.aurora.tv;

import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.*;

/** Настройки Авроры одним JSON: телефон хранит копию и возвращает её после переустановки. */
final class Backup {
    // Код доступа, заметки (у них свой обмен) и то, что имеет смысл только на этой установке
    private static final Set<String> SKIP =
            new HashSet<>(
                    Arrays.asList(
                            "appKey", "launcherBoot", "notes", "events", "recent", "reminded", "wall", "movie",
                            "weatherCache", "weatherTime"));

    private Backup() {}

    static String save(SharedPreferences prefs) {
        JSONObject values = new JSONObject();
        try {
            for (Map.Entry<String, ?> e : new TreeMap<>(prefs.getAll()).entrySet()) {
                Object v = e.getValue();
                if (SKIP.contains(e.getKey())) continue;
                if (v instanceof Boolean || v instanceof Integer || v instanceof String)
                    values.put(e.getKey(), v);
            }
            return new JSONObject().put("aurora", 1).put("values", values).toString();
        } catch (JSONException impossible) {
            return "{}";
        }
    }

    static boolean load(SharedPreferences prefs, String json) {
        JSONObject values;
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("aurora") != 1) return false;
            values = root.getJSONObject("values");
        } catch (JSONException bad) {
            return false;
        }
        if (values.length() == 0 || values.length() > 1000) return false;
        Map<String, ?> old = prefs.getAll();
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : old.keySet()) if (!SKIP.contains(key)) edit.remove(key);
        for (Iterator<String> i = values.keys(); i.hasNext(); ) {
            String key = i.next();
            Object v = values.opt(key);
            if (SKIP.contains(key) || key.length() > 200) continue;
            // Чужой тип значения уронил бы экран при чтении
            if (old.containsKey(key) && old.get(key).getClass() != v.getClass()) return false;
            if (v instanceof Boolean) edit.putBoolean(key, (Boolean) v);
            else if (v instanceof Integer) edit.putInt(key, (Integer) v);
            else if (v instanceof String) edit.putString(key, (String) v);
            else return false;
        }
        return edit.commit();
    }
}
