package io.github.umairxalii.secondbrain.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Home-screen widgets, drawn from the app's own data: no pairing, and they work offline. */
object Widgets {
    private const val STALE = 30 * 60000L; private var last = 0L
    /** Jamaat times, meetings (today and tomorrow), and to-dos plus My Day tasks that are still open. */
    @JvmStatic fun load(): Agenda.Data { val d = Agenda.Data(); val t = today()
        for (i in 0..6) { val x = addDays(t, i); d.days.add(x); d.dayMeetings.add(Cal.on(x).count { !it.allDay && it.me != "declined" }) }
        for (i in 0..1) { val x = addDays(t, i); jamaat().forEach { (k, l, m) -> d.items.add(Agenda.Item().apply { kind = "namaz"; day = x; title = l; prayer = k; at = atMs(x, pad(m / 60) + ":" + pad(m % 60)); end = at + 20 * 60000L }) }
            Cal.on(x).filter { !it.allDay && it.me != "declined" }.forEach { e -> d.items.add(Agenda.Item().apply { kind = "meet"; day = x; title = e.title; url = e.meet; color = e.color; at = e.start; end = e.end }) } }
        d.items.sortBy { it.at }
        fun add(x: org.json.JSONObject, list: String, route: String, day: String) = d.todos.add(Agenda.Todo().apply { id = x.id; title = x.title.ifEmpty { "Untitled" }; this.list = list; this.route = route; overdue = day.isNotEmpty() && day < t; due = fmtDate(day); at = if (!overdue && day == t && toMin(x.s("at")) != null) atMs(t, x.s("at")) else 0 })
        live("todo").filter { it.s("status") != "done" && it.s("due").isNotEmpty() && it.s("due") <= t }.sortedBy { it.s("due") + it.s("at").ifEmpty { "99" } }.take(25).forEach { add(it, PT_LISTS[it.s("list")] ?: "Home", "personal", it.s("due")) }
        myDay(t).filter { it.s("status") != "done" }.take(25).forEach { add(it, nameOf(coOf(it)).ifEmpty { "Work" }, "item:" + it.id, it.s("due")) }
        return d }
    fun draw(c: Context) = runCatching { AgendaWidget.drawAll(c) }.onFailure { android.util.Log.e("SecondBrain", "widgets", it) }
    /** Brings in changes from the PC and new meetings, at most every half hour unless asked. */
    @JvmStatic fun refresh(c: Context, force: Boolean, done: Runnable) { val now = System.currentTimeMillis(); if (!force && now - last < STALE) { done.run(); return }; last = now
        appScope.launch { try { withTimeoutOrNull(8500) { launch { Sync.run() }; launch { Cal.load() } }; Store.saveNow(); draw(c) } finally { done.run() } } }
    @JvmStatic fun tick(c: Context, id: String) { val x = Store.get(id) ?: return; if (x.s("status") == "done") return; if (x.kind == "todo") todoDone(x, x.s("due")) else if (x.kind == "task") setField(x, "status", "done") else return
        draw(c); appScope.launch { Store.saveNow(); Sync.run() } }
}

@Composable fun WidgetsScreen() { Store.rev; val c = LocalContext.current; val p = Agenda.prefs(c); var op by remember { mutableFloatStateOf(Agenda.opacity(c).toFloat()) }; var adj by remember { mutableIntStateOf(Agenda.hijriAdjust(c)) }
    fun add(k: Class<*>) { val m = c.getSystemService(AppWidgetManager::class.java); if (m == null || !m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(c, k), null, null)) Nav.say("Long-press your home screen → Widgets → Second Brain") }
    Page("Widgets", "They use what’s already on this phone, so there is no code to paste. Resize any widget and it rearranges itself.") {
        one { Line("Today", "Two rows high: today’s upcoming meetings. Taller: also to-dos you can tick off, jamaat times and a + to capture", icon = Icons.Outlined.Today, end = { Btn("Add", primary = true) { add(AgendaWidget::class.java) } }) }
        one { Line("Namaz times", "One row: Hijri date, place and a live countdown to the next jamaat. Two rows: all five times too", icon = Icons.Outlined.WbTwilight, end = { Btn("Add", primary = true) { add(NamazWidget::class.java) } }) }
        one { Line("Meetings", "Today and tomorrow, with one-tap join", icon = Icons.Outlined.VideoCall, end = { Btn("Add", primary = true) { add(MeetingsWidget::class.java) } }) }
        one { CardBox { Bold("Background"); Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Color(0xFF5B7DB1), Color(0xFFD9A57C)))), Alignment.Center) { Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = op / 100f)).padding(22.dp, 12.dp)) { Text("Asr  4:15", color = Color.White, fontWeight = FontWeight.SemiBold) } }
            Slider(op, { op = it }, valueRange = 0f..100f, onValueChangeFinished = { p.edit().putInt("opacity", op.toInt()).apply(); Widgets.draw(c) }); Hint("${op.toInt()}% · left shows more wallpaper, right is easier to read") } }
        one { CardBox { Bold("Namaz widget"); Saved("place", Agenda.place(c), "Place shown, e.g. your town") { v -> p.edit().putString("place", v.trim()).apply(); Widgets.draw(c) }
            Row(verticalAlignment = Alignment.CenterVertically) { fun move(by: Int) { adj = (adj + by).coerceIn(-2, 2); p.edit().putInt("hijri_adj", adj).commit(); Widgets.draw(c) }; Column(Modifier.weight(1f)) { Text(remember(adj) { Agenda.hijri(c, LocalDate.now(), true) }); Hint("Change if it’s a day off from the local moon sighting") }; IconBtn(Icons.Outlined.Remove, "One day earlier", on = adj > -2) { move(-1) }; IconBtn(Icons.Outlined.Add, "One day later", on = adj < 2) { move(1) } } } }
        one { Hint("Using the older Second Brain Widget app? Once these are on your home screen, you can uninstall it.") } } }
