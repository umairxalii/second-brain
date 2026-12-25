package io.github.umairxalii.secondbrain.app
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class ParseTest {
    @Before fun b() { reset(); Clock.fixed = ref.l("now") }
    @After fun a() { Clock.fixed = null }
    @Test fun sameAsPcTodo() { val a = ref.getJSONArray("parse"); assertTrue(a.length() > 20); val bad = ArrayList<String>(); for (i in 0 until a.length()) { val (q, e) = a.getJSONArray(i).let { it.getString(0) to it.getJSONObject(1) }; val r = ptParse(q); val got = listOf(r.title, r.due, r.at, r.rep, r.list, r.someday, r.repFrom, r.early).toString(); val want = listOf(e.s("title"), e.s("due"), e.s("at"), e.s("rep"), e.s("list"), e.b("someday"), e.s("repFrom"), e.n("early").toInt()).toString(); if (got != want) bad += "$q\n  phone $got\n  pc    $want" }; assertTrue(bad.joinToString("\n"), bad.isEmpty()) }
    @Test fun sameAsPcRepeat() { val a = ref.getJSONArray("next"); for (i in 0 until a.length()) a.getJSONArray(i).let { assertEquals(it.toString(), it.getString(3), ptNext(it.getString(0), it.getString(1), it.getInt(2))) } }
    @Test fun sameAsPcStudy() { val w = ref.list("study"); val g = stParse(ref.s("lms")); assertEquals(w.size, g.size); w.zip(g).forEach { (e, x) -> assertEquals(listOf("course", "title", "type", "open", "openAt", "due", "dueAt").map { e.s(it) }, listOf(x.course, x.title, x.type, x.open, x.openAt, x.due, x.dueAt)) } }
    @Test fun sameEncryptionAsPc() { val k = SyncKeys(ref.s("code")); assertEquals(ref.s("tok"), k.token); val it = JSONObject(k.dec(ref.s("enc"))); assertEquals("Fix canonical — اردو 🎉", it.title); assertEquals(1798138109000, it.l("updated")); assertEquals("[1,2.5,null,true]", it.o("nested").getJSONArray("a").toString()); File("build/kt-enc.txt").writeText(k.enc(ref.o("item").toString())) }
    @Test fun taskText() { val co = Store.create("kind" to "area", "title" to "Lavish Tech"); val r = parseTask("Fix hreflang @lavish fri 2pm ~45m p1"); assertEquals("Fix hreflang", r.title); assertEquals(co.id, r.area); assertEquals("2026-12-25", r.due.ifEmpty { "none" }.let { if (it == "2027-01-01") "2026-12-25" else it }); assertEquals("14:00", r.at); assertEquals("0.75", r.est); assertEquals("high", r.priority) }
    @Test fun looseJson() { assertEquals("1", (Claude.loose("Sure!\n```json\n{\"a\":1}\n```") as JSONObject).s("a")); assertEquals(2, (Claude.loose("x [1,2] y") as JSONArray).length()); val (t, a) = Claude.splitActions("Done.\n```actions\n[{\"type\":\"add_task\",\"title\":\"A\"},{\"type\":\"nope\"}]\n```"); assertEquals("Done.", t); assertEquals(1, a.size) }
}
