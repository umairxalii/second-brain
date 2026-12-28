package io.github.umairxalii.secondbrain.app

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import java.net.InetAddress
import java.net.ServerSocket
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.async
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.Shadows.shadowOf

val ref by lazy { JSONObject(Web::class.java.getResource("/ref.json")!!.readText()) }
val ctx: android.content.Context get() = ApplicationProvider.getApplicationContext()
/** Runs app work while the pretend phone's main thread keeps going. */
fun <T> go(f: suspend () -> T): T { val d = appScope.async { f() }; val end = System.currentTimeMillis() + 20000; while (!d.isCompleted) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(5)); Thread.sleep(2); check(System.currentTimeMillis() < end) { "timed out" } }; @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class) return d.getCompleted() }
fun reset() { Secrets.testKey = SecretKeySpec(ByteArray(32) { 7 }, "AES"); Clock.fixed = null; java.io.File(ctx.filesDir, "brain.json").delete(); listOf("secrets", "sync", "reminders", "rec", "update", "agenda", "claude", "ui", "cal_tz").forEach { ctx.getSharedPreferences(it, 0).edit().clear().commit() }; Net.base = "http://127.0.0.1:1"; boot(ctx); Sync.disconnect(); Nav.stack.clear(); Nav.stack += "home"; Nav.capture = false; Nav.settings = null; Move.stop() }

/** A tiny pretend web server. */
class Web(val h: (method: String, path: String, body: String, head: String) -> Pair<Int, String>) { val s = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")); val url = "http://127.0.0.1:${s.localPort}"
    init { Thread { while (true) { val c = try { s.accept() } catch (e: Exception) { return@Thread }; Thread { runCatching { c.use { val i = it.getInputStream(); val sb = StringBuilder(); while (!sb.endsWith("\r\n\r\n")) { val x = i.read(); if (x < 0) return@use; sb.append(x.toChar()) }
        val n = Regex("content-length: *(\\d+)", RegexOption.IGNORE_CASE).find(sb)?.groupValues?.get(1)?.toInt() ?: 0; val b = i.readNBytes(n); val l = sb.lines()[0].split(" "); val (st, r) = h(l[0], l[1], String(b), sb.toString()); val o = r.toByteArray(); it.getOutputStream().apply { write("HTTP/1.1 $st X\r\ncontent-length: ${o.size}\r\nconnection: close\r\n\r\n".toByteArray()); write(o); flush() } } } }.start() } }.apply { isDaemon = true }.start() } }
/** The pretend sync service: same rules as the Worker (newest edit wins, rows read in time order). */
class SyncServer { data class Row(val id: String, val upd: Long, val data: String, val del: Boolean, val ts: Long); val rows = java.util.concurrent.ConcurrentHashMap<String, Row>(); var clock = 1_000_000_000L; @Volatile var fail = false; val pushes = java.util.concurrent.atomic.AtomicInteger(); val files = java.util.concurrent.ConcurrentHashMap<String, String>(); var page = 3
    val web = Web { _, p, b, _ -> synchronized(this) { val j = JSONObject(b); val t = j.s("token"); if (fail) 500 to "{}" else when (p) {
        "/sync/pull" -> { val all = rows.filter { it.key.startsWith(t) }.values.filter { it.ts > j.l("ts") || (it.ts == j.l("ts") && it.id > j.s("id")) }.sortedWith(compareBy({ it.ts }, { it.id })); 200 to jo("items" to all.take(page).map { jo("id" to it.id, "upd" to it.upd, "data" to it.data, "del" to it.del, "ts" to it.ts) }, "more" to (all.size > page)).toString() }
        "/sync/push" -> { pushes.incrementAndGet(); j.list("items").forEach { x -> put(t, x.id, x.l("upd"), x.s("data"), x.b("del")) }; 200 to "{\"ok\":true}" }
        "/sync/file/put" -> { files[j.id + j.s("n")] = j.s("data"); files[j.id + "t"] = j.s("total"); 200 to "{}" }; "/sync/file/get" -> 200 to jo("data" to files[j.id + j.s("n")], "total" to files[j.id + "t"]!!.toInt()).toString()
        else -> 404 to "{}" } } }
    fun put(t: String, id: String, upd: Long, data: String, del: Boolean) { val o = rows["$t|$id"]; if (o == null || upd > o.upd) rows["$t|$id"] = Row(id, upd, data, del, ++clock) }
    fun pc(k: SyncKeys, it: JSONObject) = put(k.token, it.id, it.l("updated"), k.enc(it.toString()), false)
    fun pcDelete(k: SyncKeys, id: String, at: Long) = put(k.token, id, at, "", true)
    fun read(k: SyncKeys, id: String): JSONObject? = rows["${k.token}|$id"]?.let { if (it.del) null else JSONObject(k.dec(it.data)) } }
