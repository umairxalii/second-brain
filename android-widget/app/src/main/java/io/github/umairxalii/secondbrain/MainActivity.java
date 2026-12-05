package io.github.umairxalii.secondbrain;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;

/** Set-up screen: shows whether the widget is connected, connects it, and adds it to the home screen. */
public class MainActivity extends Activity {
    private TextView status, statusSub;
    private Button connect, add, addMeet, addToday;
    private TextView hijri;
    private EditText place;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        statusSub = findViewById(R.id.status_sub);
        connect = findViewById(R.id.btn_connect);
        add = findViewById(R.id.btn_add);
        connect.setOnClickListener(v -> pasteCode());
        addMeet = findViewById(R.id.btn_add_meet);
        addToday = findViewById(R.id.btn_add_today);
        add.setOnClickListener(v -> addWidget(NamazWidget.class));
        addMeet.setOnClickListener(v -> addWidget(MeetingsWidget.class));
        addToday.setOnClickListener(v -> addWidget(AgendaWidget.class));
        place = findViewById(R.id.place);
        place.setText(Agenda.place(this));
        findViewById(R.id.btn_place).setOnClickListener(v -> savePlace());
        place.setOnEditorActionListener((t, a, e) -> { savePlace(); return false; });
        setupLook();
        hijri = findViewById(R.id.hijri);
        findViewById(R.id.hijri_minus).setOnClickListener(v -> moveHijri(-1));
        findViewById(R.id.hijri_plus).setOnClickListener(v -> moveHijri(1));
        findViewById(R.id.btn_open).setOnClickListener(v -> open(Agenda.APP + "#notifications"));
        handle(getIntent());
        paint();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handle(i);
        paint();
    }

    /** One-tap link from the app: sbwidget://pair?code=…&svc=… */
    private void handle(Intent i) {
        Uri u = i == null ? null : i.getData();
        if (u == null || !"sbwidget".equals(u.getScheme())) return;
        if (Agenda.pair(this, u.getQueryParameter("code"), u.getQueryParameter("svc"))) {
            Toast.makeText(this, R.string.connected_toast, Toast.LENGTH_SHORT).show();
            check();
        } else {
            Toast.makeText(this, R.string.bad_link, Toast.LENGTH_LONG).show();
        }
    }

    private void pasteCode() {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        CharSequence t = cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0 ? cm.getPrimaryClip().getItemAt(0).coerceToText(this) : null;
        if (t != null && Agenda.pairFromText(this, t.toString())) {
            Toast.makeText(this, R.string.connected_toast, Toast.LENGTH_SHORT).show();
            check();
        } else {
            Toast.makeText(this, R.string.paste_help, Toast.LENGTH_LONG).show();
        }
        paint();
    }

    /** Fetch once now so the status shows whether the code really works. */
    private void check() {
        statusSub.setText(R.string.checking);
        new Thread(() -> {
            boolean ok = Agenda.fetch(this);
            new Handler(Looper.getMainLooper()).post(() -> { AgendaWidget.drawAll(this); paint(); if (!ok) statusSub.setText(errorText()); });
        }).start();
    }

    private void paint() {
        boolean paired = Agenda.paired(this);
        boolean ok = paired && Agenda.prefs(this).getLong("at", 0) > 0;
        status.setText(ok ? R.string.status_on : paired ? R.string.status_paired : R.string.status_off);
        status.setCompoundDrawablesRelativeWithIntrinsicBounds(ok ? R.drawable.dot_on : R.drawable.dot_off, 0, 0, 0);
        statusSub.setText(ok ? getString(R.string.status_on_sub) : paired ? errorText() : getString(R.string.status_off_sub));
        connect.setText(paired ? R.string.reconnect : R.string.connect);
        add.setVisibility(ok ? View.VISIBLE : View.GONE);
        addMeet.setVisibility(ok ? View.VISIBLE : View.GONE);
        addToday.setVisibility(ok ? View.VISIBLE : View.GONE);
        int adj = Agenda.hijriAdjust(this);
        hijri.setText(Agenda.hijri(this, LocalDate.now(), true) + (adj == 0 ? "" : "  (" + (adj > 0 ? "+" : "") + adj + ")"));
    }

    private void savePlace() {
        Agenda.prefs(this).edit().putString("place", place.getText().toString().trim()).apply();
        place.clearFocus();
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(place.getWindowToken(), 0);
        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show();
        AgendaWidget.drawAll(this);
    }

    /** Background opacity slider with a live preview tile; widgets redraw when you let go. */
    private void setupLook() {
        View tile = findViewById(R.id.look_tile);
        TextView pct = findViewById(R.id.look_pct);
        SeekBar bar = findViewById(R.id.look_bar);
        int op = Agenda.opacity(this);
        bar.setProgress(op);
        showLook(tile, pct, op);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { showLook(tile, pct, p); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) {
                Agenda.prefs(MainActivity.this).edit().putInt("opacity", s.getProgress()).apply();
                AgendaWidget.drawAll(MainActivity.this);
            }
        });
    }

    private static void showLook(View tile, TextView pct, int p) {
        tile.setBackgroundTintList(ColorStateList.valueOf(Color.argb(Math.round(p * 2.55f), 0, 0, 0)));
        pct.setText(p + "%");
    }

    private void moveHijri(int by) {
        int adj = Math.max(-2, Math.min(2, Agenda.hijriAdjust(this) + by));
        Agenda.prefs(this).edit().putInt("hijri_adj", adj).apply();
        paint();
        AgendaWidget.drawAll(this);
    }

    private String errorText() {
        switch (Agenda.error(this)) {
            case "not_paired": return getString(R.string.err_not_paired);
            case "network": return getString(R.string.err_network);
            case "service": return getString(R.string.err_service);
            default: return getString(R.string.checking);
        }
    }

    private void addWidget(Class<?> kind) {
        AppWidgetManager m = getSystemService(AppWidgetManager.class);
        if (m != null && m.isRequestPinAppWidgetSupported()) m.requestPinAppWidget(new ComponentName(this, kind), null, null);
        else Toast.makeText(this, R.string.add_manually, Toast.LENGTH_LONG).show();
    }

    private void open(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
    }
}
