package io.github.umairxalii.secondbrain.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The encryption used by the PC app's sync: keys made from the sync code (HKDF-SHA256), gzip, AES-256-GCM. */
class SyncKeys(code: String) {
    private fun mac(k: ByteArray, d: ByteArray) = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(d) }
    private val prk = mac("second-brain-sync".toByteArray(), code.toByteArray())
    private fun derive(info: String) = mac(prk, info.toByteArray() + 1)
    val token: String = b64(derive("auth"))
    private val key = SecretKeySpec(derive("enc"), "AES")
    fun enc(json: String): String { val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }; val z = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(json.toByteArray()) } }.toByteArray()
        return b64(iv) + "." + b64(Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)); doFinal(z) }) }
    fun dec(s: String): String { val (a, b) = s.split("."); val z = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.getUrlDecoder().decode(a))); doFinal(Base64.getUrlDecoder().decode(b)) }
        return GZIPInputStream(ByteArrayInputStream(z)).use { String(it.readBytes()) } }
    companion object { fun b64(b: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(b); fun norm(c: String) = c.substringAfter("#sync=").lowercase().replace(Regex("[^a-z0-9]"), "") }
}

object Sync {
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf(""); private set
    var last by mutableStateOf(0L); private set
    private lateinit var ctx: Context
    private val prefs get() = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private var keys: SyncKeys? = null; private var again = false; private var job: Job? = null
    val on get() = ::ctx.isInitialized && Secrets["sync"].isNotEmpty()
    fun init(c: Context) { ctx = c.applicationContext; keys = null; if (Store.damaged) prefs.edit().clear().putBoolean("first", true).apply() /* start over: download everything again */; Store.onChange = { Reminders.soon(); soon() } }
    fun soon() { if (!on) return; job?.cancel(); job = appScope.launch { delay(2500); run() } }
    private fun k() = keys ?: SyncKeys(Secrets["sync"]).also { keys = it }

    /** Connect with the code from the PC. The code is checked against the service first: a mistyped code would quietly start an empty, separate brain. */
    suspend fun connect(input: String): String {
        val code = SyncKeys.norm(input); if (code.length !in 16..64) return "That doesn’t look like a sync code. Copy it from Settings on your PC."
        val nk = SyncKeys(code)
        val r = try { Net.worker("/sync/pull", jo("token" to nk.token, "ts" to 0, "id" to "")) } catch (e: Exception) { return message(e) }
        if (r.list("items").isEmpty()) return "Nothing is stored under this code. Check it against the one on your PC, and that sync is on there."
        Secrets["sync"] = code; keys = nk; prefs.edit().clear().putBoolean("first", true).apply(); run(); return error
    }
    fun disconnect() { Secrets["sync"] = ""; keys = null; prefs.edit().clear().apply(); error = ""; last = 0 }

    suspend fun run() {
        if (!on) return; if (busy) { again = true; return }
        busy = true; again = false
        try { val first = prefs.getBoolean("first", false); if (first) Store.ageForFirstSync()
            pull(); if (first) { Store.afterFirstPull(); Store.saveNow(); prefs.edit().putBoolean("first", false).apply() }
            push(); error = ""; last = System.currentTimeMillis()
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) { busy = false; throw e }; error = message(e) }
        busy = false; if (again) soon()
    }
    private suspend fun pull() {
        var ts = prefs.getLong("ts", 0); var id = ""; val items = ArrayList<JSONObject>(); val del = HashMap<String, Long>(); var cfg: JSONObject? = null; val key = k()
        for (i in 0 until 500) { val r = Net.worker("/sync/pull", jo("token" to key.token, "ts" to ts, "id" to id)); val rows = r.list("items")
            withContext(Dispatchers.Default) { rows.forEach { x -> if (x.id == "_cfg") { if (!x.b("del")) cfg = x } else if (x.b("del")) del[x.id] = x.l("upd") else runCatching { JSONObject(key.dec(x.s("data"))) }.getOrNull()?.let { if (it.id == x.id) items += it } } }
            rows.lastOrNull()?.let { ts = it.l("ts"); id = it.id }; if (!r.b("more")) break }
        Store.merge(items, del, false); Store.saveNow() // on the phone's storage before the "read up to here" mark moves
        cfg?.let { c -> if (c.l("upd") > prefs.getLong("cfg", 0)) runCatching { JSONObject(key.dec(c.s("data"))) }.getOrNull()?.let { v -> if (v.s("ak").isNotEmpty()) { Secrets["ak"] = v.s("ak"); if (v.s("am").isNotEmpty()) Secrets["am"] = v.s("am") }; prefs.edit().putLong("cfg", c.l("upd")).apply() } }
        prefs.edit().putLong("ts", maxOf(0, ts - 10_000_000)).apply() // re-read the last 10 seconds next time, as the PC app does
    }
    private suspend fun push() {
        val key = k(); var batch = JSONArray(); var size = 0; val sent = ArrayList<Pair<String, Long>>()
        suspend fun send() { if (batch.length() == 0) return; Net.worker("/sync/push", jo("token" to key.token).put("items", batch)); sent.forEach { (i, u) -> if ((Store.get(i)?.l("updated") ?: Store.tomb[i] ?: 0L) == u) Store.dirty -= i }; Store.saveSoon(); batch = JSONArray(); size = 0; sent.clear() }
        for (i in Store.dirty.toList()) { val it = Store.get(i); val t = Store.tomb[i]
            if (!Regex("^[\\w\\-.~:@+]{1,190}$").matches(i)) { Store.dirty -= i; continue }
            val row = if (it != null) { val u = it.l("updated"); val j = Store.jsonOf(i)!!; val d = withContext(Dispatchers.Default) { key.enc(j) }; if (d.length > 1_900_000) { Store.dirty -= i; continue }; jo("id" to i, "upd" to u, "data" to d) }
                else if (t != null) jo("id" to i, "upd" to t, "del" to true) else { Store.dirty -= i; continue }
            if (batch.length() >= 100 || size + row.s("data").length > 4_000_000) send()
            batch.put(row); size += row.s("data").length; sent += i to row.l("upd") }
        send()
    }
    /** A file attached on another device (notebook sources, chat attachments). */
    suspend fun file(id: String): JSONObject? = runCatching { val sb = StringBuilder(); var n = 0; var total = 1; while (n < total) { val r = Net.worker("/sync/file/get", jo("token" to k().token, "id" to id, "n" to n)); total = r.optInt("total", 1).coerceAtMost(64); sb.append(r.s("data")); n++ }; withContext(Dispatchers.Default) { JSONObject(k().dec(sb.toString())) } }.getOrNull()
    suspend fun putFile(id: String, v: JSONObject) { if (!on) throw ApiError("no_sync", "Connect sync first, so the file can be stored."); val e = withContext(Dispatchers.Default) { k().enc(v.toString()) }; val parts = e.chunked(900_000); if (parts.size > 60) throw ApiError("too_large", "That file is too large."); parts.forEachIndexed { n, d -> Net.worker("/sync/file/put", jo("token" to k().token, "id" to id, "n" to n, "total" to parts.size, "data" to d)) } }
    fun message(e: Exception) = when ((e as? ApiError)?.code) { "network" -> "Couldn’t reach the sync service. It will try again."; "sync_not_configured" -> "Sync isn’t set up in Cloudflare yet."; else -> "Sync failed (${(e as? ApiError)?.code ?: e.javaClass.simpleName}). It will try again." }
}
