package io.github.umairxalii.secondbrain.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Ev(val key: String, val id: String, val title: String, val start: Long, val end: Long, val allDay: Boolean, val color: String, val cal: String, val calId: String, val acc: String, val loc: String, val meet: String, val link: String, val desc: String, val people: List<String>, val me: String, val busy: Boolean, val editable: Boolean)

/** Google Calendar, with the same accounts, permissions and helper as the PC app. */
object Cal {
    var events by mutableStateOf<List<Ev>>(emptyList()); private set
    var accounts by mutableStateOf<List<JSONObject>>(emptyList(), androidx.compose.runtime.neverEqualPolicy()); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf("")
    private lateinit var ctx: Context
    private var again: Pair<String, String>? = null
    var api = "https://www.googleapis.com/calendar/v3/"
    private val video = Regex("https://(?:[\\w-]+\\.)?(?:zoom\\.us/(?:j|my|w)/|teams\\.microsoft\\.com/l/meetup-join/|meet\\.google\\.com/)[^\\s\"'<>)\\]]+", RegexOption.IGNORE_CASE)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun init(c: Context) { ctx = c.applicationContext; accounts = runCatching { JSONArray(Secrets["cal"]).objs() }.getOrDefault(emptyList()); events = runCatching { JSONArray(Secrets["calev"]).objs().map(::read) }.getOrDefault(emptyList()) }
    private fun save() { Secrets["cal"] = ja(accounts).toString(); accounts = accounts.toList() }
    fun on(day: String) = events.filter { e -> if (e.allDay) dayOfUtc(e.start) <= day && day < dayOfUtc(e.end) else dayOf(e.start) == day }.sortedWith(compareBy({ !it.allDay }, { it.start }))
    fun meetings() = events.filter { !it.allDay && it.me != "declined" && it.busy }
    private fun dayOfUtc(ms: Long) = Instant.ofEpochMilli(ms).toString().take(10)

    private suspend fun fresh(a: JSONObject, force: Boolean = false) { if (!force && a.s("token").isNotEmpty() && a.l("exp") > System.currentTimeMillis() + 60000) return
        if (a.s("rt").isEmpty()) throw ApiError("expired", "${a.s("email")} needs reconnecting.")
        val j = try { Net.worker("/refresh", jo("refresh_token" to a.s("rt"))) } catch (e: ApiError) { if (e.code == "invalid_grant") { a.put("rt", ""); save(); throw ApiError("expired", "${a.s("email")} needs reconnecting.") }; throw e }
        a.put("token", j.s("access_token")).put("exp", System.currentTimeMillis() + (j.l("expires_in").let { if (it > 0) it else 3600 } - 120) * 1000); save() }
    private suspend fun call(a: JSONObject, path: String, method: String = "GET", body: JSONObject? = null, retry: Boolean = true): JSONObject { fresh(a)
        // Android's web client can't send PATCH itself; Google accepts this header instead
        val h = mutableMapOf("Authorization" to "Bearer " + a.s("token")); if (body != null) h["content-type"] = "application/json"; if (method == "PATCH") h["X-HTTP-Method-Override"] = "PATCH"
        val r = Net.call(api + path, if (method == "PATCH") "POST" else method, body?.toString()?.toByteArray(), h)
        if (r.status == 401 && retry) { fresh(a, true); return call(a, path, method, body, false) }; if (!r.ok) throw ApiError("google", r.json.o("error").s("message").ifEmpty { "Google error ${r.status}" }); return r.json }
    fun parse(e: JSONObject, c: JSONObject, acc: String): Ev? { if (e.s("status") == "cancelled" || e.s("eventType") == "workingLocation") return null
        val ad = e.o("start").s("date").isNotEmpty(); fun t(k: String) = runCatching { if (ad) day(e.o(k).s("date"))!!.toEpochDay() * 86400000L else OffsetDateTime.parse(e.o(k).s("dateTime")).toInstant().toEpochMilli() }.getOrNull()
        val s = t("start") ?: return null; val en = (t("end") ?: 0).let { if (it > s) it else s + if (ad) 86400000 else 1800000 }; val att = e.list("attendees"); val self = att.find { it.b("self") }
        val meet = e.s("hangoutLink").ifEmpty { e.o("conferenceData").list("entryPoints").find { it.s("entryPointType") == "video" }?.s("uri") ?: "" }.ifEmpty { video.find(e.s("location") + " " + e.s("description"))?.value ?: "" }; val org = e.optJSONObject("organizer")
        return Ev(e.s("iCalUID").ifEmpty { e.id } + "|" + s, e.id, e.s("summary").ifEmpty { "(No title)" }, s, en, ad, c.s("color"), c.s("name"), c.id, acc, e.s("location").take(300), if (meet.startsWith("https://")) meet else "", e.s("htmlLink"), e.s("description").replace(Regex("<br\\s*/?>|</p>", RegexOption.IGNORE_CASE), "\n").replace(Regex("<[^>]+>"), "").replace("&nbsp;", " ").replace("&amp;", "&").trim().take(4000),
            att.filter { !it.b("resource") }.take(50).map { it.s("displayName").ifEmpty { it.s("email") } }, self?.s("responseStatus") ?: "", e.s("transparency") != "transparent", !ad && c.s("role") in listOf("owner", "writer") && (org == null || org.b("self") || e.b("guestsCanModify") || org.s("email") == c.id)) }
    suspend fun load(f: String = addDays(today(), -7), t: String = addDays(today(), 35)) { if (accounts.isEmpty()) return; if (busy) { again = f to t; return }; busy = true; val errs = ArrayList<String>()
        val a0 = enc(Instant.ofEpochMilli(atMs(f, "00:00")).toString()); val b0 = enc(Instant.ofEpochMilli(atMs(t, "00:00")).toString()); val failed = HashSet<String>()
        try { val got = coroutineScope { accounts.map { a -> async { try { coroutineScope { a.list("calendars").filter { it.b("on") }.map { c -> async { val out = ArrayList<Ev>(); var pg = ""; var n = 0
                do { val j = call(a, "calendars/${enc(c.id)}/events?singleEvents=true&orderBy=startTime&maxResults=250&timeMin=$a0&timeMax=$b0" + if (pg.isNotEmpty()) "&pageToken=" + enc(pg) else ""); out += j.list("items").mapNotNull { parse(it, c, a.s("email")) }; pg = j.s("nextPageToken") } while (pg.isNotEmpty() && ++n < 5); out } }.awaitAll().flatten() } }
                catch (e: ApiError) { failed += a.s("email"); errs += e.message!!; emptyList() } } }.awaitAll().flatten() }
            // the same meeting in several accounts is shown once, preferring the copy he was invited on
            events = (got + events.filter { it.acc in failed }).sortedByDescending { (if (it.me.isNotEmpty()) 2 else 0) + if (it.editable) 1 else 0 }.distinctBy { it.key }.sortedBy { it.start }
            Secrets["calev"] = ja(events.map(::write)).toString(); Reminders.soon()
        } finally { busy = false }; error = errs.distinct().joinToString("\n"); again?.let { (a, b) -> again = null; load(a, b) } }
    private fun write(e: Ev) = jo("key" to e.key, "id" to e.id, "title" to e.title, "start" to e.start, "end" to e.end, "ad" to e.allDay, "color" to e.color, "cal" to e.cal, "calId" to e.calId, "acc" to e.acc, "loc" to e.loc, "meet" to e.meet, "link" to e.link, "desc" to e.desc, "people" to e.people, "me" to e.me, "busy" to e.busy, "edit" to e.editable)
    private fun read(j: JSONObject) = Ev(j.s("key"), j.id, j.title, j.l("start"), j.l("end"), j.b("ad"), j.s("color"), j.s("cal"), j.s("calId"), j.s("acc"), j.s("loc"), j.s("meet"), j.s("link"), j.s("desc"), j.strs("people"), j.s("me"), j.b("busy"), j.b("edit"))
    private fun acc(email: String) = accounts.find { it.s("email") == email } ?: throw ApiError("expired", "That account isn’t connected on this phone.")
    fun writable() = accounts.flatMap { a -> a.list("calendars").filter { it.b("on") && it.s("role") in listOf("owner", "writer") }.map { a.s("email") to it } }
    suspend fun reply(e: Ev, v: String) { val a = acc(e.acc); val p = "calendars/${enc(e.calId)}/events/${enc(e.id)}"; val cur = call(a, p); cur.list("attendees").forEach { if (it.b("self")) it.put("responseStatus", v) }; call(a, "$p?sendUpdates=all", "PATCH", jo("attendees" to cur.list("attendees"))); events = events.map { if (it.key == e.key) it.copy(me = v) else it } }
    suspend fun delete(e: Ev) { call(acc(e.acc), "calendars/${enc(e.calId)}/events/${enc(e.id)}?sendUpdates=all", "DELETE"); events = events.filter { it.key != e.key } }
    /** Create (e == null) or change an event. */
    suspend fun saveEvent(e: Ev?, email: String, calId: String, title: String, start: Long, end: Long, loc: String, desc: String, guests: List<String>, meet: Boolean) { val a = acc(email); fun t(ms: Long) = jo("dateTime" to Instant.ofEpochMilli(ms).toString(), "timeZone" to zone.id)
        val b = jo("summary" to title, "start" to t(start), "end" to t(end), "location" to loc)
        if (e == null) { b.put("description", desc); if (guests.isNotEmpty()) b.put("attendees", ja(guests.map { jo("email" to it) })); if (meet) b.put("conferenceData", jo("createRequest" to jo("requestId" to "sb" + uid(), "conferenceSolutionKey" to jo("type" to "hangoutsMeet")))) }
        call(a, "calendars/${enc(calId)}/events" + (if (e != null) "/" + enc(e.id) else "") + "?conferenceDataVersion=1&sendUpdates=all", if (e == null) "POST" else "PATCH", b); load() }
    fun toggle(email: String, calId: String) { accounts.find { it.s("email") == email }?.list("calendars")?.find { it.id == calId }?.let { it.put("on", !it.b("on")) }; save() }
    fun disconnect(email: String) { accounts = accounts.filter { it.s("email") != email }; events = events.filter { it.acc != email }; Secrets["calev"] = ja(events.map(::write)).toString(); save(); Reminders.soon() }

    /** Google sign-in happens in the phone's browser on the Second Brain site, which hands the result to this app on this phone only. */
    private var server: ServerSocket? = null
    var signing by mutableStateOf(false); private set
    suspend fun signIn(open: (Uri) -> Unit): String { val old0 = server; server = null; runCatching { old0?.close() }; val nonce = SyncKeys.b64(ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }); val srv = withContext(Dispatchers.IO) { ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")) }; server = srv; signing = true; val keep = Intent(ctx, SignInService::class.java)
        // while the browser is in front, Android may pause this app and lose the sign-in; a small notification keeps it awake
        runCatching { ctx.startService(keep) }
        try {
        open(Uri.parse("$SITE/second-brain/?desk=${srv.localPort}.$nonce"))
        val d = withContext(Dispatchers.IO) { srv.use { receive(it, nonce, System.currentTimeMillis() + 600000) } } ?: return if (server !== srv) "" else "Sign-in wasn’t finished. Try again, and finish within 10 minutes."
        val a = jo("email" to "", "token" to d.s("token"), "exp" to d.l("exp"), "rt" to d.s("rt"), "scope" to d.s("scope"), "calendars" to emptyList<Any>())
        return try { val items = call(a, "users/me/calendarList?minAccessRole=reader").list("items").filter { !it.b("deleted") }; val email = items.find { it.b("primary") }?.id ?: call(a, "calendars/primary").id.ifEmpty { "Google account" }; val old = accounts.find { it.s("email") == email }
            if (a.s("rt").isEmpty()) a.put("rt", old?.s("rt") ?: ""); a.put("email", email).put("calendars", ja(items.map { c -> jo("id" to c.id, "name" to c.s("summaryOverride").ifEmpty { c.s("summary") }, "color" to c.s("backgroundColor"), "role" to c.s("accessRole"), "on" to (old?.list("calendars")?.find { it.id == c.id }?.b("on") ?: (c.b("primary") || c.b("selected")))) }))
            accounts = accounts.filter { it.s("email") != email } + a; save(); load(); "Connected $email" } catch (e: ApiError) { "Signed in, but couldn’t read the calendars: ${e.message}" }
        } finally { if (server === srv) { signing = false; runCatching { ctx.stopService(keep) } } } }
    internal fun receive(srv: ServerSocket, nonce: String, until: Long): JSONObject? { while (System.currentTimeMillis() < until) { srv.soTimeout = 5000
        val sock = try { srv.accept() } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { return null }
        try { sock.use { s -> s.soTimeout = 10000; val inp = s.getInputStream(); val head = StringBuilder(); while (!head.endsWith("\r\n\r\n")) { val c = inp.read(); if (c < 0 || head.length > 32768) break; head.append(c.toChar()) }
            val len = Regex("content-length: *(\\d+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.toInt() ?: 0; val ok = head.startsWith("POST /done ") && len in 1..65536; var d: JSONObject? = null
            if (ok) { val b = ByteArray(len); var n = 0; while (n < len) { val k = inp.read(b, n, len - n); if (k < 0) break; n += k }; val f = String(b, 0, n).split("&").associate { val (k, v) = (it + "=").split("="); k to URLDecoder.decode(v, "UTF-8") }; if (f["nonce"] == nonce) d = runCatching { JSONObject(f["data"] ?: "") }.getOrNull()?.takeIf { it.s("token").isNotEmpty() } }
            val msg = if (d != null) "Google Calendar is connected. You can go back to the Second Brain app." else "This sign-in link isn’t valid. Start again from the app."
            val html = "<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width'><body style='font:18px sans-serif;padding:40px;text-align:center'>$msg".toByteArray(); s.getOutputStream().run { write("HTTP/1.1 ${if (d != null) "200 OK" else "403 Forbidden"}\r\ncontent-type: text/html; charset=utf-8\r\ncontent-length: ${html.size}\r\nconnection: close\r\n\r\n".toByteArray()); write(html); flush() }
            if (d != null) return d } } catch (e: Exception) { /* a broken request: keep waiting for the real one */ } }; return null }
}
/** Keeps the app awake while a Google sign-in is open in the browser. */
class SignInService : android.app.Service() { override fun onBind(i: Intent?): android.os.IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int { getSystemService(android.app.NotificationManager::class.java).createNotificationChannel(android.app.NotificationChannel("signin", "Google sign-in", android.app.NotificationManager.IMPORTANCE_LOW))
        val n = android.app.Notification.Builder(this, "signin").setSmallIcon(R.drawable.ic_note).setContentTitle("Connecting a Google account").setContentText("Finish in your browser, then tap here to come back").setContentIntent(android.app.PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java).putExtra("route", "calendar"), android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)).build()
        runCatching { startForeground(8, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) }; return START_NOT_STICKY } }
fun openUrl(c: Context, u: String) { if (u.startsWith("https://") || u.startsWith("mailto:")) runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
