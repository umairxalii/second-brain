package io.github.umairxalii.secondbrain.app
import java.io.File
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class SyncTest { val code = "throwawaytestcode2345678"; val k = SyncKeys(code); lateinit var s: SyncServer
    @Before fun b() { reset(); s = SyncServer(); Net.base = s.web.url }
    private fun pcItem(id: String, u: Long, vararg p: Pair<String, Any?>) = jo("id" to id, "kind" to "task", "title" to id, "updated" to u, *p).also { s.pc(k, it) }
    private fun connect() = assertEquals("", go { Sync.connect("https://x/#sync=" + code.chunked(4).joinToString("-").uppercase()) })
    @Test fun wrongCodeIsRefused() { val m = go { Sync.connect("aaaaaaaaaaaaaaaaaaaaaaaa") }; assertTrue(m, m.startsWith("Nothing is stored")); assertFalse(Sync.on); assertTrue(s.rows.isEmpty()); assertTrue(go { Sync.connect("short") }.startsWith("That doesn")) }
    @Test fun firstSyncNeverOverwritesThePc() { val old = System.currentTimeMillis() - 86400000
        pcItem("hset", old, "kind" to "hsettings", "quranPage" to 120, "jamaat" to jo("fajr" to "06:15")); pcItem("j-" + today(), old, "kind" to "journal", "date" to today(), "wins" to "PC win"); pcItem("h-" + today(), old, "kind" to "habitday", "date" to today(), "prayers" to jo("fajr" to "masjid")); (1..10).forEach { pcItem("t$it", old) }
        hsetEdit { put("quranPage", 3) }; jEdit(today()) { put("wins", "phone") }; hEdit(today()) { o("prayers").put("fajr", "home") }; val mine = addTask("Made on the phone") // used before connecting: newer than the PC's
        connect(); assertEquals(120, hset().n("quranPage").toInt()); assertEquals("PC win", jGet(today())!!.s("wins")); assertEquals("masjid", hGet(today())!!.o("prayers").s("fajr")); assertEquals(14, Store.items.size)
        assertEquals(120, s.read(k, "hset")!!.n("quranPage").toInt()); assertEquals("PC win", s.read(k, "j-" + today())!!.s("wins")); assertEquals("Made on the phone", s.read(k, mine.id)!!.title); assertTrue(Store.dirty.isEmpty()) }
    @Test fun editsDeletesAndConflicts() { val old = System.currentTimeMillis() - 100000; (1..7).forEach { pcItem("t$it", old, "secretField" to "keep$it", "deep" to jo("x" to listOf(1, 2))) }; connect(); assertEquals(7, Store.items.size)
        toggleTask(Store.get("t1")!!); Store.remove("t2"); go { Sync.run() }; val r = s.read(k, "t1")!!; assertEquals("done", r.s("status")); assertEquals("keep1", r.s("secretField")); assertEquals("[1,2]", r.o("deep").getJSONArray("x").toString()); assertTrue(s.rows["${k.token}|t2"]!!.del)
        s.pcDelete(k, "t3", System.currentTimeMillis()); pcItem("t4", System.currentTimeMillis(), "title" to "PC edit"); go { Sync.run() }; assertNull(Store.get("t3")); assertEquals("PC edit", Store.get("t4")!!.title)
        setField(Store.get("t5")!!, "title", "phone older"); pcItem("t5", System.currentTimeMillis() + 50000, "title" to "PC newer"); go { Sync.run() }; assertEquals("PC newer", Store.get("t5")!!.title); assertEquals("PC newer", s.read(k, "t5")!!.title) }
    @Test fun offlineThenBack() { pcItem("t1", 5); connect(); s.fail = true; setField(Store.get("t1")!!, "title", "offline edit"); val n = addTask("offline new"); go { Sync.run() }; assertTrue(Sync.error.isNotEmpty()); assertEquals(2, Store.dirty.size); go { Store.saveNow() }
        Store.init(ctx); Sync.init(ctx); assertEquals(2, Store.dirty.size); s.fail = false; go { Sync.run() }; assertEquals("", Sync.error); assertEquals("offline edit", s.read(k, "t1")!!.title); assertEquals("Offline new", s.read(k, n.id)!!.title); assertTrue(Store.dirty.isEmpty()) }
    @Test fun damagedFileIsKeptAndDownloadedAgain() { (1..5).forEach { pcItem("t$it", 5L + it) }; connect(); s.clock += 90_000_000; go { Sync.run() }; go { Store.saveNow() }; File(ctx.filesDir, "brain.json").writeText("{\"items\":[{\"id"); Store.init(ctx); assertTrue(Store.damaged); Sync.init(ctx); go { Sync.run() }; assertEquals(5, Store.items.size); assertTrue(ctx.filesDir.list()!!.any { it.contains("damaged") }); assertEquals(5, s.rows.values.count { !it.del }) }
    @Test fun claudeKeyArrives() { pcItem("t1", 5); s.put(k.token, "_cfg", 9, k.enc("{\"ak\":\"made-up-key\",\"am\":\"claude-haiku-5-5\"}"), false); connect(); assertEquals("made-up-key", Secrets["ak"]); assertEquals("claude-haiku-5-5", Claude.model); assertNull(Store.get("_cfg")); assertFalse(ctx.getSharedPreferences("secrets", 0).all.toString().contains("made-up-key")) }
    @Test fun files() { pcItem("t1", 5); connect(); val big = "x".repeat(10) + (1..200000).joinToString("") { ((it * 7919) % 36).toString(36) }; go { Sync.putFile("f1", jo("kind" to "text", "text" to big)) }; assertEquals(big, go { Sync.file("f1") }!!.s("text")); assertNull(go { Sync.file("nope") }) }
    @Test fun disconnectKeepsEverything() { pcItem("t1", 5); connect(); val n = s.rows.size; Sync.disconnect(); assertEquals(1, Store.items.size); addTask("x"); go { Sync.run() }; assertEquals(n, s.rows.size) }
    @Test fun backupReadsLikeThePc() { addTask("One"); val j = JSONObject(Store.backup()); assertEquals("umair-second-brain", j.s("app")); assertEquals(1, j.list("items").size) }
}
