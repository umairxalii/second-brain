package io.github.umairxalii.secondbrain.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Today" widget: date + 7-day strip, an "Up next" card (with a Join button when the next meeting has a
 * link), and a scrolling list of today's personal to-dos, meetings and jamaat times (then tomorrow's). Data comes from this app; the widget redraws itself
 * around each event and whenever something changes.
 */
public class AgendaWidget extends AppWidgetProvider {
    static final String ACTION_TICK = "io.github.umairxalii.secondbrain.app.TICK";
    static final String ACTION_REFRESH = "io.github.umairxalii.secondbrain.app.REFRESH";
    private static final long STEP = 15 * 60_000L;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);
    private static final int[][] WEEK = {
            {R.id.w0, R.id.w0_l, R.id.w0_n, R.id.w0_dot}, {R.id.w1, R.id.w1_l, R.id.w1_n, R.id.w1_dot},
            {R.id.w2, R.id.w2_l, R.id.w2_n, R.id.w2_dot}, {R.id.w3, R.id.w3_l, R.id.w3_n, R.id.w3_dot},
            {R.id.w4, R.id.w4_l, R.id.w4_n, R.id.w4_dot}, {R.id.w5, R.id.w5_l, R.id.w5_n, R.id.w5_dot},
            {R.id.w6, R.id.w6_l, R.id.w6_n, R.id.w6_dot}};

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        drawAll(c);
        refreshIfStale(c, false);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) { drawAll(c); }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        String a = i.getAction();
        if (ACTION_TICK.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a) || Intent.ACTION_TIMEZONE_CHANGED.equals(a)) {
            drawAll(c);
            refreshIfStale(c, false);
        } else if (ACTION_REFRESH.equals(a)) {
            refreshIfStale(c, true);
        }
    }

    @Override
    public void onDisabled(Context c) {
        if (!anyWidgets(c)) ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).cancel(tickIntent(c));
    }

    /** All three widget kinds share one timer and one data copy; these are their classes. */
    static final Class<?>[] KINDS = {AgendaWidget.class, NamazWidget.class, MeetingsWidget.class};

    static boolean anyWidgets(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (Class<?> k : KINDS) if (m.getAppWidgetIds(new ComponentName(c, k)).length > 0) return true;
        return false;
    }

    /** Sync and calendar in the background (within the time a receiver is allowed), then redraw. */
    void refreshIfStale(Context c, boolean force) {
        final PendingResult done = goAsync();
        Widgets.refresh(c, force, () -> { if (done != null) done.finish(); });
    }

    static void update(Context c) { c.sendBroadcast(new Intent(c, AgendaWidget.class).setAction(ACTION_REFRESH)); }

    static void drawAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        if (!anyWidgets(c)) return;
        Agenda.Data d = Widgets.load();
        NamazWidget.draw(c, m, d);
        MeetingsWidget.draw(c, m, d);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, AgendaWidget.class));
        for (int id : ids) {
            Map<SizeF, RemoteViews> sizes = new HashMap<>();
            sizes.put(new SizeF(110f, 110f), build(c, d, R.layout.widget_small));
            sizes.put(new SizeF(250f, 210f), build(c, d, R.layout.widget_agenda));
            m.updateAppWidget(id, new RemoteViews(sizes));
        }
        scheduleNext(c, d);
    }

    // ---------- drawing ----------

    private static RemoteViews build(Context c, Agenda.Data d, int layout) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        ZoneId z = ZoneId.systemDefault();
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now(z);
        String todayS = today.toString();
        // card background: solid at the default setting (30), fading out below it
        int[] bg = both(c, R.color.w_bg);
        int ba = Math.round(Math.min(1f, Agenda.opacity(c) / (float) Agenda.OPACITY_DEFAULT) * 255);
        v.setColorStateList(android.R.id.background, "setBackgroundTintList", android.content.res.ColorStateList.valueOf((bg[0] & 0x00FFFFFF) | (ba << 24)),
                android.content.res.ColorStateList.valueOf((bg[1] & 0x00FFFFFF) | (ba << 24)));

        v.setTextViewText(R.id.date_wd, today.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH).toUpperCase(Locale.ENGLISH));
        v.setTextViewText(R.id.date_num, String.valueOf(today.getDayOfMonth()));
        v.setOnClickPendingIntent(R.id.date_box, openApp(c, "home", 1));

        if (layout == R.layout.widget_small) { day(v, c, d, today, z, now); return v; }

        // Up next: what's on now, else the next thing today or tomorrow
        Agenda.Item cur = null, next = null;
        for (Agenda.Item it : d.items) {
            if (!it.day.equals(todayS) && !it.day.equals(today.plusDays(1).toString())) continue;
            if (it.at <= now && now < it.end && cur == null) cur = it;
            if (it.at > now && next == null) next = it;
        }
        Agenda.Item h = cur != null ? cur : next;
        if (h == null) {
            hero(v, c, "TODAY", "All clear", "Nothing else today", both(c, R.color.accent), false);
            v.setOnClickPendingIntent(R.id.hero, openApp(c, "calendar", 3));
        } else {
            boolean tomorrow = !h.day.equals(todayS);
            String label = h == cur ? "NOW" : tomorrow ? "TOMORROW" : "UP NEXT";
            String title = h.isMeeting() ? h.title : h.title + " jamaat";
            String sub = h == cur
                    ? (h.isMeeting() ? "Until " + time(h.end, z) + (h.url.isEmpty() ? "" : " · Tap to join") : "Jamaat now")
                    : (tomorrow ? time(h.at, z) : relative(h.at - now) + " · " + time(h.at, z)) + (h.isMeeting() && !h.url.isEmpty() ? " · Video call" : "");
            hero(v, c, label, title, sub, color(c, h), h == cur);
            boolean joinable = h.isMeeting() && !h.url.isEmpty() && h.at - now < 15 * 60_000L;
            v.setOnClickPendingIntent(R.id.hero, joinable ? openUrl(c, h.url, 4) : openApp(c, h.isMeeting() ? "calendar" : "habits", 4));
            // a Join button whenever the next meeting has a link, however far off it is
            if (h.isMeeting() && !h.url.isEmpty()) { v.setViewVisibility(R.id.hero_join, View.VISIBLE); v.setOnClickPendingIntent(R.id.hero_join, openUrl(c, h.url, 5)); }
        }

        week(v, c, d, today);
        list(v, c, d.items, d.todos, todayS, now);
        v.setOnClickPendingIntent(R.id.refresh, refreshIntent(c));
        v.setOnClickPendingIntent(R.id.add, openApp(c, "capture", 6));
        return v;
    }

    /** Two-row card: the meetings still to come today. One fills the card; several become a list. Jamaat times are left to the Namaz widget. */
    private static void day(RemoteViews v, Context c, Agenda.Data d, LocalDate today, ZoneId z, long now) {
        String todayS = today.toString(), tomorrowS = today.plusDays(1).toString();
        List<Agenda.Item> left = new java.util.ArrayList<>();
        Agenda.Item tom = null;
        for (Agenda.Item it : d.items) {
            if (!it.isMeeting()) continue;
            if (it.day.equals(todayS) && it.end > now) left.add(it);
            if (it.day.equals(tomorrowS) && it.end > now && tom == null) tom = it;
        }
        int n = left.size();
        v.setTextViewText(R.id.day_count, n > 1 ? n + " meetings" : "");
        v.setViewVisibility(R.id.day_list, n > 1 ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.hero, n > 1 ? View.GONE : View.VISIBLE);
        v.setOnClickPendingIntent(R.id.hero, openApp(c, "calendar", 3));
        if (n == 0) {
            boolean setUp = tom == null && Cal.INSTANCE.getAccounts().isEmpty();
            hero(v, c, setUp ? "SET UP" : "TODAY", setUp ? "Connect Google Calendar" : "No more meetings",
                    setUp ? "Tap to see your meetings here" : tom == null ? "Nothing tomorrow either" : "Tomorrow " + time(tom.at, z) + " · " + tom.title, both(c, R.color.accent), false);
            return;
        }
        if (n == 1) {
            Agenda.Item it = left.get(0);
            boolean live = it.at <= now;
            hero(v, c, live ? "NOW" : "UP NEXT", it.title, when(it, z, now), color(c, it), live);
            if (!it.url.isEmpty()) { v.setViewVisibility(R.id.hero_join, View.VISIBLE); v.setOnClickPendingIntent(R.id.hero_join, openUrl(c, it.url, 5)); }
            return;
        }
        RemoteViews.RemoteCollectionItems.Builder b = new RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1);
        for (Agenda.Item it : left) {
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_meet_row);
            int[] ic = color(c, it);
            r.setColorInt(R.id.row_bar, "setColorFilter", ic[0], ic[1]);
            r.setTextViewText(R.id.row_title, it.title);
            r.setTextViewText(R.id.row_sub, when(it, z, now));
            r.setViewVisibility(R.id.row_join, it.url.isEmpty() ? View.GONE : View.VISIBLE);
            if (!it.url.isEmpty()) r.setOnClickFillInIntent(R.id.row_join, new Intent().setData(Uri.parse(it.url)));
            r.setOnClickFillInIntent(R.id.row, new Intent().setData(Uri.parse("sb:calendar")));
            b.addItem((it.at + it.title).hashCode() & 0x7fffffffL, r);
        }
        v.setRemoteAdapter(R.id.day_list, b.build());
        v.setPendingIntentTemplate(R.id.day_list, PendingIntent.getActivity(c, 20, new Intent(c, OpenActivity.class), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private static String when(Agenda.Item it, ZoneId z, long now) {
        if (it.at <= now) return "Now · until " + time(it.end, z);
        String t = time(it.at, z) + " – " + time(it.end, z);
        return it.at - now < 3600_000L ? relative(it.at - now) + " · " + time(it.at, z) : t;
    }

    private static void hero(RemoteViews v, Context c, String label, String title, String sub, int[] color, boolean live) {
        v.setTextViewText(R.id.hero_label, label);
        v.setColorInt(R.id.hero_label, "setTextColor", color[0], color[1]);
        v.setTextViewText(R.id.hero_title, title);
        v.setTextViewText(R.id.hero_sub, sub);
        v.setColorInt(R.id.hero_bar, "setColorFilter", color[0], color[1]);
        v.setViewVisibility(R.id.hero_live, live ? View.VISIBLE : View.GONE);
        v.setColorInt(R.id.hero_live, "setColorFilter", color[0], color[1]);
        v.setViewVisibility(R.id.hero_join, View.GONE);
    }

    private static void week(RemoteViews v, Context c, Agenda.Data d, LocalDate today) {
        for (int i = 0; i < 7; i++) {
            LocalDate day = today.plusDays(i);
            int[] w = WEEK[i];
            v.setTextViewText(w[1], day.getDayOfWeek().getDisplayName(TextStyle.NARROW, Locale.ENGLISH));
            v.setTextViewText(w[2], String.valueOf(day.getDayOfMonth()));
            int n = 0;
            if (d != null) { int k = d.days.indexOf(day.toString()); if (k >= 0) n = d.dayMeetings.get(k); }
            v.setViewVisibility(w[3], n > 0 && i > 0 ? View.VISIBLE : View.INVISIBLE);
            if (i == 0) {
                v.setInt(w[2], "setBackgroundResource", R.drawable.today_circle);
                v.setTextColor(w[2], Color.WHITE);
                { int[] ac = both(c, R.color.accent); v.setColorInt(w[1], "setTextColor", ac[0], ac[1]); }
            }
            v.setOnClickPendingIntent(w[0], openApp(c, "calendar", 10 + i));
        }
    }

    private static void list(RemoteViews v, Context c, List<Agenda.Item> items, List<Agenda.Todo> todos, String todayS, long now) {
        ZoneId z = ZoneId.systemDefault();
        RemoteViews.RemoteCollectionItems.Builder b = new RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(3);
        int firstUpcoming = -1, pos = 0;
        boolean tomorrowHeader = false;
        // personal to-dos first: overdue ones, then today's (timed ones show their time)
        if (!todos.isEmpty()) {
            RemoteViews hd = new RemoteViews(c.getPackageName(), R.layout.widget_row_header);
            hd.setTextViewText(R.id.row_header, "To-do · " + todos.size());
            b.addItem(-2, hd);
            pos++;
            int[] tc = both(c, R.color.todo);
            for (Agenda.Todo t : todos) {
                RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_todo_row);
                r.setOnClickFillInIntent(R.id.row_tick, new Intent().setData(Uri.parse("sbdone:" + t.id)));
                r.setContentDescription(R.id.row_tick, "Mark done: " + t.title);
                r.setTextViewText(R.id.row_time, t.at > 0 ? time(t.at, z) : t.overdue ? "Late" : "");
                r.setViewVisibility(R.id.row_time, t.at > 0 || t.overdue ? View.VISIBLE : View.GONE);
                r.setTextViewText(R.id.row_title, t.title);
                String list = t.list;
                r.setTextViewText(R.id.row_sub, t.overdue ? list + " · due " + t.due : list);
                if (t.overdue) r.setColorInt(R.id.row_sub, "setTextColor", tc[0], tc[1]);
                r.setOnClickFillInIntent(R.id.row, new Intent().setData(Uri.parse("sb:" + t.route)));
                b.addItem(("todo" + t.id).hashCode() & 0x7fffffffL, r);
                pos++;
            }
        }
        int todoRows = pos;
        for (Agenda.Item it : items) {
            boolean isToday = it.day.equals(todayS);
            if (!isToday && it.at < now) continue; // yesterday's leftovers
            if (!isToday && !tomorrowHeader) {
                RemoteViews hd = new RemoteViews(c.getPackageName(), R.layout.widget_row_header);
                hd.setTextViewText(R.id.row_header, "Tomorrow");
                b.addItem(-1, hd);
                tomorrowHeader = true;
                pos++;
            }
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.widget_row);
            boolean past = it.end <= now, live = it.at <= now && now < it.end;
            r.setTextViewText(R.id.row_time, time(it.at, z));
            r.setTextViewText(R.id.row_title, it.isMeeting() ? it.title : it.title + " jamaat");
            String sub = it.isMeeting()
                    ? (live ? "Now · until " + time(it.end, z) : "Until " + time(it.end, z)) + (it.url.isEmpty() ? "" : " · Video call")
                    : (live ? "Jamaat now" : "Jamaat");
            r.setTextViewText(R.id.row_sub, sub);
            int[] ic = color(c, it);
            if (live) r.setColorInt(R.id.row_sub, "setTextColor", ic[0], ic[1]);
            r.setColorInt(R.id.row_bar, "setColorFilter", ic[0], ic[1]);
            r.setFloat(R.id.row, "setAlpha", past ? 0.42f : 1f);
            r.setViewVisibility(R.id.row_video, it.isMeeting() && !it.url.isEmpty() ? View.VISIBLE : View.GONE);
            String target = it.isMeeting() && !it.url.isEmpty() && !past ? it.url : "sb:" + (it.isMeeting() ? "calendar" : "habits");
            r.setOnClickFillInIntent(R.id.row, new Intent().setData(Uri.parse(target)));
            b.addItem((it.kind + it.at + it.title).hashCode() & 0x7fffffffL, r);
            if (firstUpcoming < 0 && !past) firstUpcoming = pos;
            pos++;
        }
        v.setRemoteAdapter(R.id.list, b.build());
        v.setEmptyView(R.id.list, R.id.empty);
        v.setTextViewText(R.id.empty, "Nothing on today");
        v.setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(c, 20, new Intent(c, OpenActivity.class), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        // start the list at the first event that hasn't finished, keeping one finished one above it for context
        // (when there are to-dos, start at the top so they are seen first)
        if (firstUpcoming > 0 && todoRows == 0) v.setScrollPosition(R.id.list, Math.max(0, firstUpcoming - 1));
    }

    // ---------- helpers ----------

    /** Shade a glass tile/panel: black at the user's chosen opacity (+extra for the bigger panels), corners kept. */
    static void glass(RemoteViews v, int id, int pct) {
        int a = Math.round(Math.max(0, Math.min(100, pct)) * 2.55f);
        v.setColorStateList(id, "setBackgroundTintList", android.content.res.ColorStateList.valueOf(Color.argb(a, 0, 0, 0)));
    }

    /** A colour's light and dark versions, so the widget follows the phone's theme without waiting for a redraw. */
    static int[] both(Context c, int res) { return new int[]{shade(c, res, Configuration.UI_MODE_NIGHT_NO), shade(c, res, Configuration.UI_MODE_NIGHT_YES)}; }

    private static int shade(Context c, int res, int night) {
        Configuration f = new Configuration(c.getResources().getConfiguration());
        f.uiMode = (f.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
        return c.createConfigurationContext(f).getColor(res);
    }

    /** Google's darker calendar colours are hard to read on the dark card, so those are lifted towards white. */
    private static int lighter(int x) {
        if (Color.luminance(x) > 0.25f) return x;
        return Color.rgb(Math.round(Color.red(x) * 0.6f + 102), Math.round(Color.green(x) * 0.6f + 102), Math.round(Color.blue(x) * 0.6f + 102));
    }

    static int[] color(Context c, Agenda.Item it) {
        if (!it.isMeeting()) return both(c, R.color.namaz);
        try { if (it.color.matches("^#[0-9a-fA-F]{6}$")) { int x = Color.parseColor(it.color); return new int[]{x, lighter(x)}; } } catch (Exception ignored) { }
        return both(c, R.color.accent);
    }

    static String time(long ms, ZoneId z) { return TIME.format(Instant.ofEpochMilli(ms).atZone(z)); }

    static String relative(long ms) {
        long min = Math.max(0, Math.round(ms / 60000.0));
        if (min < 1) return "Now";
        if (min < 60) return "In " + min + " min";
        long h = min / 60, m = min % 60;
        return "In " + h + " h" + (m > 0 ? " " + m + " min" : "");
    }

    /** Opens a page of this app. */
    static Intent appIntent(Context c, String route) {
        return new Intent(c, MainActivity.class).setAction("widget").putExtra("route", route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    static PendingIntent openApp(Context c, String route, int req) {
        return PendingIntent.getActivity(c, 100 + req, appIntent(c, route), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static PendingIntent openUrl(Context c, String url, int req) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static PendingIntent refreshIntent(Context c) {
        return PendingIntent.getBroadcast(c, 30, new Intent(c, AgendaWidget.class).setAction(ACTION_REFRESH), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static PendingIntent tickIntent(Context c) {
        return PendingIntent.getBroadcast(c, 31, new Intent(c, AgendaWidget.class).setAction(ACTION_TICK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /**
     * Next redraw: right at each start/end and each jamaat time (so the namaz tile moves on to the next prayer the
     * moment the countdown hits zero), every minute when something starts within the hour (for "in 12 min"),
     * at midnight, else in 15 min. RTC alarms don't wake the phone; an overdue one runs as soon as the screen is on.
     */
    private static void scheduleNext(Context c, Agenda.Data d) {
        long now = System.currentTimeMillis();
        long next = now + STEP;
        if (d != null) for (Agenda.Item it : d.items) {
            if (it.at > now) next = Math.min(next, it.at);
            if (it.end > now) next = Math.min(next, it.end);
            if (it.at > now && it.at - now < 3600_000L) next = Math.min(next, now + 60_000L);
        }
        ZoneId z = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(z);
        for (java.time.LocalTime t : Agenda.jamaat(d).values()) for (int i = 0; i < 2; i++) {
            long at = today.plusDays(i).atTime(t).atZone(z).toInstant().toEpochMilli();
            if (at > now) next = Math.min(next, at);
        }
        long midnight = today.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli();
        next = Math.min(next, midnight + 1000);
        next = Math.max(next, now + 1000);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am.canScheduleExactAlarms()) am.setExact(AlarmManager.RTC, next, tickIntent(c));
        else am.setWindow(AlarmManager.RTC, next, 60_000L, tickIntent(c));
    }
}
