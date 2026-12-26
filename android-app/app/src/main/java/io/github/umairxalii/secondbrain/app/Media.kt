package io.github.umairxalii.secondbrain.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.URLEncoder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Records through the phone's microphone in one-minute pieces; each is turned into text by the same helper as on the PC. */
object Recorder {
    var on by mutableStateOf(false); private set
    var finishing by mutableStateOf(false); private set
    var started by mutableStateOf(0L); private set
    var text by mutableStateOf(""); private set
    var error by mutableStateOf("")
    private lateinit var ctx: Context; private var mr: MediaRecorder? = null; private var loop: Job? = null; private val dir get() = File(ctx.filesDir, "rec")
    private var title = ""; private val prefs get() = ctx.getSharedPreferences("rec", Context.MODE_PRIVATE)
    fun init(c: Context) { ctx = c.applicationContext }
    /** Pieces left behind by an interrupted recording. */
    val unfinished get() = !on && !finishing && (dir.listFiles()?.isNotEmpty() == true || prefs.getString("text", "")!!.isNotEmpty())
    fun begin(t: String) { if (on || finishing) return; title = t; text = ""; error = ""; dir.mkdirs(); prefs.edit().putString("title", t).putString("text", "").putLong("at", System.currentTimeMillis()).apply(); started = System.currentTimeMillis(); on = true
        ctx.startForegroundService(Intent(ctx, RecordService::class.java)) }
    internal fun run() { try { piece() } catch (e: Exception) { fail("The microphone couldn’t be opened."); return }
        loop = appScope.launch { while (on) { delay(60000); if (on) { try { cut(); piece() } catch (e: Exception) { fail("Recording stopped unexpectedly. What was said so far is kept."); break }; send() } } } }
    private fun fail(m: String) { error = m; on = false; runCatching { mr?.release() }; mr = null; ctx.stopService(Intent(ctx, RecordService::class.java)) }
    private fun piece() { val f = File(dir, "${System.currentTimeMillis()}.m4a.part"); @Suppress("DEPRECATION") val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder(); r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioSamplingRate(16000); r.setAudioEncodingBitRate(32000); r.setOutputFile(f.path); r.prepare(); r.start(); mr = r }
    private fun cut() { runCatching { mr?.stop() }; mr?.release(); mr = null; dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.renameTo(File(it.path.removeSuffix(".part"))) } }
    private suspend fun send(): Boolean { for (f in dir.listFiles().orEmpty().filter { it.name.endsWith(".m4a") }.sortedBy { it.name }) { try { val at = f.name.substringBefore(".").toLong() - prefs.getLong("at", 0)
            val t = transcribe(f, "Transcript of a work call in Roman Urdu and English, written in Latin letters only. Topics: SEO, website, Google Search Console, keywords, content, client. " + text.takeLast(200)); if (t.isNotEmpty() && !noise.matches(t)) { text += (if (text.isEmpty()) "" else "\n") + "[${at / 60000}:${pad((at / 1000 % 60).toInt())}] $t"; prefs.edit().putString("text", text).commit() }; f.delete() } catch (e: ApiError) { error = "Some audio hasn’t been turned into text yet: ${e.message} It’s kept on the phone."; return false } }; return true }
    private val noise = Regex("^(thank you( (so much|very much))?|thanks( for watching)?|you|bye|okay|\\.+)[.!\\s]*$", RegexOption.IGNORE_CASE)
    suspend fun transcribe(f: File, prompt: String): String { val r = Net.call(Net.base + "/transcribe?prompt=" + URLEncoder.encode(prompt.take(700), "UTF-8"), "POST", f.readBytes(), mapOf("content-type" to "audio/mp4", "Origin" to SITE), 120000); if (!r.ok) throw ApiError("transcribe", r.json.s("error_description").ifEmpty { "Couldn’t turn the audio into text (${r.status})." }); return r.json.s("text").trim() }
    /** Stop, or pick up an unfinished recording. Returns the saved meeting's id, or "" if there is nothing yet. */
    suspend fun finish(): String { if (finishing) return ""; finishing = true; on = false; loop?.cancel(); try { cut(); ctx.stopService(Intent(ctx, RecordService::class.java)); if (text.isEmpty()) text = prefs.getString("text", "")!!; error = ""; if (!send()) return ""; if (text.isEmpty()) { error = "No speech was heard."; prefs.edit().clear().apply(); return "" }
            val mins = ((System.currentTimeMillis() - prefs.getLong("at", started)) / 60000).toInt(); val n = newMeeting(prefs.getString("title", "")!!.ifEmpty { "Meeting · " + shortDate(today()) + " " + fmtClock(nowMin()) }, text, "rec", "$mins min"); prefs.edit().clear().apply(); text = ""; Store.saveNow(); return n.id } finally { finishing = false } }
    fun discard() { dir.listFiles()?.forEach { it.delete() }; prefs.edit().clear().apply(); text = ""; error = "" }
}

/** Quick voice dictation (short clips in Capture & My Claude) using the same /transcribe helper as the PC. */
object VoiceClip {
    var recording by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf("")
    private var mr: MediaRecorder? = null
    private var file: File? = null

    fun start(c: Context) {
        if (recording || busy) return
        error = ""
        try {
            val f = File(c.cacheDir, "vc-${System.currentTimeMillis()}.m4a")
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(c.applicationContext) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(16000)
            r.setAudioEncodingBitRate(32000)
            r.setOutputFile(f.path)
            r.prepare(); r.start()
            mr = r; file = f; recording = true
        } catch (e: Exception) {
            runCatching { mr?.release() }; mr = null; file?.delete(); file = null
            error = "Couldn’t open the microphone."
        }
    }

    suspend fun stopAndTranscribe(): String {
        if (!recording) return ""
        recording = false; busy = true; error = ""
        val f = file
        try {
            runCatching { mr?.stop() }; runCatching { mr?.release() }; mr = null
            if (f == null || !f.exists() || f.length() < 400) return ""
            val cos = companies().take(8).joinToString(", ") { it.title }
            val prompt = "Short voice note in English or Roman Urdu (Latin letters only). Companies: $cos. Topics: SEO, tasks, calendar, reminders."
            val t = Recorder.transcribe(f, prompt).trim()
            return if (Regex("^(thank you|thanks|you|bye|okay|\\.+)[.!\\s]*$", RegexOption.IGNORE_CASE).matches(t)) "" else t
        } catch (e: Exception) {
            error = Claude.message(e); return ""
        } finally {
            f?.delete(); file = null; busy = false
        }
    }

    fun cancel() {
        recording = false; runCatching { mr?.stop() }; runCatching { mr?.release() }; mr = null; file?.delete(); file = null
    }
}
const val MARK = "--- Transcript ---\n"
fun newMeeting(title: String, text: String, how: String, dur: String = "") = Store.create("kind" to "note", "ntype" to "Meeting", "title" to title.take(200), "area" to "", "project" to "", "ctx" to null, "how" to how, "dur" to dur, "autoTitle" to true, "mtState" to "pending", "body" to MARK + text.take(120000))
fun transcriptOf(n: JSONObject) = n.s("body").let { b -> val i = b.indexOf(MARK); if (i >= 0) b.substring(i + MARK.length) else if (n.optJSONObject("mt") != null) "" else b }
/** Claude turns a transcript into a summary, decisions and action points, stored the same way as on the PC. */
suspend fun meetingNotes(id: String) { val n0 = Store.get(id) ?: return; val txt = transcriptOf(n0).trim(); if (txt.isEmpty()) throw ApiError("empty", "This meeting has no transcript.")
    val cos = jo("companies" to companies().map { jo("id" to it.id, "name" to it.title) }, "projects" to live("project").filter { it.s("status") != "done" }.map { jo("id" to it.id, "name" to it.title, "companyId" to it.s("area"), "site" to it.s("site"), "goal" to it.s("goal")) }).toString()
    val r = try { Claude.json(Claude.prompt("meeting", "TODAY" to DOW[dow(nowDT().toLocalDate())] + " " + today(), "COMPANIES" to cos, "TRANSCRIPT" to txt.take(180000)), 20000) } catch (e: ApiError) { Store.edit(id) { put("mtState", "error"); put("mtErr", e.message) }; throw e }
    Store.edit(id) { val old = optJSONObject("mt"); val mine = r.list("myActions").filter { it.title.isNotEmpty() }.take(40); val oth = r.list("othersActions").filter { it.title.isNotEmpty() }.take(40); fun link(l: List<JSONObject>, k: String) = l.forEach { a -> old?.list(k)?.find { it.s("taskId").isNotEmpty() && it.title == a.title }?.let { a.put("taskId", it.s("taskId")) } }
    link(mine, "myActions"); link(oth, "othersActions")
        val dec = r.strs("decisions").take(30); val ti = r.title.ifEmpty { "Meeting" }.take(200); val date = validDate(r.s("date")); put("mt", jo("title" to ti, "date" to date, "summary" to r.s("summary"), "decisions" to dec, "myActions" to mine, "othersActions" to oth, "weekPlan" to r.list("weekPlan"))); put("mtState", "done"); put("mtErr", ""); if (b("autoTitle")) put("title", (ti + if (date.isNotEmpty()) " — " + fmtDate(date) else "").take(200))
        if (validProj(s("project")).isEmpty()) mine.map { validProj(it.s("projectId")) }.find { it.isNotEmpty() }?.let { put("project", it) }; if (validCo(s("area")).isEmpty()) put("area", Store.get(s("project"))?.s("area")?.ifEmpty { null } ?: mine.map { validCo(it.s("companyId")) }.find { it.isNotEmpty() } ?: "")
        fun L(l: List<String>) = l.joinToString("\n") { "- $it" }.ifEmpty { "-" }
        put("body", "Summary\n${r.s("summary")}\n\nDecisions\n${L(dec)}\n\nMy action points\n${L(mine.map { it.title + if (validDate(it.s("due")).isNotEmpty()) " (due ${fmtDate(it.s("due"))})" else "" })}\n\nWaiting on others\n${L(oth.map { it.s("owner").ifEmpty { "?" } + ": " + it.title })}\n\n" + MARK + txt.take(120000)) } }
fun actionToTask(note: JSONObject, a: JSONObject, mine: Boolean) { if (Store.get(a.s("taskId")) != null) return; val mp = validProj(note.s("project")); val p = if (mine) validProj(a.s("projectId")).ifEmpty { mp } else mp; val co = validCo(if (mine) a.s("companyId") else "").ifEmpty { Store.get(p)?.s("area") ?: "" }.ifEmpty { validCo(note.s("area")) }; val own = a.s("owner").ifEmpty { "someone" }
    val t = Store.create("kind" to "task", "title" to (if (mine) a.title else "Follow up: $own — ${a.title}").take(300), "status" to "todo", "project" to p, "area" to co, "due" to validDate(a.s("due")), "priority" to (if (!mine) "low" else a.s("priority").takeIf { it in PRIO } ?: ""), "est" to a.s("estHours"), "body" to (if (mine) a.s("why").let { if (it.isEmpty()) "" else it + "\n" } else "Waiting on $own. ") + "From meeting: " + note.title, "prompt" to a.s("prompt").take(8000), "src" to note.id); a.put("taskId", t.id); Store.touch(note) }

class RecordService : Service() { override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int { getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "rec").setSmallIcon(R.drawable.ic_note).setContentTitle("Recording a meeting").setContentText("Tap to open Second Brain").setOngoing(true).setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).putExtra("route", "notetaker"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(7, n); Recorder.run(); return START_NOT_STICKY } }

/** Ayah-by-ayah recitation, saved on the phone as it plays. */
object Player { var ayah by mutableStateOf(0); private set; var playing by mutableStateOf(false); private set; var error by mutableStateOf(""); private var mp: MediaPlayer? = null; private var job: Job? = null
    val RECITERS = listOf("Alafasy_128kbps" to "Mishary Alafasy", "Abdurrahmaan_As-Sudais_192kbps" to "Sudais", "Husary_128kbps" to "Husary", "Abdul_Basit_Murattal_192kbps" to "Abdul Basit", "Saood_ash-Shuraym_128kbps" to "Shuraim", "MaherAlMuaiqly128kbps" to "Maher Al Muaiqly", "Minshawy_Murattal_128kbps" to "Minshawi", "Hudhaify_128kbps" to "Hudhaify")
    fun url(s: Int, a: Int, urdu: Boolean): String { val f = s.toString().padStart(3, '0') + a.toString().padStart(3, '0') + ".mp3"; return "https://everyayah.com/data/" + (if (urdu) "translations/urdu_shamshad_ali_khan_46kbps" else hset().s("qrRec").takeIf { r -> RECITERS.any { it.first == r } } ?: RECITERS[0].first) + "/" + f }
    fun play(list: List<Triple<Int, Int, Int>>, from: Int, urdu: Boolean, end: () -> Unit) { stop(); playing = true; error = ""; val q = list.dropWhile { it.first != from }.ifEmpty { list }.flatMap { if (urdu) listOf(it to false, it to true) else listOf(it to false) }
        job = appScope.launch { try { for ((x, u) in q) { ayah = x.first; val f = Net.saved(url(x.second, x.third, u)) { it.size > 500 }; one(f) }; playing = false; end() } catch (e: ApiError) { error = "Couldn’t load the audio. Check your internet."; playing = false } } }
    private suspend fun one(f: File) = kotlinx.coroutines.suspendCancellableCoroutine<Unit> { c -> val m = MediaPlayer(); mp = m; m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()); fun end() { m.release(); if (mp === m) mp = null; if (c.isActive) c.resumeWith(Result.success(Unit)) }; m.setOnCompletionListener { end() }; m.setOnErrorListener { _, _, _ -> end(); true }; c.invokeOnCancellation { appScope.launch { if (mp === m) { mp = null; runCatching { m.release() } } } }; try { m.setDataSource(f.path); m.prepare(); m.start() } catch (e: Exception) { f.delete(); end() } }
    fun stop() { job?.cancel(); mp?.let { runCatching { it.release() } }; mp = null; playing = false; ayah = 0 } }
