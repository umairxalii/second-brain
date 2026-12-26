package io.github.umairxalii.secondbrain.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Work that outlives a screen. An unexpected error is written to the phone's log instead of closing the app. */
val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.e("SecondBrain", "background work failed", e) })

/** All items, kept on the phone in one file. Same item format as the PC app. Use from the main thread only. */
object Store {
    private lateinit var file: File
    val items = LinkedHashMap<String, JSONObject>()
    val tomb = HashMap<String, Long>()
    val dirty = LinkedHashSet<String>()
    private val raw = HashMap<String, String>()
    var rev by mutableIntStateOf(0); private set
    var damaged = false; private set
    private var saveJob: Job? = null
    private val lock = Mutex()
    var onChange: () -> Unit = {}

    fun init(c: Context) {
        file = File(c.filesDir, "brain.json"); items.clear(); tomb.clear(); dirty.clear(); raw.clear()
        if (!file.exists()) return
        try {
            val j = JSONObject(file.readText())
            j.optJSONArray("items").objs().forEach { if (it.id.isNotEmpty()) { items[it.id] = it; raw[it.id] = it.toString() } }
            j.o("deleted").let { d -> d.keys().forEach { tomb[it] = d.optLong(it) } }
            dirty += j.strs("dirty")
        } catch (e: Exception) { damaged = true; file.copyTo(File(file.path + ".damaged-" + System.currentTimeMillis()), true) } // keep the unreadable copy; sync brings the rest back
        rev++
    }
    fun get(id: String): JSONObject? = items[id]
    fun jsonOf(id: String): String? = raw[id]

    /** Save an edited item. */
    fun touch(it: JSONObject) { it.put("updated", maxOf(System.currentTimeMillis(), it.l("updated") + 1)); put(it, true) }
    fun edit(id: String, f: JSONObject.() -> Unit) { items[id]?.let { it.f(); touch(it) } }
    fun create(vararg p: Pair<String, Any?>): JSONObject { val now = System.currentTimeMillis(); val it = jo("id" to uid(), "created" to now, "updated" to now); p.forEach { (k, v) -> it.put(k, if (v is Collection<*>) JSONArray(v) else v) }; put(it, true); return it }
    fun remove(id: String) { if (items.remove(id) == null) return; raw.remove(id); tomb[id] = System.currentTimeMillis(); dirty += id; changed() }
    fun restore(snap: JSONObject) { val copy = JSONObject(snap.toString()); tomb.remove(copy.id); copy.put("updated", maxOf(System.currentTimeMillis(), copy.l("updated") + 1)); put(copy, true) }
    private fun put(it: JSONObject, mark: Boolean) { items[it.id] = it; raw[it.id] = it.toString(); if (mark) dirty += it.id; changed() }
    fun changed() { rev++; saveSoon(); onChange() }

    /** Items from sync or a backup: the newest edit of each wins, exactly like the PC app. */
    fun merge(list: List<JSONObject>, deleted: Map<String, Long>, mark: Boolean): Boolean {
        var ch = false
        deleted.forEach { (id, ts) -> if ((tomb[id] ?: 0) < ts) tomb[id] = ts; val l = items[id]; if (l != null && l.l("updated") <= ts) { items.remove(id); raw.remove(id); ch = true; if (mark) dirty += id else dirty -= id } }
        list.forEach { it -> if (it.id.isEmpty() || (tomb[it.id] ?: -1) >= it.l("updated")) return@forEach
            val l = items[it.id]; if (l == null || it.l("updated") > l.l("updated")) { items[it.id] = it; raw[it.id] = it.toString(); ch = true; if (mark) dirty += it.id else dirty -= it.id } }
        if (ch) { rev++; saveSoon(); if (mark) onChange() else Reminders.soon() }
        return ch
    }
    /** Before the first sync on this phone: settings and day pages have the same id on every device, so what the PC has must win. */
    fun ageForFirstSync() { items.values.filter { fixedId(it.id) }.forEach { it.put("updated", 1L); raw[it.id] = it.toString() } }
    fun afterFirstPull() { items.values.filter { it.l("updated") == 1L }.forEach { it.put("updated", System.currentTimeMillis()); raw[it.id] = it.toString() }; dirty += items.keys; dirty += tomb.keys; saveSoon() }
    private fun fixedId(id: String) = id in setOf("hset", "nset", "conn", "cmem", "jprofile", "jcv", "ivsess", "chat") || Regex("^(h-|j-|review-|cp-).*").matches(id)

    fun saveSoon() { if (!::file.isInitialized) return; saveJob?.cancel(); saveJob = appScope.launch { delay(300); saveNow() } }
    suspend fun saveNow() {
        val it = raw.values.toList(); val del = JSONObject(tomb as Map<*, *>).toString(); val dr = JSONArray(dirty).toString()
        withContext(Dispatchers.IO) { lock.withLock { val t = File(file.path + ".tmp"); t.outputStream().use { o -> o.bufferedWriter().use { w -> w.write("{\"items\":["); it.forEachIndexed { i, s -> if (i > 0) w.write(","); w.write(s) }; w.write("],\"deleted\":$del,\"dirty\":$dr}"); w.flush(); o.fd.sync() } }
            if (!t.renameTo(file)) { t.copyTo(file, true); t.delete() } } }
    }
    fun backup(): String = JSONObject().put("app", "umair-second-brain").put("version", 2).put("savedAt", java.time.Instant.now().toString()).put("items", JSONArray(items.values)).put("deleted", JSONObject(tomb as Map<*, *>)).toString()
}

/** Private values (sync code, Claude key, Google keys), encrypted with a key that never leaves the phone's secure storage. */
object Secrets {
    private lateinit var ctx: Context
    private val prefs get() = ctx.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    internal var testKey: SecretKey? = null
    fun init(c: Context) { ctx = c.applicationContext }
    private fun key(): SecretKey { testKey?.let { return it }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; (ks.getKey("sb", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder("sb", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build()) }.generateKey() }
    operator fun get(k: String): String { val v = prefs.getString(k, null) ?: return ""; return runCatching { val b = Base64.decode(v, Base64.NO_WRAP); Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)); String(doFinal(b, 12, b.size - 12)) } }.getOrDefault("") }
    operator fun set(k: String, v: String) { if (v.isEmpty()) { prefs.edit().remove(k).apply(); return }; Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, key()); prefs.edit().putString(k, Base64.encodeToString(iv + doFinal(v.toByteArray()), Base64.NO_WRAP)).apply() } }
}
