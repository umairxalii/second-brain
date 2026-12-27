package io.github.umairxalii.secondbrain.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

data class Rem(val id: String, val at: Long, val title: String, val body: String, val kind: String, val route: String, val item: String = "", val date: String = "", val url: String = "")

/** Reminders are worked out on the phone and set as alarms, so they arrive without the internet. */
object Reminders {
    private lateinit var ctx: Context; private var job: Job? = null
    private val prefs get() = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    var enabled: Boolean get() = prefs.getBoolean("on", false); set(v) { prefs.edit().putBoolean("on", v).putLong("since", Clock.ms()).apply(); schedule() }
    fun init(c: Context) { ctx = c.applicationContext; ctx.getSystemService(NotificationManager::class.java).run { listOf("namaz" to "Namaz", "meet" to "Meetings", "todo" to "To-dos and study", "check" to "Check-ins", "food" to "Food log").forEach { (k, l) -> createNotificationChannel(NotificationChannel(k, l, NotificationManager.IMPORTANCE_HIGH)) } } }
    private const val LATE = 45 * 60000L
    fun soon() { if (!::ctx.isInitialized) return; job?.cancel(); job = appScope.launch { delay(800); schedule(); Widgets.draw(ctx) } }

    /** late: how long after its time a reminder may still be shown, because battery saving can delay alarms. */
    fun plan(days: Int = 3, late: Long = 60000): List<Rem> { val out = ArrayList<Rem>(); val now = Clock.ms(); val end = now + days * 86400000L; val s = nset(); val t = today()
        for (i in 0..days) { val d = addDays(t, i)
            if (s.o("namaz").b("on")) jamaat().forEach { (k, l, m) -> val lead = s.o("namaz").n("lead").toInt(); if (hGet(d)?.o("prayers")?.s(k).isNullOrEmpty()) out += Rem("nz-$k-$d", atMs(d, pad(m / 60) + ":" + pad(m % 60)) - lead * 60000L, "$l jamaat" + if (lead > 0) " in $lead min" else "", "at " + fmtClock(m), "namaz", "habits", k, d) }
            val o = s.o("office"); val wd = day(d)!!.dayOfWeek.value
            if (o.b("on") && o.optJSONArray("days")?.let { a -> (0 until a.length()).any { a.optInt(it) == wd } } == true) s.list("checks").filter { it.b("on") && toMin(it.s("at")) != null }.forEach { c -> val out2 = c.s("type") == "out"; out += Rem("ck-${c.id}-$d", atMs(d, c.s("at")), "${c.s("name").ifEmpty { "Work" }}: check ${if (out2) "out" else "in"}", c.s("msg"), "check", "myday", url = c.s("url")) }
            if (s.o("food").b("on")) { val at = s.o("food").s("at").takeIf { toMin(it) != null } ?: "21:30"; val (ft, fb) = foodRemCopy(d); out += Rem("fd-$d-$at", atMs(d, at), ft, fb, "food", "food", "food-$d", d) } }
        if (s.o("meet").b("on")) Cal.meetings().forEach { e -> val lead = s.o("meet").n("lead").toInt(); if (lead > 0) out += Rem("mt-${e.key}-l", e.start - lead * 60000L, e.title, "in $lead min · " + fmtClock(hmOf(e.start)), "meet", "calendar", url = e.meet); if (lead == 0 || s.o("meet").b("start")) out += Rem("mt-${e.key}-s", e.start, e.title, "starting now", "meet", "calendar", url = e.meet) }
        live("todo").filter { it.s("status") != "done" && it.s("due").isNotEmpty() && toMin(it.s("at")) != null }.forEach { it0 -> var d = it0.s("due"); val sub = (PT_LISTS[it0.s("list")] ?: "Home") + repLabel(it0.s("rep")).let { r -> if (it0.s("rep").isEmpty()) "" else " · $r" }; val ti = it0.title.ifEmpty { "To-do" }
            for (i in 0 until 40) { val at = atMs(d, it0.s("at")); if (at > end + 8 * 86400000L) break; out += Rem("td-${it0.id}-$d", at, ti, sub, "todo", "personal", it0.id, d); val e = it0.n("early").toInt(); if (e > 0) out += Rem("td-${it0.id}-${d}e", at - e * 86400000L, ti, "In $e day" + if (e == 1) "" else "s", "todo", "personal", it0.id, d); if (it0.s("rep").isEmpty()) break; d = ptNext(d, it0.s("rep"), it0.n("dom").toInt()); if (d.isEmpty()) break } }
        openTasks().filter { it.s("due").isNotEmpty() && toMin(it.s("at")) != null }.forEach { out += Rem("tk-${it.id}-${it.s("due")}", atMs(it.s("due"), it.s("at")), it.title, nameOf(coOf(it)).ifEmpty { "Task" }, "todo", "item:" + it.id) }
        if (s.o("study").b("on")) { val at = s.o("study").s("at").takeIf { toMin(it) != null } ?: "11:30"; studyAll().filter { it.s("status") != "done" }.forEach { x -> var d = maxOf(x.s("open"), t); while (d <= x.s("due") && atMs(d, at) <= end) { val ms = atMs(d, at); val left = daysBetween(d, x.s("due")); if (ms <= stEnd(x)) out += Rem("st-${x.id}-$d", ms, (if (left == 0) "Last day: " else if (d == x.s("open")) "${ST_KIND[x.s("type")] ?: "Assignment"} opens today: " else "${ST_KIND[x.s("type")] ?: "Assignment"} open: ") + stName(x), "Due " + shortDate(x.s("due")) + if (left > 0) " · $left day${if (left == 1) "" else "s"} left" else "", "todo", "study", x.id, d); d = addDays(d, 1) } } }
        val since = prefs.getLong("since", 0); return out.filter { it.at > now - (if (it.kind == "namaz" || it.kind == "meet") minOf(late, 20 * 60000L) else late) && it.at >= since && it.at <= end }.sortedBy { it.at }.distinctBy { it.id }.take(300) }

    /** Only the next one is set as an alarm; when it fires, the one after it is set. */
    fun schedule() { val am = ctx.getSystemService(AlarmManager::class.java); val pi = PendingIntent.getBroadcast(ctx, 1, Intent(ctx, AlarmReceiver::class.java).setAction("tick"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (!enabled) { am.cancel(pi); return }; val shown = shown(); val snoozed = snoozes().map { it.at }.minOrNull(); val next = listOfNotNull(plan(late = LATE).firstOrNull { it.id !in shown }?.at, snoozed).minOrNull() ?: (System.currentTimeMillis() + 12 * 3600000L)
        val at = maxOf(minOf(next, System.currentTimeMillis() + 12 * 3600000L), System.currentTimeMillis() + 500) // at least twice a day, to look further ahead
        if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
    private fun shown() = runCatching { JSONArray(prefs.getString("shown", "[]")).strs() }.getOrDefault(emptyList())
    private fun snoozes() = runCatching { JSONArray(prefs.getString("snooze", "[]")).objs().map { Rem(it.id, it.l("at"), it.title, it.s("body"), it.s("kind"), it.s("route"), it.s("item"), it.s("date"), it.s("url")) } }.getOrDefault(emptyList())
    private fun saveSnoozes(l: List<Rem>) = prefs.edit().putString("snooze", ja(l.map { jo("id" to it.id, "at" to it.at, "title" to it.title, "body" to it.body, "kind" to it.kind, "route" to it.route, "item" to it.item, "date" to it.date, "url" to it.url) }).toString()).apply()
    fun fire() { if (!enabled) return; val now = System.currentTimeMillis(); val sh = shown(); val due = plan(late = LATE).filter { it.at <= now + 1000 && it.id !in sh }; val (sn, keep) = snoozes().partition { it.at <= now + 1000 }; saveSnoozes(keep)
        (due + sn).forEach { show(it) }; prefs.edit().putString("shown", ja((sh + due.map { it.id }).takeLast(400)).toString()).apply(); schedule() }
    private fun act(r: Rem, a: String) = PendingIntent.getBroadcast(ctx, (r.id + a).hashCode(), Intent(ctx, AlarmReceiver::class.java).setAction(a).putExtra("id", r.id).putExtra("item", r.item).putExtra("date", r.date).putExtra("title", r.title).putExtra("body", r.body).putExtra("kind", r.kind).putExtra("route", r.route).putExtra("url", r.url), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun show(r: Rem) { val open = PendingIntent.getActivity(ctx, r.id.hashCode(), Intent(ctx, MainActivity::class.java).putExtra("route", r.route).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(ctx, r.kind).setSmallIcon(R.drawable.ic_note).setContentTitle(r.title).setContentText(r.body).setContentIntent(open).setAutoCancel(true).setWhen(r.at).setShowWhen(true).setCategory(Notification.CATEGORY_REMINDER)
        fun add(l: String, p: PendingIntent) = b.addAction(Notification.Action.Builder(null, l, p).build())
        when { r.kind == "namaz" -> { add("Masjid", act(r, "masjid")); add("Home", act(r, "home")) }; r.kind == "food" -> { add("Log food", open); add("Snooze 1 hr", act(r, "snooze")) }; r.kind == "todo" -> { if (r.item.isNotEmpty()) add("Done", act(r, "done")); add("Snooze 1 hr", act(r, "snooze")) }
            r.url.startsWith("https://") -> add(if (r.kind == "meet") "Join" else "Open chat", PendingIntent.getActivity(ctx, r.url.hashCode(), Intent(Intent.ACTION_VIEW, Uri.parse(r.url)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)) }
        ctx.getSystemService(NotificationManager::class.java).notify(r.id.hashCode(), b.build()) }
    fun test() = show(Rem("test", System.currentTimeMillis(), "Reminders are working", "This is how they will look.", "todo", "home"))
    fun action(i: Intent) { val id = i.getStringExtra("id") ?: return; val item = i.getStringExtra("item") ?: ""; val d = i.getStringExtra("date") ?: ""
        when (i.action) { "masjid", "home" -> if (hGet(d)?.o("prayers")?.s(item).isNullOrEmpty()) hEdit(d) { o("prayers").put(item, i.action) }
            "done" -> Store.get(item)?.let { x -> if (x.s("status") != "done") { if (x.kind == "todo") todoDone(x, d) else Store.edit(item) { put("status", "done"); put("doneAt", System.currentTimeMillis()) } } }
            "snooze" -> { saveSnoozes(snoozes().filter { it.id != id } + Rem(id, System.currentTimeMillis() + 3600000, i.getStringExtra("title") ?: "", i.getStringExtra("body") ?: "", i.getStringExtra("kind") ?: "todo", i.getStringExtra("route") ?: "home", item, d, i.getStringExtra("url") ?: "")); schedule() } }
        ctx.getSystemService(NotificationManager::class.java).cancel(id.hashCode()) }
}
class AlarmReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == "tick") { Reminders.fire(); return }
    val p = goAsync(); Reminders.action(i); appScope.launch { try { Store.saveNow(); kotlinx.coroutines.withTimeoutOrNull(8000) { Sync.run() } } finally { p.finish() } } } }
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Update.updated(); Reminders.schedule() } }
