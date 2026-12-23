package app.aurora.notes;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class MergeTest {
    private static JSONObject plan(String notes) throws Exception {
        return new JSONObject("{\"notes\":" + notes + ",\"events\":[]}");
    }

    private static String ids(JSONObject o) throws Exception {
        JSONArray a = o.getJSONArray("notes");
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < a.length(); i++) s.append(a.getJSONObject(i).getString("id"));
        return s.toString();
    }

    @Test
    public void addsFromBothSidesAndKeepsDeletions() throws Exception {
        JSONObject base = plan("[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"}]");
        // на телефоне удалили b и добавили c; на ТВ (со страницы пульта) удалили a и добавили d
        JSONObject local = plan("[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"c\",\"text\":\"C\"}]");
        JSONObject remote = plan("[{\"id\":\"b\",\"text\":\"B\"},{\"id\":\"d\",\"text\":\"D\"}]");
        assertEquals("dc", ids(Merge.merge(base, local, remote)));
    }

    @Test
    public void firstSyncUnitesEverything() throws Exception {
        JSONObject empty = plan("[]");
        JSONObject local = plan("[{\"id\":\"x\",\"text\":\"X\"}]");
        JSONObject remote = plan("[{\"id\":\"newyear\",\"text\":\"НГ\"}]");
        assertEquals("newyearx", ids(Merge.merge(empty, local, remote)));
    }

    @Test
    public void noteAddedDuringExchangeSurvives() throws Exception {
        JSONObject before = plan("[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"}]");
        // пока шёл обмен, на телефоне удалили a и добавили c, а с ТВ пришла d
        JSONObject now = plan("[{\"id\":\"b\",\"text\":\"B\"},{\"id\":\"c\",\"text\":\"C\"}]");
        JSONObject result = plan("[{\"id\":\"a\",\"text\":\"A\"},{\"id\":\"b\",\"text\":\"B\"},{\"id\":\"d\",\"text\":\"D\"}]");
        assertEquals("bdc", ids(Merge.merge(before, now, result)));
    }
}
