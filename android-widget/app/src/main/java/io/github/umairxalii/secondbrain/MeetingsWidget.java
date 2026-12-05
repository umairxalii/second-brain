package io.github.umairxalii.secondbrain;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.format.DateFormat;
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
 * Meetings widget (Google Calendar meetings only), in the same glass-on-wallpaper style as the Namaz widget.
 * Sizes: the next meeting as one bar (2x1/3x1), date + bar (4x1), an "Up next" card (2x2),
 * header + scrolling list of today and tomorrow (4x2), and the same with a week strip (4x3 and up).
 */
public class MeetingsWidget extends AgendaWidget {
    private static final int[][] WEEK = {
            {R.id.w0, R.id.w0_l, R.id.w0_n, R.id.w0_dot}, {R.id.w1, R.id.w1_l, R.id.w1_n, R.id.w1_dot},
            {R.id.w2, R.id.w2_l, R.id.w2_n, R.id.w2_dot}, {R.id.w3, R.id.w3_l, R.id.w3_n, R.id.w3_dot},
            {R.id.w4, R.id.w4_l, R.id.w4_n, R.id.w4_dot}, {R.id.w5, R.id.w5_l, R.id.w5_n, R.id.w5_dot},
            {R.id.w6, R.id.w6_l, R.id.w6_n, R.id.w6_dot}};

    static void draw(Context c, AppWidgetManager m, Agenda.Data d) {
        int[] ids = m.getAppWidgetIds(new ComponentName(c, MeetingsWidget.class));
        if (ids.length == 0) return;
        Map<SizeF, RemoteViews> sizes = new HashMap<>();
        sizes.put(new SizeF(110f, 40f), build(c, d, R.layout.meet_line_s));
        sizes.put(new SizeF(240f, 40f), build(c, d, R.layout.meet_line));
        sizes.put(new SizeF(110f, 110f), build(c, d, R.layout.meet_card));
        sizes.put(new SizeF(240f, 140f), build(c, d, R.layout.meet_list));
        sizes.put(new SizeF(240f, 250f), build(c, d, R.layout.meet_full));
        for (int id : ids) m.updateAppWidget(id, new RemoteViews(sizes));
    }

    private static boolean isList(int layout) { return layout == R.layout.meet_list || layout == R.layout.meet_full; }

    private static RemoteViews build(Context c, Agenda.Data d, int layout) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        ZoneId z = ZoneId.systemDefault();
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now(z);
        String todayS = today.toString(), tomorrowS = today.plusDays(1).toString();
        DateTimeFormatter tf = DateTimeFormatter.ofPattern(DateFormat.is24HourFormat(c) ? "H:mm" : "h:mm a", Locale.ENGLISH);
        int op = Agenda.opacity(c);
        if (isList(layout)) glass(v, R.id.m_panel, op + 6); else glass(v, R.id.m_next, layout == R.layout.meet_card ? op + 6 : op);
        if (layout == R.layout.meet_full) glass(v, R.id.m_week, op);

        List<Agenda.Item> meets = new ArrayList<>();
        if (d != null) for (Agenda.Item it : d.items) if (it.isMeeting() && (it.day.equals(todayS) || it.day.equals(tomorrowS))) meets.add(it);
        int todayCount = 0, leftToday = 0;
        for (Agenda.Item it : meets) if (it.day.equals(todayS)) { todayCount++; if (it.end > now) leftToday++; }

        if (layout == R.layout.meet_line) {
            v.setTextViewText(R.id.m_wd, today.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH).toUpperCase(Locale.ENGLISH));
            v.setTextViewText(R.id.m_day, String.valueOf(today.getDayOfMonth()));
            v.setOnClickPendingIntent(R.id.m_date, openApp(c, "#calendar", 50));
        }

        if (isList(layout)) {
            v.setTextViewText(R.id.m_head_t, "Meetings");
            String sub = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH).format(today);
            if (d != null) sub += " · " + (todayCount == 0 ? "none today" : todayCount + " today");
            v.setTextViewText(R.id.m_head_s, sub);
            v.setOnClickPendingIntent(R.id.m_head, openApp(c, "#calendar", 51));
            v.setOnClickPendingIntent(R.id.m_refresh, refreshIntent(c));
            if (layout == R.layout.meet_full) week(v, c, d, today);
            list(v, c, meets, todayS, now, tf, !Agenda.paired(c) ? "Not connected yet" : d == null ? "Loading…" : "No meetings today or tomorrow");
            if (!Agenda.paired(c)) v.setOnClickPendingIntent(R.id.m_empty, setupIntent(c));
            return v;
        }

        // one-meeting layouts: what's on now, else the next one
        if (!Agenda.paired(c) || d == null) {
            next(v, layout, "SET UP", Agenda.paired(c) ? "Loading meetings…" : "Connect your widget", Agenda.paired(c) ? "One moment" : "Tap to set up", "", Color.WHITE, false);
            v.setOnClickPendingIntent(R.id.m_next, Agenda.paired(c) ? refreshIntent(c) : setupIntent(c));
            return v;
        }
        Agenda.Item cur = null, nxt = null;
        for (Agenda.Item it : meets) {
            if (it.at <= now && now < it.end && cur == null) cur = it;
            if (it.at > now && nxt == null) nxt = it;
        }
        Agenda.Item h = cur != null ? cur : nxt;
        if (h == null) {
            next(v, layout, "TODAY", "No more meetings", todayCount > 0 ? "All " + todayCount + " done for today" : "Nothing on today or tomorrow", "", Color.WHITE, false);
            v.setOnClickPendingIntent(R.id.m_next, openApp(c, "#calendar", 52));
            return v;
        }
        boolean live = h == cur, tomorrow = h.day.equals(tomorrowS);
        String label = live ? "NOW" : tomorrow ? "TOMORROW" : "UP NEXT";
        String range = tf.format(Instant.ofEpochMilli(h.at).atZone(z)) + " – " + tf.format(Instant.ofEpochMilli(h.end).atZone(z));
        String when = live ? "ends " + relative(h.end - now).toLowerCase(Locale.ENGLISH) : tomorrow ? "Tomorrow" : relative(h.at - now).toLowerCase(Locale.ENGLISH);
        int more = leftToday - (h.day.equals(todayS) ? 1 : 0);
        boolean joinable = !h.url.isEmpty() && (live || h.at - now < 15 * 60_000L);
        String sub, extra;
        if (layout == R.layout.meet_card) {
            sub = range;
            extra = when.substring(0, 1).toUpperCase(Locale.ENGLISH) + when.substring(1) + (more > 0 && !joinable ? " · " + more + " more" : "");
        } else {
            sub = (live ? "Now · " + when : tomorrow ? "Tomorrow · " + tf.format(Instant.ofEpochMilli(h.at).atZone(z))
                    : tf.format(Instant.ofEpochMilli(h.at).atZone(z)) + " · " + when);
            extra = "";
        }
        next(v, layout, label, h.title, sub, extra, color(c, h), joinable);
        if (joinable) v.setOnClickPendingIntent(R.id.m_join, openUrl(c, h.url, 53));
        v.setOnClickPendingIntent(R.id.m_next, joinable ? openUrl(c, h.url, 54) : openApp(c, "#calendar", 54));
        return v;
    }

    private static void next(RemoteViews v, int layout, String label, String title, String sub, String extra, int color, boolean join) {
        v.setTextViewText(R.id.m_title, title);
        v.setTextViewText(R.id.m_sub, sub);
        v.setInt(R.id.m_bar, "setColorFilter", color);
        v.setViewVisibility(R.id.m_join, join ? View.VISIBLE : View.GONE);
        if (layout == R.layout.meet_card) {
            v.setTextViewText(R.id.m_label, label);
            v.setTextColor(R.id.m_label, label.equals("NOW") ? Color.parseColor("#FF6961") : Color.parseColor("#64D2FF"));
            v.setTextViewText(R.id.m_more, extra);
        }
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
            if (i == 0) v.setInt(w[2], "setBackgroundResource", R.drawable.today_circle_w);
            v.setOnClickPendingIntent(w[0], openApp(c, "#calendar", 60 + i));
        }
    }

    private static void list(RemoteViews v, Context c, List<Agenda.Item> items, String todayS, long now, DateTimeFormatter tf, String empty) {
        ZoneId z = ZoneId.systemDefault();
        RemoteViews.RemoteCollectionItems.Builder b = new RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(2);
        int firstUpcoming = -1, pos = 0;
        boolean tomorrowHeader = false;
        for (Agenda.Item it : items) {
            boolean isToday = it.day.equals(todayS);
            if (!isToday && !tomorrowHeader) {
                RemoteViews hd = new RemoteViews(c.getPackageName(), R.layout.meet_row_header);
                hd.setTextViewText(R.id.r_header, "Tomorrow");
                b.addItem(-1, hd);
                tomorrowHeader = true;
                pos++;
            }
            RemoteViews r = new RemoteViews(c.getPackageName(), R.layout.meet_row);
            boolean past = it.end <= now, live = it.at <= now && now < it.end;
            r.setTextViewText(R.id.r_start, tf.format(Instant.ofEpochMilli(it.at).atZone(z)));
            r.setTextViewText(R.id.r_end, tf.format(Instant.ofEpochMilli(it.end).atZone(z)));
            r.setTextViewText(R.id.r_title, it.title);
            String sub = live ? "Now · ends " + relative(it.end - now).toLowerCase(Locale.ENGLISH)
                    : past ? "Done" : isToday ? relative(it.at - now) : "Tomorrow";
            if (!it.url.isEmpty() && !past) sub += live || it.at - now < 15 * 60_000L ? " · Tap to join" : " · Video call";
            r.setTextViewText(R.id.r_sub, sub);
            if (live) r.setTextColor(R.id.r_sub, Color.parseColor("#FF6961"));
            r.setInt(R.id.r_bar, "setColorFilter", color(c, it));
            r.setFloat(R.id.r_row, "setAlpha", past ? 0.45f : 1f);
            r.setViewVisibility(R.id.r_video, !it.url.isEmpty() && !past ? View.VISIBLE : View.GONE);
            String target = !it.url.isEmpty() && !past ? it.url : Agenda.APP + "#calendar";
            r.setOnClickFillInIntent(R.id.r_row, new Intent().setData(Uri.parse(target)));
            b.addItem((it.kind + it.at + it.title).hashCode() & 0x7fffffffL, r);
            if (firstUpcoming < 0 && !past) firstUpcoming = pos;
            pos++;
        }
        v.setRemoteAdapter(R.id.m_list, b.build());
        v.setEmptyView(R.id.m_list, R.id.m_empty);
        v.setTextViewText(R.id.m_empty, empty);
        v.setPendingIntentTemplate(R.id.m_list, PendingIntent.getActivity(c, 70, new Intent(c, OpenActivity.class), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        if (firstUpcoming > 0) v.setScrollPosition(R.id.m_list, Math.max(0, firstUpcoming - 1));
    }

    private static PendingIntent setupIntent(Context c) {
        return PendingIntent.getActivity(c, 71, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
