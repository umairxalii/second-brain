package io.github.umairxalii.secondbrain.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Release(val version: String, val url: String, val size: Long, val sha256: String, val notes: String)

/**
 * Updates from this repository's GitHub Releases. Phone releases are tagged "phone-v1.3" and marked as pre-release:
 * the PC app installs whatever GitHub calls the "latest" release, and a pre-release is never that.
 */
object Update {
    var api = "https://api.github.com/repos/umairxalii/second-brain/releases?per_page=100"
    var from = "https://github.com/umairxalii/second-brain/releases/download/"
    var found by mutableStateOf<Release?>(null); private set
    var working by mutableStateOf(false); private set
    var percent by mutableIntStateOf(0); private set
    var error by mutableStateOf("")
    private lateinit var ctx: Context
    private val prefs get() = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)
    private val file get() = File(ctx.cacheDir, "update.apk")
    fun init(c: Context) { ctx = c.applicationContext; found = null; error = ""; working = false; val r = runCatching { read(JSONObject(prefs.getString("found", "")!!)) }.getOrNull(); if (r != null && newer(r.version, current)) found = r else { prefs.edit().remove("found").apply(); file.delete() } }
    val current: String get() = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
    fun newer(a: String, b: String): Boolean { val x = a.split("."); val y = b.split("."); for (i in 0 until maxOf(x.size, y.size)) { val d = (x.getOrNull(i)?.toIntOrNull() ?: 0) - (y.getOrNull(i)?.toIntOrNull() ?: 0); if (d != 0) return d > 0 }; return false }
    fun pick(list: JSONArray): Release? { var best: Release? = null; list.objs().forEach { r -> val v = Regex("^phone-v(\\d+(?:\\.\\d+){1,3})$").find(r.s("tag_name"))?.groupValues?.get(1); val a = r.list("assets").find { it.s("name").endsWith(".apk") && it.s("browser_download_url").startsWith(from) }
        if (v != null && !r.b("draft") && a != null && (best == null || newer(v, best!!.version))) best = Release(v, a.s("browser_download_url"), a.l("size"), a.s("digest").removePrefix("sha256:"), r.s("body").trim().take(1500)) }; return best }
    private fun write(r: Release) = jo("v" to r.version, "u" to r.url, "s" to r.size, "h" to r.sha256, "n" to r.notes).toString()
    private fun read(j: JSONObject) = Release(j.s("v"), j.s("u"), j.l("s"), j.s("h"), j.s("n")).takeIf { it.url.startsWith(from) }

    /** Looks for a newer version, at most every 6 hours unless asked. Returns what to tell the user. */
    suspend fun check(asked: Boolean = false): String { if (working) return ""; if (!asked && System.currentTimeMillis() - prefs.getLong("at", 0) < 6 * 3600000L) return ""
        try { val r = Net.call(api, headers = mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "client")); if (!r.ok) throw ApiError("http"); val n = pick(JSONArray(r.text)); prefs.edit().putLong("at", System.currentTimeMillis()).apply(); val new = n?.takeIf { newer(it.version, current) }
            if (new != found) { file.delete(); error = "" }; found = new; prefs.edit().putString("found", new?.let(::write) ?: "").apply(); return if (new == null) "You’re on the latest version ($current)" else "Version ${new.version} is available"
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; return "Couldn’t check for updates. Check your internet." } }

    fun allowed() = ctx.packageManager.canRequestPackageInstalls()
    suspend fun install() { if (working) return; if (error.isNotEmpty()) check(true) /* the last try failed: a corrected file may be up by now */; val r = found ?: return; working = true; percent = 0; error = ""
        try { withContext(Dispatchers.IO) { if (!(file.exists() && good(file, r))) download(r) }
            val p = ctx.packageManager.getPackageArchiveInfo(file.path, 0); if (p != null && (p.packageName != ctx.packageName || p.longVersionCode <= ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode)) throw ApiError("wrong", "The downloaded file isn’t a newer version of this app, so it wasn’t installed.")
            Store.saveNow(); withContext(Dispatchers.IO) { hand() }
        } catch (e: Exception) { working = false; if (e is kotlinx.coroutines.CancellationException) throw e; error = (e as? ApiError)?.message ?: "The update couldn’t be downloaded. Check your internet and try again." } }
    private fun good(f: File, r: Release): Boolean { if (r.size > 0 && f.length() != r.size) return false; if (r.sha256.isEmpty()) return true; val md = MessageDigest.getInstance("SHA-256"); f.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }; return md.digest().joinToString("") { "%02x".format(it) }.equals(r.sha256, true) }
    private fun download(r: Release) { val c = Net.open(r.url, "GET", mapOf("User-Agent" to "client")); try { if (c.responseCode != 200) throw IOException("http"); var done = 0L; c.inputStream.use { i -> file.outputStream().use { o -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; done += n; if (done > 200_000_000) throw IOException("size"); o.write(b, 0, n); if (r.size > 0) percent = (done * 100 / r.size).toInt().coerceAtMost(100) } } } } finally { c.disconnect() }
        if (!good(file, r)) { file.delete(); throw ApiError("damaged", "The download was incomplete or changed on the way, so it wasn’t installed. Try again.") } }
    /** Hands the file to Android, which checks it is signed with the same key and asks the user to confirm. */
    private fun hand() { val pi = ctx.packageManager.packageInstaller; pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(ctx.packageName); setSize(file.length()); if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED) }; val id = pi.createSession(p)
        pi.openSession(id).use { s -> s.openWrite("app", 0, file.length()).use { o -> file.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            s.commit(PendingIntent.getBroadcast(ctx, 9, Intent(ctx, UpdateReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)).intentSender) } }
    @Suppress("DEPRECATION") fun result(i: Intent) { when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
        PackageInstaller.STATUS_PENDING_USER_ACTION -> { working = false; i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { runCatching { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { error = "Android’s install screen couldn’t be opened. Try again." } } }
        PackageInstaller.STATUS_SUCCESS -> working = false; PackageInstaller.STATUS_FAILURE_ABORTED -> working = false
        else -> { working = false; file.delete(); error = when (st) { PackageInstaller.STATUS_FAILURE_CONFLICT -> "This update is signed with a different key, so Android refused it. Nothing was changed."; PackageInstaller.STATUS_FAILURE_STORAGE -> "There isn’t enough free space on the phone."; else -> "Android couldn’t install the update. Nothing was changed. Try again." } } } }
    /** After an update Android closes the app, so say that it worked. */
    fun updated() { file.delete(); prefs.edit().remove("found").apply(); found = null; val nm = ctx.getSystemService(NotificationManager::class.java); nm.createNotificationChannel(NotificationChannel("update", "App updates", NotificationManager.IMPORTANCE_DEFAULT)); nm.notify(11, Notification.Builder(ctx, "update").setSmallIcon(R.drawable.ic_note).setContentTitle("Second Brain is updated").setContentText("You now have version $current. Tap to open.").setAutoCancel(true).setContentIntent(PendingIntent.getActivity(ctx, 11, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).build()) }
}
class UpdateReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = Update.result(i) }

@Composable fun UpdateCard() { val r = Update.found ?: return; val c = LocalContext.current; var allow by remember { mutableStateOf(false) }
    CardBox { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Bold("Update available: ${r.version}"); Hint(r.notes.ifEmpty { "You have ${Update.current}. Your data stays as it is." }) }; Spacer(Modifier.width(androidx.compose.ui.unit.Dp(10f)))
        if (!Update.working) Btn("Update", primary = true) { if (!Update.allowed()) { allow = true; runCatching { c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))) } } else { allow = false; appScope.launch { Update.install() } } } }
        if (Update.working) { Bar(Update.percent / 100f); Hint(if (Update.percent < 100) "Downloading… ${Update.percent}%" else "Installing. The app closes for a moment; open it again.") }; if (allow && !Update.working) Hint("One time only: switch on “Allow from this source”, come back here and tap Update again."); Err(Update.error) } }
