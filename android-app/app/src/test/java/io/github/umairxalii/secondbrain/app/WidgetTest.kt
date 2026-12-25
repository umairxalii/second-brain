package io.github.umairxalii.secondbrain.app
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.TextView
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class WidgetTest { @Before fun b() { reset() }
    private fun ev(id: String, plusMin: Long, me: String = "") = jo("key" to id, "id" to id, "title" to id, "start" to System.currentTimeMillis() + plusMin * 60000, "end" to System.currentTimeMillis() + (plusMin + 30) * 60000, "ad" to false, "color" to "#0b8043", "meet" to "https://meet.google.com/x", "me" to me, "busy" to true)
    @Test fun showsTheRightThings() { seed(); Store.create("kind" to "todo", "title" to "Old bill", "due" to addDays(today(), -3), "status" to "todo", "list" to "bills"); Secrets["calev"] = ja(listOf(ev("Yes", 1), ev("No thanks", 1, "declined"))).toString(); Cal.init(ctx); val d = Widgets.load()
        val t = d.todos.map { it.title }; assertEquals("Old bill", t[0]); assertTrue(d.todos[0].overdue); assertTrue(t.containsAll(listOf("Pay electricity bill", "Fix canonicals on the location pages", "Refresh the title tags", "Audit internal links"))); assertFalse("Call mama" in t); assertFalse("Send weekly report" in t); assertFalse(d.items.any { it.title == "No thanks" }); assertEquals(5, Agenda.jamaat(d).size); assertEquals("16:15", Agenda.jamaat(d)["asr"].toString()) }
    @Test fun ticking() { seed(); Robolectric.buildActivity(OpenActivity::class.java, Intent().setData(Uri.parse("sbdone:k1"))).create(); assertEquals("done", Store.get("k1")!!.s("status")); val w = live("todo").first { it.title == "Water plants" }; Widgets.tick(ctx, w.id); assertEquals("todo", w.s("status")); assertTrue(w.s("due") > today()); Widgets.tick(ctx, "nope"); Widgets.tick(ctx, "n1"); assertEquals("note", Store.get("n1")!!.kind) }
    @Test fun rowsOpenTheRightPlace() { val app = shadowOf(ctx as android.app.Application); fun open(u: String): Intent? { Robolectric.buildActivity(OpenActivity::class.java, Intent().setData(Uri.parse(u))).create(); return app.nextStartedActivity }; assertEquals("item:k1", open("sb:item:k1")!!.getStringExtra("route")); assertEquals("https://meet.google.com/x", open("https://meet.google.com/x")!!.dataString); assertNull(open("http://evil.example")); assertNull(open("file:///x")) }
    @Test fun everySizeDraws() { for (full in listOf(false, true)) { if (full) { seed(); Secrets["calev"] = ja(listOf(ev("Client call", 5))).toString(); Cal.init(ctx) }; val m = AppWidgetManager.getInstance(ctx); val s = shadowOf(m); listOf(AgendaWidget::class.java to R.layout.widget_agenda, NamazWidget::class.java to R.layout.namaz_wide, MeetingsWidget::class.java to R.layout.meet_list).forEach { (k, l) -> val id = s.createWidget(k, l); AgendaWidget.drawAll(ctx); assertNotNull(s.getViewFor(id)) } } }
    /** Colours for both themes are sent up front, so switching the phone to dark can't leave pale text on a white card. */
    @Test fun followsTheTheme() { val a = AgendaWidget.both(ctx, R.color.w_bg); assertEquals(0xFFFFFFFF.toInt(), a[0]); assertEquals(0xFF1C1C1E.toInt(), a[1]) }
    @Test fun openingARowClosesCaptureButKeepsTheDraft() { seed(); val a = Robolectric.buildActivity(MainActivity::class.java, Intent().putExtra("route", "capture")).create(); assertTrue(Nav.capture); Nav.captureText = "half an idea"; a.newIntent(Intent().putExtra("route", "item:k1")); assertFalse(Nav.capture); assertEquals("item:k1", Nav.route); assertEquals("half an idea", Nav.captureText); Nav.captureText = "" }
    /** The two-row card: today's remaining meetings only, never a jamaat. */
    @Test fun dayCardShowsTheDaysMeetings() { Clock.fixed = null; val noon = java.time.LocalDate.now().atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(); val now = System.currentTimeMillis()
        fun card(vararg e: Pair<String, Pair<Long, Long>>): View { Secrets["calev"] = ja(e.map { (n, t) -> jo("key" to n, "id" to n, "title" to n, "start" to t.first, "end" to t.second, "ad" to false, "color" to "#0b8043", "meet" to "https://meet.google.com/x", "me" to "", "busy" to true) }).toString(); Cal.init(ctx)
            val m = AgendaWidget::class.java.getDeclaredMethod("build", android.content.Context::class.java, Agenda.Data::class.java, Int::class.javaPrimitiveType).apply { isAccessible = true }; return (m.invoke(null, ctx, Widgets.load(), R.layout.widget_small) as android.widget.RemoteViews).apply(ctx, android.widget.FrameLayout(ctx)) }
        fun View.t(id: Int) = findViewById<TextView>(id).text.toString()
        fun View.shown(id: Int) = findViewById<View>(id).visibility == View.VISIBLE
        val end = noon + 12 * 3600000L - 1000; Assume.assumeTrue(end - now > 60000); seed(); Secrets["cal"] = ja(listOf(jo("email" to "work@example.com"))).toString()
        val none = card("Old" to (now - 7200000L to now - 3600000L)); assertEquals("No more meetings", none.t(R.id.hero_title)); assertFalse(none.shown(R.id.day_list)); assertFalse(none.t(R.id.hero_sub).contains("jamaat"))
        val one = card("Client call" to (now - 1000 to end)); assertEquals("Client call", one.t(R.id.hero_title)); assertEquals("NOW", one.t(R.id.hero_label)); assertTrue(one.shown(R.id.hero_join))
        val two = card("A" to (now - 1000 to end), "B" to (now + 30000 to end)); assertTrue(two.shown(R.id.day_list)); assertFalse(two.shown(R.id.hero)); assertEquals("2 meetings", two.t(R.id.day_count)) }
}
