package io.github.umairxalii.secondbrain.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.icu.util.IslamicCalendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the widgets draw: filled from the app's own data on this phone (see Widgets.kt), plus the look settings. */
public final class Agenda {
    private Agenda() {}

    public static final class Item {
        String kind = "", day = "", title = "", url = "", color = "", prayer = "";
        long at, end;
        boolean isMeeting() { return "meet".equals(kind); }
    }

    /** A personal to-do or a My Day work task: shown at the top of the Today widget's list. */
    public static final class Todo {
        String id = "", title = "", due = "", list = "", route = "";
        long at;
        boolean overdue;
    }

    public static final class Data {
        List<String> days = new ArrayList<>();
        List<Integer> dayMeetings = new ArrayList<>();
        List<Item> items = new ArrayList<>();
        List<Todo> todos = new ArrayList<>();
    }

    static final String[][] PRAYERS = {{"fajr", "Fajr"}, {"dhuhr", "Dhuhr"}, {"asr", "Asr"}, {"maghrib", "Maghrib"}, {"isha", "Isha"}};
    private static final String[] HIJRI_MONTHS = {"Muharram", "Safar", "Rabi Awwal", "Rabi Thani", "Jum Awwal", "Jum Thani",
            "Rajab", "Shaban", "Ramadan", "Shawwal", "Dhul Qadah", "Dhul Hijjah"};

    /** Jamaat time of day per prayer (same every day). */
    static Map<String, LocalTime> jamaat(Data d) {
        Map<String, LocalTime> out = new LinkedHashMap<>();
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

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("agenda", Context.MODE_PRIVATE); }
}
