package io.github.umairxalii.secondbrain.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Namaz widget: date + Hijri date, your place, a live countdown and a tile with the next jamaat. It picks a layout
 * for whatever size it's given: just the tile (1x1), countdown + tile (2x1/3x1), the full bar (4x1),
 * a date block with a wide tile (2x2), or the bar plus all five jamaat times (4x2 and up).
 * Shares data, timer and refresh with {@link AgendaWidget}.
 */
public class NamazWidget extends AgendaWidget {
    private static final int[][] CHIPS = {{R.id.c0, R.id.c0_n, R.id.c0_t}, {R.id.c1, R.id.c1_n, R.id.c1_t},
            {R.id.c2, R.id.c2_n, R.id.c2_t}, {R.id.c3, R.id.c3_n, R.id.c3_t}, {R.id.c4, R.id.c4_n, R.id.c4_t}};

    static void draw(Context c, AppWidgetManager m, Agenda.Data d) {
        int[] ids = m.getAppWidgetIds(new ComponentName(c, NamazWidget.class));
        if (ids.length == 0) return;
        Map<SizeF, RemoteViews> sizes = new HashMap<>();
        sizes.put(new SizeF(40f, 40f), build(c, d, R.layout.namaz_tile));
        sizes.put(new SizeF(130f, 40f), build(c, d, R.layout.namaz_compact));
        sizes.put(new SizeF(230f, 40f), build(c, d, R.layout.namaz_wide));
        sizes.put(new SizeF(130f, 115f), build(c, d, R.layout.namaz_square));
        sizes.put(new SizeF(230f, 115f), snug(c, build(c, d, R.layout.namaz_tall)));
        sizes.put(new SizeF(230f, 150f), build(c, d, R.layout.namaz_tall));
        for (int id : ids) m.updateAppWidget(id, new RemoteViews(sizes));
    }

    /** The full layout needs about 145dp; on shorter two-row cells, tighten the gaps so the five times aren't cut off. */
    private static RemoteViews snug(Context c, RemoteViews v) {
        float dp = c.getResources().getDisplayMetrics().density;
        int two = Math.round(2 * dp), three = Math.round(3 * dp), five = Math.round(5 * dp), six = Math.round(6 * dp), ten = Math.round(10 * dp);
        v.setViewPadding(R.id.n_root, six, two, six, two);
        v.setViewPadding(R.id.n_tile, ten, five, ten, five);
        v.setViewPadding(R.id.n_chips, two, two, two, two);
        v.setViewLayoutMargin(R.id.n_chips, RemoteViews.MARGIN_TOP, 5, android.util.TypedValue.COMPLEX_UNIT_DIP);
        for (int[] ch : CHIPS) v.setViewPadding(ch[0], 0, three, 0, three);
        return v;
    }

    private static RemoteViews build(Context c, Agenda.Data d, int layout) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        ZoneId z = ZoneId.systemDefault();
        long now = System.currentTimeMillis();
        LocalDate today = LocalDate.now(z);
        DateTimeFormatter hm = DateTimeFormatter.ofPattern(DateFormat.is24HourFormat(c) ? "H:mm" : "h:mm", Locale.ENGLISH);
        int op = Agenda.opacity(c);
        glass(v, R.id.n_tile, op);
        if (layout == R.layout.namaz_tall) glass(v, R.id.n_chips, op);
        if (layout == R.layout.namaz_wide || layout == R.layout.namaz_tall || layout == R.layout.namaz_square) { glass(v, R.id.n_ic1, op); glass(v, R.id.n_ic2, op); }

        // date lines
        String day = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH).format(today);
        String hijri = Agenda.hijri(c, today, false);
        if (layout == R.layout.namaz_compact) v.setTextViewText(R.id.n_date, hijri);
        else if (layout == R.layout.namaz_square) { v.setTextViewText(R.id.n_date, day); v.setTextViewText(R.id.n_hijri, Agenda.hijri(c, today, true)); }
        else if (layout != R.layout.namaz_tile) v.setTextViewText(R.id.n_date, day + " • " + hijri);
        if (layout == R.layout.namaz_wide || layout == R.layout.namaz_tall || layout == R.layout.namaz_square) {
            String place = Agenda.place(c);
            v.setTextViewText(R.id.n_place, place);
            v.setViewVisibility(R.id.n_place_row, place.isEmpty() ? View.GONE : View.VISIBLE);
        }

        Map<String, LocalTime> times = Agenda.jamaat(d);
        if (times.isEmpty()) {
            v.setTextViewText(R.id.n_name, "Set times");
            v.setTextViewText(R.id.n_time, "—");
            v.setViewVisibility(R.id.n_count, View.GONE);
            if (layout == R.layout.namaz_tall) for (int[] ch : CHIPS) v.setTextViewText(ch[2], "—");
            v.setOnClickPendingIntent(R.id.n_root, openApp(c, "habits", 41));
            return v;
        }

        // next jamaat: the first one still ahead today, else tomorrow's first
        String nextKey = null, nextName = null;
        long nextAt = 0;
        for (int day2 = 0; day2 < 2 && nextKey == null; day2++) {
            for (String[] p : Agenda.PRAYERS) {
                LocalTime t = times.get(p[0]);
                if (t == null) continue;
                long at = today.plusDays(day2).atTime(t).atZone(z).toInstant().toEpochMilli();
                if (at > now) { nextKey = p[0]; nextName = p[1]; nextAt = at; break; }
            }
        }
        if (nextKey == null) return v; // can't happen: times isn't empty

        v.setTextViewText(R.id.n_name, nextName);
        v.setTextViewText(R.id.n_time, hm.format(times.get(nextKey)));
        v.setViewVisibility(R.id.n_count, View.VISIBLE);
        v.setChronometer(R.id.n_count, SystemClock.elapsedRealtime() + (nextAt - now),
                layout == R.layout.namaz_tile || layout == R.layout.namaz_square ? "in %s" : null, true);
        v.setChronometerCountDown(R.id.n_count, true);

        if (layout == R.layout.namaz_tall) {
            for (int i = 0; i < CHIPS.length; i++) {
                String[] p = Agenda.PRAYERS[i];
                LocalTime t = times.get(p[0]);
                boolean isNext = p[0].equals(nextKey);
                boolean past = t != null && !isNext && today.atTime(t).atZone(z).toInstant().toEpochMilli() <= now;
                v.setTextViewText(CHIPS[i][1], p[1]);
                v.setTextViewText(CHIPS[i][2], t == null ? "—" : hm.format(t));
                v.setInt(CHIPS[i][0], "setBackgroundResource", isNext ? R.drawable.glass_hi : R.drawable.glass_none);
                v.setFloat(CHIPS[i][0], "setAlpha", past ? 0.5f : 1f);
            }
        }
        v.setOnClickPendingIntent(R.id.n_root, openApp(c, "habits", 41));
        return v;
    }
}
