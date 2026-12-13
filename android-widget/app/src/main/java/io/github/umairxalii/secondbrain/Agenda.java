package io.github.umairxalii.secondbrain;

import android.content.Context;
import android.content.SharedPreferences;
import android.icu.util.IslamicCalendar;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Today's agenda: pairing details, fetching from the reminder service, and the saved copy the widget draws from. */
final class Agenda {
    static final String APP = "https://umairxalii.github.io/second-brain/";
    private static final String PREFS = "agenda";
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_-]{32,64}$");

    private Agenda() {}

    static final class Item {
        String kind, day, title, url, color, prayer;
        long at, end;
        boolean isMeeting() { return "meet".equals(kind); }
    }

    /** A personal to-do due today (or overdue): shown at the top of the Today widget's list. */
    static final class Todo {
        String id, title, due, list;
        long at;
        boolean overdue;
    }

    static final class Data {
        long fetchedAt;
        String today = "";
        List<String> days = new ArrayList<>();
        List<Integer> dayMeetings = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        List<Todo> todos = new ArrayList<>();
    }

    static final String[][] PRAYERS = {{"fajr", "Fajr"}, {"dhuhr", "Dhuhr"}, {"asr", "Asr"}, {"maghrib", "Maghrib"}, {"isha", "Isha"}};
    private static final String[] HIJRI_MONTHS = {"Muharram", "Safar", "Rabi Awwal", "Rabi Thani", "Jum Awwal", "Jum Thani",
            "Rajab", "Shaban", "Ramadan", "Shawwal", "Dhul Qadah", "Dhul Hijjah"};

    /** Jamaat time of day per prayer (same every day), read from the saved agenda so it keeps working offline. */
    static Map<String, LocalTime> jamaat(Data d) {
        Map<String, LocalTime> out = new LinkedHashMap<>();
        if (d == null) return out;
        ZoneId z = ZoneId.systemDefault();
        for (String[] p : PRAYERS) for (Item it : d.items) {
            if ("namaz".equals(it.kind) && p[0].equals(it.prayer)) { out.put(p[0], Instant.ofEpochMilli(it.at).atZone(z).toLocalTime()); break; }
        }
        return out;
    }

    /** Islamic (civil) date, moved by the user's ±1 day setting to match the local moon sighting. */
    static String hijri(Context c, LocalDate day, boolean year) {
        IslamicCalendar cal = new IslamicCalendar();
        cal.setCalculationType(IslamicCalendar.CalculationType.ISLAMIC_CIVIL);
        cal.setTimeInMillis(day.plusDays(hijriAdjust(c)).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        String s = HIJRI_MONTHS[cal.get(IslamicCalendar.MONTH)] + " " + cal.get(IslamicCalendar.DAY_OF_MONTH);
        return year ? s + ", " + cal.get(IslamicCalendar.YEAR) : s;
    }

    static int hijriAdjust(Context c) { return Math.max(-2, Math.min(2, prefs(c).getInt("hijri_adj", 0))); }

    /** How dark the widgets' glass is, 0–100 %. 30 is the original look. */
    static final int OPACITY_DEFAULT = 30;
    static int opacity(Context c) { return Math.max(0, Math.min(100, prefs(c).getInt("opacity", OPACITY_DEFAULT))); }

    static String place(Context c) { return prefs(c).getString("place", "").trim(); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean paired(Context c) { return CODE.matcher(prefs(c).getString("code", "")).matches() && validService(prefs(c).getString("svc", "")); }

    static boolean validService(String svc) {
        try {
            Uri u = Uri.parse(svc);
            return "https".equals(u.getScheme()) && u.getHost() != null && u.getHost().endsWith(".workers.dev");
        } catch (Exception e) { return false; }
    }

    /** Pair with the code from the app. Accepts the one-tap link values, or the copied text "<service>#<code>". */
    static boolean pair(Context c, String code, String svc) {
        if (code == null || svc == null) return false;
        code = code.trim(); svc = svc.trim().replaceAll("/+$", "");
        if (!CODE.matcher(code).matches() || !validService(svc)) return false;
        prefs(c).edit().putString("code", code).putString("svc", svc).remove("json").putLong("at", 0).putString("err", "").apply();
        return true;
    }

    static boolean pairFromText(Context c, String text) {
        if (text == null) return false;
        int i = text.trim().lastIndexOf('#');
        return i > 0 && pair(c, text.trim().substring(i + 1), text.trim().substring(0, i));
    }

    static String error(Context c) { return prefs(c).getString("err", ""); }

    /** Ask the reminder service for today's agenda and save it. Returns true when it worked. */
    static boolean fetch(Context c) {
        if (!paired(c)) return false;
        SharedPreferences p = prefs(c);
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(p.getString("svc", "") + "/widget/today").openConnection();
            h.setConnectTimeout(6000);
            h.setReadTimeout(6000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("content-type", "application/json");
            try (OutputStream o = h.getOutputStream()) {
                o.write(new JSONObject().put("token", p.getString("code", "")).toString().getBytes(StandardCharsets.UTF_8));
            }
            int status = h.getResponseCode();
            if (status == 404) { p.edit().putString("err", "not_paired").apply(); return false; }
            if (status != 200) { p.edit().putString("err", "service").apply(); return false; }
            String body = read(h.getInputStream());
            new JSONObject(body); // must be valid
            p.edit().putString("json", body).putLong("at", System.currentTimeMillis()).putString("err", "").apply();
            return true;
        } catch (Exception e) {
            p.edit().putString("err", "network").apply();
            return false;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    private static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0 && b.size() < 512 * 1024) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }

    static Data load(Context c) {
        SharedPreferences p = prefs(c);
        String json = p.getString("json", "");
        if (json.isEmpty()) return null;
        try {
            JSONObject j = new JSONObject(json);
            Data d = new Data();
            d.fetchedAt = p.getLong("at", 0);
            JSONArray days = j.optJSONArray("days");
            if (days != null) for (int i = 0; i < days.length(); i++) {
                JSONObject x = days.getJSONObject(i);
                d.days.add(x.optString("date"));
                d.dayMeetings.add(x.optInt("meetings"));
            }
            if (!d.days.isEmpty()) d.today = d.days.get(0);
            JSONArray items = j.optJSONArray("items");
            if (items != null) for (int i = 0; i < items.length(); i++) {
                JSONObject x = items.getJSONObject(i);
                Item it = new Item();
                it.kind = x.optString("kind");
                it.day = x.optString("day");
                it.title = x.optString("title", "Meeting");
                it.url = x.optString("url", "");
                it.color = x.optString("color", "");
                it.prayer = x.optString("prayer", "");
                it.at = x.optLong("at");
                it.end = x.optLong("end", it.at + 1800000L);
                if (!it.url.startsWith("https://")) it.url = "";
                d.items.add(it);
            }
            JSONArray todos = j.optJSONArray("todos");
            if (todos != null) for (int i = 0; i < todos.length() && i < 30; i++) {
                JSONObject x = todos.getJSONObject(i);
                Todo t = new Todo();
                t.id = x.optString("id");
                t.title = x.optString("title", "To-do");
                t.due = x.optString("due", "");
                t.list = x.optString("list", "");
                t.at = x.optLong("at", 0);
                t.overdue = x.optBoolean("overdue", false);
                if (!t.title.isEmpty()) d.todos.add(t);
            }
            return d;
        } catch (Exception e) {
            return null;
        }
    }
}
