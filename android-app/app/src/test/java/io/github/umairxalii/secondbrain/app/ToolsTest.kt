package io.github.umairxalii.secondbrain.app
import android.app.NotificationManager
import android.content.Intent
import java.net.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class ToolsTest {
    @Before fun b() = reset()
    private val shown get() = shadowOf(ctx.getSystemService(NotificationManager::class.java)).allNotifications
    private fun hm(plusMin: Int) = java.time.LocalDateTime.now().plusMinutes(plusMin.toLong())
    @Test fun remindersPlan() { Clock.fixed = ref.l("now"); hsetEdit { put("jamaat", jo("asr" to "16:15", "maghrib" to "17:20")) }; addTodo("Pay bill fri 6pm #bills"); addTodo("Vitamins daily at 9pm"); addTask("Audit fri 5pm"); studyImport(ref.s("lms")); hEdit(today()) { o("prayers").put("maghrib", "masjid") }
        val p = Reminders.plan(); val t = p.map { it.title + "@" + hmOf(it.at) + " " + dayOf(it.at) }; println(t.joinToString("\n")); assertTrue(t.toString(), "Asr jamaat in 10 min@16:05 2026-12-25" in t); assertFalse(t.any { it.startsWith("Maghrib") && it.endsWith("12-25") }); assertTrue(t.any { it.startsWith("Maghrib") && it.endsWith("12-26") }); assertTrue(t.any { it == "Pay bill@18:00 2026-12-25" }); assertEquals(3, t.count { it.startsWith("Vitamins@21:00") }); assertTrue(t.any { it.startsWith("Audit@17:00") }); assertTrue(t.any { it.startsWith("Last day: CS101 Quiz 1@11:30 2026-12-28") }); assertTrue(t.any { it.contains("opens today: MTH202") }); assertTrue(t.any { it == "Log today’s food@21:30 2026-12-25" }) }
    @Test fun foodReminderSmartCopyAndSnooze() {
        Clock.fixed = ref.l("now")
        val empty = Reminders.plan().first { it.kind == "food" && it.date == today() }
        assertEquals("Log today’s food", empty.title)
        assertTrue(empty.body, empty.body.contains("Nothing logged today yet"))
        assertEquals("21:30", hmOf(empty.at))
        addFood(today(), "lunch", listOf(jo("name" to "Biryani", "portion" to "1 plate", "kcal" to 650)))
        val partial = Reminders.plan().first { it.kind == "food" && it.date == today() }
        assertEquals("Finish today’s food log", partial.title)
        assertTrue(partial.body, partial.body.contains("650 / 2,200 kcal"))
        nsetEdit { o("food").put("at", "22:00") }
        assertEquals("22:00", hmOf(Reminders.plan().first { it.kind == "food" && it.date == today() }.at))
        nsetEdit { o("food").put("on", false) }
        assertFalse(Reminders.plan().any { it.kind == "food" })
        // Fire & snooze behavior
        Clock.fixed = null
        val x = hm(-5)
        nsetEdit { o("food").put("on", true).put("at", pad(x.hour) + ":" + pad(x.minute)) }
        Reminders.enabled = true; ctx.getSharedPreferences("reminders", 0).edit().putLong("since", 0).commit()
        Reminders.fire()
        val fNotif = shown.first { it.channelId == "food" }
        assertEquals(2, fNotif.actions.size)
        assertEquals("Log food", fNotif.actions[0].title)
        assertEquals("Snooze 1 hr", fNotif.actions[1].title)
        val snoozeIntent = shadowOf(fNotif.actions[1].actionIntent).savedIntent
        assertEquals("snooze", snoozeIntent.action)
        Reminders.action(snoozeIntent)
        assertFalse(shown.any { it.channelId == "food" })
    }
    @Test fun remindersFireOnceLateToo() { nsetEdit { o("food").put("on", false) }; Reminders.enabled = true; ctx.getSharedPreferences("reminders", 0).edit().putLong("since", 0).commit(); val x = hm(-9); val it = Store.create("kind" to "todo", "title" to "Late one", "due" to x.toLocalDate().toString(), "at" to pad(x.hour) + ":" + pad(x.minute), "status" to "todo", "list" to "home"); Reminders.fire(); assertEquals(1, shown.size); Reminders.fire(); assertEquals(1, shown.size); assertNotNull(shadowOf(ctx.getSystemService(android.app.AlarmManager::class.java)).nextScheduledAlarm)
        val i = shadowOf(shown[0].actions[0].actionIntent).savedIntent; assertEquals("done", i.action); Reminders.action(i); assertEquals("done", Store.get(it.id)!!.s("status")); assertEquals(0, shown.size) }
    @Test fun turningOnDoesNotReplayOldOnes() { nsetEdit { o("food").put("on", false) }; val x = hm(-9); Store.create("kind" to "todo", "title" to "Old", "due" to x.toLocalDate().toString(), "at" to pad(x.hour) + ":" + pad(x.minute), "status" to "todo"); Reminders.enabled = true; Reminders.fire(); assertEquals(0, shown.size); Reminders.test(); assertEquals(1, shown.size) }
    @Test fun repeatingTodoMovesOn() { Clock.fixed = ref.l("now"); addTodo("Rent every month on 25 #bills"); val it = live("todo")[0]; assertEquals("2026-12-25", it.s("due")); todoDone(it); assertEquals("2027-01-25", it.s("due")); assertEquals("todo", it.s("status")); assertEquals("", todoDone(it, "2026-12-25")); assertEquals("2027-01-25", it.s("due")) }
    @Test fun quranCounts() { val a = jo("number" to 1, "numberInSurah" to 1, "surah" to jo("number" to 1, "englishName" to "X")); hsetEdit { put("quranPage", 10) }; markRead(300, a, 300, true); assertEquals("1", hGet(today())!!.o("quran").s("pages")); assertEquals(300, hset().n("quranPage").toInt()); markRead(302, a, 301); assertEquals("2", hGet(today())!!.o("quran").s("pages")); hsetEdit { put("quranPage", 603) }; markRead(604, a, 604, true); assertEquals(0, hset().n("quranPage").toInt()); assertEquals(1, hset().n("khatams").toInt()) }
    @Test fun signInHandoff() { val s = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")); fun post(n: String): Int { val c = URL("http://127.0.0.1:${s.localPort}/done").openConnection() as HttpURLConnection; c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write("nonce=$n&data=${URLEncoder.encode("{\"token\":\"t1\",\"rt\":\"r1\"}", "UTF-8")}".toByteArray()) }; return c.responseCode }
        var r: JSONObject? = null; val th = Thread { r = Cal.receive(s, "good", System.currentTimeMillis() + 10000) }.apply { start() }; assertEquals(403, post("bad")); assertEquals(200, post("good")); th.join(5000); assertEquals("t1", r!!.s("token")) }
    @Test fun calendar() { val seen = java.util.Collections.synchronizedList(ArrayList<String>()); val st = java.time.Instant.now().plusSeconds(3600).toString(); val en = java.time.Instant.now().plusSeconds(7200).toString(); fun ev(id: String, x: String = "") = """{"id":"$id","iCalUID":"$id","summary":"$id","start":{"dateTime":"$st"},"end":{"dateTime":"$en"},"location":"https://us02web.zoom.us/j/123?pwd=a","attendees":[{"email":"me@x.y","self":true,"responseStatus":"needsAction"},{"email":"b@x.y"}]$x}"""
        val w = Web { m, p, b, h -> seen += "$m $p $b " + (if (h.contains("Override: PATCH", true)) "PATCH" else ""); when { p == "/refresh" -> 200 to """{"access_token":"new","expires_in":3600}"""; p.contains("/events/") -> 200 to ev("Call"); p.contains("pageToken=2") -> 200 to """{"items":[${ev("Second")},{"id":"c","status":"cancelled"}]}"""; p.contains("/events?") && m == "GET" -> 200 to """{"items":[${ev("Call")},{"id":"h","summary":"Holiday","start":{"date":"${today()}"},"end":{"date":"${addDays(today(), 1)}"}}],"nextPageToken":"2"}"""; else -> 200 to "{}" } }
        Net.base = w.url; Cal.api = w.url + "/"; Secrets["cal"] = ja(listOf(jo("email" to "me@x.y", "rt" to "r", "token" to "", "calendars" to listOf(jo("id" to "me@x.y", "name" to "Me", "color" to "#0b8043", "role" to "owner", "on" to true, "primary" to true))))).toString(); Cal.init(ctx); go { Cal.load() }; assertEquals("", Cal.error); assertEquals(3, Cal.events.size); assertEquals(1, Cal.on(today()).count { it.allDay }); val e = Cal.events.first { it.title == "Call" }; assertTrue(e.meet.startsWith("https://us02web.zoom.us/j/123")); assertTrue(seen[0].startsWith("POST /refresh"))
        go { Cal.reply(e, "accepted") }; assertEquals("accepted", Cal.events.first { it.title == "Call" }.me); assertTrue(seen.last(), seen.last().endsWith("PATCH") && seen.last().contains("b@x.y")); go { Cal.saveEvent(null, "me@x.y", "me@x.y", "New", 1, 2, "", "", listOf("g@x.y"), true) }; assertTrue(seen.any { it.startsWith("POST /calendars/me%40x.y/events?") && it.contains("hangoutsMeet") }); go { Cal.delete(e) }; assertFalse(Cal.events.any { it.key == e.key }); Cal.init(ctx); assertTrue(Cal.events.isNotEmpty()); assertTrue(Reminders.plan().any { it.kind == "meet" }) }
    private fun claude(vararg replies: String): MutableList<JSONObject> { val got = java.util.Collections.synchronizedList(ArrayList<JSONObject>()); val q = java.util.concurrent.LinkedBlockingQueue(replies.toList()); val w = Web { _, _, b, _ -> got += JSONObject(b); val r = q.poll() ?: "?"; if (r.startsWith("!")) r.drop(1).toInt() to """{"error":{"message":"bad"}}""" else 200 to r.chunked(9).joinToString("") { "event: x\ndata: " + jo("type" to "content_block_delta", "delta" to jo("type" to "text_delta", "text" to it)) + "\n\n" } + "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n" }; Claude.url = w.url; Secrets["ak"] = "k"; return got }
    private fun waitChat() = go { while (Chat.busy.isNotEmpty()) kotlinx.coroutines.delay(5) }
    @Test fun chatAndActions() { val got = claude("Planned — ok 🎉\n```actions\n[{\"type\":\"add_task\",\"title\":\"From Claude\",\"due\":\"${today()}\"},{\"type\":\"add_block\",\"date\":\"${today()}\",\"start\":\"9:00\",\"end\":\"10:00\",\"focus\":\"Deep\"}]\n```", "Second"); val c = Store.create("kind" to "convo", "title" to "x", "turns" to emptyList<Any>()); Chat.send(c.id, "Plan my day"); waitChat(); val t = Store.get(c.id)!!.list("turns"); assertEquals(Chat.err, 2, t.size); assertEquals("Planned — ok 🎉", t[1].s("content")); assertEquals(2, t[1].list("actions").size); assertEquals(0, live("task").size); assertTrue(got[0].s("system").contains(today()))
        t[1].list("actions").forEach { Claude.apply(it) }; assertEquals("From Claude", live("task")[0].title); assertEquals("09:00", jGet(today())!!.list("blocks")[0].s("start")); Chat.send(c.id, "More"); waitChat(); assertEquals(3, got[1].list("messages").size); assertEquals(4, Store.get(c.id)!!.list("turns").size) }
    @Test fun chatErrorThenRetry() { claude("!529", "Hello"); val c = Store.create("kind" to "convo", "title" to "x", "turns" to emptyList<Any>()); Chat.send(c.id, "Hi"); waitChat(); assertTrue(Chat.err, Chat.err.contains("busy")); Chat.retry(c.id); waitChat(); assertEquals(listOf("user", "assistant"), Store.get(c.id)!!.list("turns").map { it.s("role") }); assertEquals("", Chat.err) }
    @Test fun meetingToTasks() { claude("""{"title":"Weekly","date":"${today()}","summary":"Talked.","decisions":["Go"],"myActions":[{"title":"Send audit","due":"${today()}","estHours":2}],"othersActions":[{"title":"Share access","owner":"Ali"}],"weekPlan":[]}"""); val n = newMeeting("Rec", "[0:00] hello", "rec"); go { meetingNotes(n.id) }; val m = Store.get(n.id)!!; assertTrue(m.title, m.title.startsWith("Weekly")); assertTrue(m.s("body").contains("- Send audit") && m.s("body").endsWith("[0:00] hello")); m.o("mt").list("myActions")[0].let { actionToTask(m, it, true); actionToTask(m, it, true) }; assertEquals(1, live("task").size); assertEquals("[0:00] hello", transcriptOf(m)) }
    @Test fun extendedClaudeToolsAndContext() {
        Claude.saveCustomInstructions("Be concise and direct.")
        assertTrue(Claude.memory().contains("UMAIR'S CUSTOM INSTRUCTIONS"))
        assertTrue(Claude.memory().contains("Be concise and direct."))
        val co = Store.create("kind" to "area", "title" to "Lavish Cars", "body" to "Luxury car rental in Dubai")
        Store.create("kind" to "project", "title" to "lavishcars.ae", "area" to co.id, "status" to "active", "body" to "Core web vitals migration")
        Store.create("kind" to "note", "title" to "Hreflang SOP", "area" to co.id, "pinned" to true, "body" to "Check x-default tags")
        Store.create("kind" to "resource", "title" to "GSC Docs", "url" to "https://developers.google.com/search", "tags" to "seo")
        Store.create("kind" to "notebook", "title" to "SEO Research", "sources" to listOf(jo("id" to "s1", "name" to "Guide.pdf")))
        val ctxJson = JSONObject(Claude.context("hreflang"))
        assertTrue(ctxJson.list("notes").any { it.title == "Hreflang SOP" && it.s("excerpt").contains("x-default") })
        assertTrue(ctxJson.list("resources").any { it.title == "GSC Docs" })
        assertTrue(ctxJson.list("notebooks").any { it.title == "SEO Research" })
        assertTrue(ctxJson.list("companies").any { it.s("about").contains("Luxury car rental") })
        assertTrue(ctxJson.list("projects").any { it.s("brief").contains("Core web vitals") })
        Claude.saveMcpList(listOf(jo("id" to "m1", "name" to "Notion Docs", "url" to "https://mcp.notion.com/sse", "token" to "tok123", "on" to true)))
        val spec = Claude.buildTools(web = true, mcp = true)
        assertTrue(spec.tools.any { it.s("name") == "web_search" })
        assertTrue(spec.tools.any { it.s("name") == "web_fetch" })
        assertTrue(spec.tools.any { it.s("type") == "mcp_toolset" && it.s("mcp_server_name") == "notion-docs" })
        assertEquals(1, spec.mcpServers.size)
        assertEquals("tok123", spec.mcpServers[0].s("authorization_token"))
        assertTrue("mcp-client-2025-11-20" in spec.betas)
        // Verify streamEx 400 fallback for web_fetch + citations extraction
        var calls = 0
        val w = Web { _, _, b, _ ->
            calls++
            val req = JSONObject(b)
            if (calls == 1 && req.list("tools").any { it.s("name") == "web_fetch" }) {
                400 to """{"error":{"message":"web_fetch is not supported"}}"""
            } else {
                200 to (
                    "data: {\"type\":\"content_block_start\",\"content_block\":{\"type\":\"server_tool_use\",\"name\":\"web_search\"}}\n\n" +
                    "data: {\"type\":\"content_block_start\",\"content_block\":{\"type\":\"web_search_tool_result\",\"content\":[{\"type\":\"web_search_result\",\"url\":\"https://example.com/seo\",\"title\":\"SEO Update\"}]}}\n\n" +
                    "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Here is the latest update.\"}}\n\n" +
                    "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n"
                )
            }
        }
        Claude.url = w.url; Secrets["ak"] = "k"
        val res = go { Claude.streamEx(Claude.generalSystem(true, 0), ja(listOf(jo("role" to "user", "content" to "latest seo"))), 1000, Claude.model, Claude.buildTools(true, false)) }
        assertEquals(2, calls)
        assertEquals("Here is the latest update.", res.text)
        assertEquals(listOf("Web search"), res.toolsUsed)
        assertEquals(1, res.sources.size)
        assertEquals("https://example.com/seo", res.sources[0].s("url"))
    }
    @Test fun fromClaudeQueueAndUndo() {
        val it = Store.create("kind" to "inbox", "src" to "connector", "cnKind" to "task", "cnFrom" to "Lavish", "title" to "Fix sitemap", "due" to today())
        assertEquals(1, cnQueue().size)
        val snap = cnApprove(it.id)!!
        assertEquals(0, cnQueue().size)
        assertEquals("task", Store.get(it.id)!!.kind)
        Store.restore(snap)
        assertEquals(1, cnQueue().size)
        val snapDel = cnDismiss(it.id)!!
        assertNull(Store.get(it.id))
        Store.restore(snapDel)
        assertNotNull(Store.get(it.id))
    }
    @Test fun timeConverterAndAppearance() {
        assertTrue(TimeConv.search("manila").contains("Asia/Manila"))
        assertEquals("America/New_York", TimeConv.resolve("EST"))
        val (tz, ms, msg) = TimeConv.parseQuery("3pm EST", System.currentTimeMillis())
        assertEquals("America/New_York", tz)
        assertNotNull(ms)
        assertTrue(msg, msg.contains("New York"))
        val places = listOf(TimeConv.Place("Asia/Karachi", "Pakistan", true), TimeConv.Place("Asia/Manila", "Manila"))
        val best = TimeConv.bestOverlap(places, ms!!)
        assertTrue(best.ok)
        assertNotNull(best.jumpMs)
        assertTrue(TimeConv.copySummary(places, ms).contains("Manila"))
        C.saveTheme("dark"); assertEquals("dark", C.mode)
        C.saveTheme(""); assertEquals("", C.mode)
    }
}
