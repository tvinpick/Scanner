package app.aurora.notes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Слияние трёх версий по номерам записей: что было при прошлой синхронизации (base),
 * что сейчас на телефоне (local) и что на телевизоре (remote). Добавленное с любой стороны
 * остаётся, удалённое с любой стороны исчезает, а исправленное побеждает нетронутое. Так ничего не теряется, даже если правили
 * и с телефона, и со страницы пульта.
 */
final class Merge {
    private Merge() {}

    static JSONObject merge(JSONObject base, JSONObject local, JSONObject remote) throws JSONException {
        JSONObject out = new JSONObject();
        for (String list : new String[] {"notes", "events"})
            out.put(list, list(arr(base, list), arr(local, list), arr(remote, list)));
        return out;
    }

    private static JSONArray arr(JSONObject o, String key) {
        JSONArray a = o == null ? null : o.optJSONArray(key);
        return a == null ? new JSONArray() : a;
    }

    private static Map<String, JSONObject> byId(JSONArray a) {
        Map<String, JSONObject> m = new LinkedHashMap<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && !o.optString("id").isEmpty()) m.put(o.optString("id"), o);
        }
        return m;
    }

    private static JSONArray list(JSONArray base, JSONArray local, JSONArray remote) {
        Map<String, JSONObject> b = byId(base), l = byId(local), r = byId(remote);
        Map<String, JSONObject> out = new LinkedHashMap<>();
        for (String id : r.keySet()) {
            boolean known = b.containsKey(id);
            // Удалили здесь, а там не трогали — удаляем. Там правили — правка важнее удаления.
            if (!l.containsKey(id)) {
                if (!known || !same(b.get(id), r.get(id))) out.put(id, r.get(id));
            } else out.put(id, known && same(b.get(id), l.get(id)) ? r.get(id) : l.get(id));
        }
        for (String id : l.keySet()) {
            if (r.containsKey(id)) continue;
            if (!b.containsKey(id) || !same(b.get(id), l.get(id))) out.put(id, l.get(id));
        }
        JSONArray a = new JSONArray();
        for (JSONObject o : out.values()) a.put(o);
        return a;
    }

    private static boolean same(JSONObject a, JSONObject b) {
        for (String key : new String[] {"text", "rep", "name", "date"})
            if (!a.optString(key).equals(b.optString(key))) return false;
        return a.optLong("at") == b.optLong("at");
    }
}
