package app.aurora.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Заметки и события семьи: хранятся в настройках как JSON, приходят с телефона. */
final class Planner {
    static final String DEFAULT_EVENTS = "[{\"id\":\"newyear\",\"name\":\"Новый год\",\"date\":\"01-01\"}]";
    private static final Pattern YEARLY = Pattern.compile("(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])");
    private static final Pattern ONCE = Pattern.compile("20\\d\\d-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])");
    static final int MAX = 200;
    private static final long FORGET = 24 * 3600_000L;
    private static final long KEEP_PAST = 6 * 3600_000L;

    private static final Pattern REPEAT = Pattern.compile("d|m|w[1-7]{1,7}");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,24}");
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /** Постоянный номер записи: по нему телефон понимает, что добавлено и что удалено. */
    private static String id(String given) {
        if (given != null && ID.matcher(given).matches()) return given;
        return Long.toString(Math.abs(RANDOM.nextLong()), 36);
    }

    static final class Note {
        final String id, text;
        final long at; // 0 — без времени
        final String rep; // "", d — каждый день, w135 — пн, ср, пт, m — раз в месяц

        Note(String text, long at) {
            this(null, text, at);
        }

        Note(String id, String text, long at) {
            this(id, text, at, "");
        }

        Note(String id, String text, long at, String rep) {
            this.id = id(id);
            this.text = text;
            this.at = at;
            this.rep = at != 0 && rep != null && REPEAT.matcher(rep).matches() ? rep : "";
        }

        /** Та же заметка на ближайший показ не раньше from. Разовая остаётся собой. */
        Note on(long from) {
            return rep.isEmpty() ? this : new Note(id, text, occurrence(this, from), "");
        }

        /** Метка показанного напоминания: при переносе времени напомним снова. */
        String mark() {
            return id + "@" + at;
        }
    }

    static final class Event {
        final String id, name, date; // MM-DD каждый год или YYYY-MM-DD один раз

        Event(String name, String date) {
            this(null, name, date);
        }

        Event(String id, String name, String date) {
            this.id = id(id);
            this.name = name;
            this.date = date;
        }
    }

    private Planner() {}

    private static String clean(String s, int max) {
        s = s == null ? "" : s.replaceAll("[\\p{Cntrl}]", " ").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    static List<Note> notes(String json) {
        List<Note> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json == null || json.isEmpty() ? "[]" : json);
            for (int i = 0; i < a.length() && out.size() < MAX; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String text = clean(o.optString("text"), 120);
                long at = Math.max(0, o.optLong("at", 0));
                if (!text.isEmpty()) out.add(new Note(o.optString("id", null), text, at, o.optString("rep")));
            }
        } catch (JSONException ignored) {
            // Повреждённая запись не должна ломать главный экран.
        }
        return out;
    }

    static List<Event> events(String json) {
        List<Event> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json == null ? DEFAULT_EVENTS : json);
            for (int i = 0; i < a.length() && out.size() < MAX; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String name = clean(o.optString("name"), 40), date = o.optString("date");
                if (!name.isEmpty() && (YEARLY.matcher(date).matches() || ONCE.matcher(date).matches()))
                    out.add(new Event(o.optString("id", null), name, date));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    static String toJson(List<Note> notes, List<Event> events) {
        JSONObject root = new JSONObject();
        try {
            JSONArray n = new JSONArray(), e = new JSONArray();
            for (Note note : notes) {
                JSONObject one = new JSONObject().put("id", note.id).put("text", note.text).put("at", note.at);
                if (!note.rep.isEmpty()) one.put("rep", note.rep);
                n.put(one);
            }
            for (Event event : events) e.put(new JSONObject().put("id", event.id).put("name", event.name).put("date", event.date));
            root.put("notes", n).put("events", e);
        } catch (JSONException ignored) {
        }
        return root.toString();
    }

    /** Проверяет присланное с телефона. Возвращает {notes, events} или null. */
    static String[] accept(String body) {
        try {
            JSONObject o = new JSONObject(body);
            // Лишнее не обрезаем молча: пусть телефон узнает, что список слишком длинный
            for (String key : new String[] {"notes", "events"})
                if (o.optJSONArray(key) != null && o.getJSONArray(key).length() > MAX) return null;
            List<Note> n = notes(o.optJSONArray("notes") == null ? "[]" : o.getJSONArray("notes").toString());
            List<Event> e = events(o.optJSONArray("events") == null ? "[]" : o.getJSONArray("events").toString());
            JSONObject clean = new JSONObject(toJson(n, e));
            return new String[] {clean.getJSONArray("notes").toString(), clean.getJSONArray("events").toString()};
        } catch (JSONException | RuntimeException bad) {
            return null;
        }
    }

    /** Без заметок и разовых событий, которые прошли больше суток назад. */
    static List<Note> fresh(List<Note> notes, long now) {
        List<Note> out = new ArrayList<>();
        for (Note note : notes) if (note.at == 0 || !note.rep.isEmpty() || note.at > now - FORGET) out.add(note);
        return out;
    }

    static List<Event> freshEvents(List<Event> events, long now) {
        List<Event> out = new ArrayList<>();
        Calendar today = Calendar.getInstance();
        today.setTimeInMillis(now);
        for (Event event : events)
            if (event.date.length() == 5 || start(event, today) + 2 * FORGET > now) out.add(event);
        return out;
    }

    private static final long LATE = 2 * 3600_000L;

    /** О чём пора напомнить: время подошло, прошло не больше двух часов, ещё не показывали. */
    static List<Note> due(List<Note> notes, long lead, long now, java.util.Set<String> shown) {
        List<Note> out = new ArrayList<>();
        for (Note note : notes) {
            if (note.at == 0) continue;
            Note one = note.on(now - LATE);
            if (one.at != 0 && one.at - lead <= now && now <= one.at + LATE && !shown.contains(one.mark()))
                out.add(one);
        }
        Collections.sort(out, (a, b) -> Long.compare(a.at, b.at));
        return out;
    }

    /** Когда проверить напоминания в следующий раз, 0 — незачем. */
    static long nextDue(List<Note> notes, long lead, long now) {
        long best = 0;
        for (Note note : notes) {
            long next = note.on(now + lead + 1).at - lead;
            if (next > now && (best == 0 || next < best)) best = next;
        }
        return best;
    }

    /** Ближайшее повторение не раньше from. Часы и минуты берутся из первой даты. */
    static long occurrence(Note note, long from) {
        Calendar first = Calendar.getInstance(), day = Calendar.getInstance();
        first.setTimeInMillis(note.at);
        day.setTimeInMillis(Math.max(note.at, from));
        day.add(Calendar.DAY_OF_MONTH, -1);
        for (int i = 0; i < 64; i++, day.add(Calendar.DAY_OF_MONTH, 1)) {
            day.set(Calendar.HOUR_OF_DAY, first.get(Calendar.HOUR_OF_DAY));
            day.set(Calendar.MINUTE, first.get(Calendar.MINUTE));
            day.set(Calendar.SECOND, first.get(Calendar.SECOND));
            day.set(Calendar.MILLISECOND, first.get(Calendar.MILLISECOND));
            long time = day.getTimeInMillis();
            if (time < note.at || time < from) continue;
            boolean fits = note.rep.equals("d");
            if (note.rep.startsWith("w"))
                fits = note.rep.indexOf('0' + (day.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1, 1) > 0;
            else if (note.rep.equals("m")) // 31-е число в коротком месяце переходит на последний день
                fits =
                        day.get(Calendar.DAY_OF_MONTH)
                                == Math.min(first.get(Calendar.DAY_OF_MONTH), day.getActualMaximum(Calendar.DAY_OF_MONTH));
            if (fits) return time;
        }
        return 0;
    }

    /** Нужно ли ещё помнить, что это напоминание показали. */
    static boolean recent(String mark, long now) {
        try {
            return Long.parseLong(mark.substring(mark.lastIndexOf('@') + 1)) > now - 2 * LATE;
        } catch (NumberFormatException odd) {
            return false;
        }
    }

    static String when(long time, long now) {
        Calendar at = Calendar.getInstance(), today = Calendar.getInstance();
        at.setTimeInMillis(time);
        today.setTimeInMillis(now);
        String hm = new SimpleDateFormat("HH:mm", Locale.ROOT).format(at.getTime());
        if (at.get(Calendar.YEAR) == today.get(Calendar.YEAR)
                && at.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) return hm;
        today.add(Calendar.DAY_OF_YEAR, 1);
        if (at.get(Calendar.YEAR) == today.get(Calendar.YEAR)
                && at.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) return "завтра " + hm;
        return new SimpleDateFormat("d MMM", new Locale("ru")).format(at.getTime()) + " " + hm;
    }

    /** До count ближайших событий по порядку: {название, «через …» или «Сегодня!», коротко}. */
    static List<String[]> upcoming(List<Event> events, Calendar now, int count) {
        List<long[]> order = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (Event event : events) {
            String[] one = countdown(java.util.Collections.singletonList(event), now);
            if (one == null) continue;
            order.add(new long[] {start(event, now), names.size()});
            names.add(event.name);
        }
        Collections.sort(order, (a, b) -> Long.compare(a[0], b[0]));
        List<String[]> out = new ArrayList<>();
        for (long[] o : order) {
            if (out.size() == count) break;
            long left = o[0] - now.getTimeInMillis();
            String full = left <= 0 ? "Сегодня!" : "через " + span(left);
            String brief = left <= 0 ? "сегодня" : left >= 86_400_000L ? ((left + 86_399_999L) / 86_400_000L) + " дн" : span(left);
            out.add(new String[] {names.get((int) o[1]), full, brief});
        }
        return out;
    }

    private static long start(Event event, Calendar now) {
        Calendar day = (Calendar) now.clone();
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        String[] parts = event.date.split("-");
        boolean yearly = parts.length == 2;
        int i = yearly ? 0 : 1;
        if (!yearly) day.set(Calendar.YEAR, Integer.parseInt(parts[0]));
        day.set(Calendar.DAY_OF_MONTH, 1);
        day.set(Calendar.MONTH, Integer.parseInt(parts[i]) - 1);
        day.set(Calendar.DAY_OF_MONTH, Math.min(Integer.parseInt(parts[i + 1]), day.getActualMaximum(Calendar.DAY_OF_MONTH)));
        if (yearly && day.getTimeInMillis() + 86_400_000L <= now.getTimeInMillis()) day.add(Calendar.YEAR, 1);
        return day.getTimeInMillis();
    }

    /** Ближайшее событие: {название, «через …» или «Сегодня!»} или null. */
    static String[] countdown(List<Event> events, Calendar now) {
        String[] best = null;
        long bestAt = Long.MAX_VALUE;
        for (Event event : events) {
            Calendar day = (Calendar) now.clone();
            day.set(Calendar.HOUR_OF_DAY, 0);
            day.set(Calendar.MINUTE, 0);
            day.set(Calendar.SECOND, 0);
            day.set(Calendar.MILLISECOND, 0);
            String[] parts = event.date.split("-");
            boolean yearly = parts.length == 2;
            int i = yearly ? 0 : 1;
            if (!yearly) day.set(Calendar.YEAR, Integer.parseInt(parts[0]));
            day.set(Calendar.DAY_OF_MONTH, 1);
            day.set(Calendar.MONTH, Integer.parseInt(parts[i]) - 1);
            day.set(Calendar.DAY_OF_MONTH, Math.min(Integer.parseInt(parts[i + 1]), day.getActualMaximum(Calendar.DAY_OF_MONTH)));
            long start = day.getTimeInMillis(), end = start + 24 * 3600_000L;
            if (yearly && end <= now.getTimeInMillis()) {
                day.add(Calendar.YEAR, 1);
                start = day.getTimeInMillis();
                end = start + 24 * 3600_000L;
            }
            if (end <= now.getTimeInMillis() || start >= bestAt) continue;
            bestAt = start;
            long left = start - now.getTimeInMillis();
            best = new String[] {event.name, left <= 0 ? "Сегодня!" : "через " + span(left)};
        }
        return best;
    }

    static String span(long ms) {
        long minutes = (ms + 59_999) / 60_000, days = minutes / 1440, hours = minutes % 1440 / 60, mins = minutes % 60;
        if (days > 0) return days + " дн " + hours + " ч";
        if (hours > 0) return hours + " ч " + mins + " мин";
        return mins + " мин";
    }

    /** Заметки для экрана: {время или "", текст, "1" если уже пора}. */
    static List<String[]> board(List<Note> notes, long now) {
        List<Note> visible = new ArrayList<>();
        for (Note note : notes) {
            Note one = note.on(now - KEEP_PAST);
            // Повторы видны за сутки, чтобы еженедельные дела не висели на экране всю неделю
            if (note.at == 0 || (note.rep.isEmpty() ? one.at > now - KEEP_PAST : one.at != 0 && one.at < now + FORGET))
                visible.add(one);
        }
        Collections.sort(visible, (a, b) -> Long.compare(a.at == 0 ? Long.MAX_VALUE : a.at, b.at == 0 ? Long.MAX_VALUE : b.at));
        List<String[]> out = new ArrayList<>();
        for (Note note : visible) {
            String when = "";
            if (note.at != 0) {
                when = when(note.at, now);
            }
            out.add(new String[] {when, note.text, note.at != 0 && note.at <= now ? "1" : ""});
        }
        return out;
    }
}
