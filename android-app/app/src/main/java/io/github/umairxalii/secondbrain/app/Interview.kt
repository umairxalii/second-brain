package io.github.umairxalii.secondbrain.app

import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** What Claude writes, without long dashes. */
fun plainSay(t: String) = t.replace(Regex("\\s*—\\s*"), ", ")

/**
 * Interview helper, the same as on the website. Type a word or two of the question: a fast answer appears while it is written,
 * then the web is checked when the answer depends on current facts. The check only adds; words on screen never change.
 */
object Iv {
    class Live(val id: String, val cue: String) { val at = System.currentTimeMillis(); var text by mutableStateOf("") }
    class Look(val need: Boolean) { var text by mutableStateOf(""); var msg by mutableStateOf("Checking the web…"); var job: Job? = null }
    class Said(val q: String, val say: String, val points: List<String>, val web: String)

    val CHIPS = listOf("Tell me about yourself", "Technical SEO fundamentals", "Traffic dropped 40%", "Biggest SEO win", "Why are you leaving?", "Salary expectation", "Questions for us?")
    val MORE = listOf("Shorter" to "Shorter", "More detail" to "More detail", "Real example" to "Give a real example")
    private const val GAP = 3 * 3600000L // a longer pause means it was another interview
    private var prefs: SharedPreferences? = null
    var web by mutableStateOf(true); private set
    var live by mutableStateOf<Live?>(null); private set
    val looks = mutableStateMapOf<String, Look>()
    var q by mutableStateOf(""); var err by mutableStateOf(""); var tab by mutableStateOf("live"); var open by mutableStateOf("")
    var prepMsg by mutableStateOf(""); private set // empty when no cheat sheet is being written
    private var job: Job? = null; private var prepJob: Job? = null

    fun init(p: SharedPreferences) { prefs = p; web = p.getBoolean("ivweb", true); live = null; looks.clear(); q = ""; err = ""; tab = "live"; open = ""; prepMsg = "" }
    fun saveWeb(on: Boolean) { web = on; prefs?.edit()?.putBoolean("ivweb", on)?.apply(); if (on) log().firstOrNull()?.let { if (it.s("web") == "need" && it.s("more").isEmpty()) look(it.id) } }

    private fun ses() = fixed("ivsess", "ivsession", "job" to "", "notes" to "", "log" to JSONArray())
    fun log() = Store.get("ivsess")?.list("log").orEmpty()
    fun theJob() = Store.get(Store.get("ivsess")?.s("job") ?: "")?.takeIf { it.kind == "job" }
    fun sheet() = Store.get("ivsess")?.let { s -> s.optJSONObject("prep")?.takeIf { it.s("for") == s.s("job") } }
    private fun entry(id: String) = log().find { it.id == id }

    /** A new interview starts with a clean memory, so answers from another company never leak in. Returns the undo. */
    fun fresh(newJob: String? = null): () -> Unit {
        val s = ses(); val old = s.list("log"); val oldJob = s.s("job")
        job?.cancel(); live = null; looks.values.forEach { it.job?.cancel() }; looks.clear()
        if (newJob != null) s.put("job", newJob); s.put("log", JSONArray()); Store.touch(s); q = ""; err = ""; open = ""
        return { ses().let { it.put("log", ja(old)); it.put("job", oldJob); Store.touch(it) } }
    }
    fun setNotes(t: String) { ses().let { it.put("notes", t); Store.touch(it) } }

    /** Everything said so far in this interview, oldest first. */
    fun past(): List<JSONObject> { val out = ArrayList<JSONObject>(); var t = System.currentTimeMillis()
        for (x in log()) { if (x.s("say").isEmpty()) continue; if (t - x.l("at") > GAP) break; out += x; t = x.l("at") }
        return out.take(30).reversed() }

    fun context(): String { val s = Store.get("ivsess") ?: JSONObject(); val j = theJob(); val cv = j?.optJSONObject("cv")?.optJSONObject("cv")
        return "CANDIDATE PROFILE (the only source for facts about the candidate):\n\"\"\"\n${profile().take(24000)}\n\"\"\"\n" +
            (if (j != null) "THE JOB: ${listOf(j.s("role"), j.s("company"), j.s("location")).filter { it.isNotEmpty() }.joinToString(" · ")}\nJOB POST:\n\"\"\"\n${j.s("post").take(8000)}\n\"\"\"" else "(No specific job selected.)") +
            (if (cv != null) "\nTHE CV THEY SENT FOR THIS JOB (the interviewer has read it, so stay consistent with it):\n" + jo("headline" to cv.s("headline"), "summary" to cv.s("summary"), "experience" to cv.list("experience").map { jo("title" to it.s("title"), "company" to it.s("company"), "dates" to it.s("dates"), "bullets" to it.strs("bullets")) }, "skills" to cv.opt("skills")) else "") +
            (if (j != null && j.strs("about").isNotEmpty()) "\nABOUT THE COMPANY (found on the web when applying):\n" + j.strs("about").joinToString("\n") { "- $it" } else "") +
            (if (s.s("notes").isNotEmpty()) "\nNOTES ABOUT THIS INTERVIEW: ${s.s("notes").take(2000)}" else "") }
    private fun system(): String { val p = sheet(); val d = nowDT()
        return Claude.memory() + Claude.prompt("interviewLive", "DATE" to "${DOW[dow(d.toLocalDate())]} ${today()}", "WEB" to Claude.prompt(if (web) "interviewWebOn" else "interviewWebOff").trim(), "CONTEXT" to context(),
            "PREPARED" to if (p == null) "" else "PREPARED BEFOREHAND (stay consistent with it):\n" + jo("about_the_company" to p.strs("company"), "why_this_company" to p.s("why"), "about_yourself" to p.s("pitch"), "best_story" to p.strs("story"), "answers" to p.list("questions").take(12))) }
    private fun told(x: JSONObject) = "Q: ${x.s("q").ifEmpty { x.s("cue") }}\n\n" + listOf(x.s("say"), x.s("more"), x.s("fix").let { if (it.isEmpty()) "" else "Correction: $it" }, x.s("add")).filter { it.isNotEmpty() }.joinToString("\n") + "\nKEY: ${x.strs("points").joinToString(" | ")}\nWEB: no"
    private fun msgs(past: List<JSONObject>, cue: String) = past.flatMap { listOf(jo("role" to "user", "content" to it.s("cue").ifEmpty { it.s("q") }), jo("role" to "assistant", "content" to told(it))) } + jo("role" to "user", "content" to cue.take(1500))

    /** Reads the reply, also while it is still being written. */
    fun parse(t0: String, part: Boolean = false): Said {
        var q = ""; var points = emptyList<String>(); var w = "no"; val say = ArrayList<String>()
        val lines = t0.replace("\r", "").replace("**", "").split("\n").toMutableList()
        if (part && Regex("^\\s*(Q|K|KE|KEY|W|WE|WEB):?\\s*$").matches(lines.last())) lines.removeAt(lines.lastIndex)
        for (l in lines) {
            val mq = if (q.isEmpty() && say.all { it.isBlank() }) Regex("^\\s*Q:\\s*(.*)$").find(l) else null
            val mk = Regex("^\\s*KEY:\\s*(.*)$").find(l); val mw = Regex("^\\s*WEB:\\s*(\\w+)").find(l)
            if (mq != null) q = mq.groupValues[1].trim().take(300)
            else if (mk != null) points = mk.groupValues[1].split("|").map { it.trim().take(80) }.filter { it.isNotEmpty() }.take(4)
            else if (mw != null) w = mw.groupValues[1].lowercase().takeIf { it == "check" || it == "need" } ?: "no"
            else say += l.replace(Regex("^\\s*[-*•]\\s+"), "")
        }
        return Said(q, plainSay(say.joinToString("\n")).replace(Regex("\n{2,}"), "\n").trim().take(2400), points, w)
    }
    private fun keep(l: Live): JSONObject? { val x = parse(l.text); if (x.say.isEmpty()) return null; val s = ses()
        val e = jo("id" to l.id, "cue" to l.cue, "at" to l.at, "q" to x.q, "say" to x.say, "points" to x.points, "web" to x.web)
        s.put("log", ja((listOf(e) + s.list("log").filter { it.id != l.id }).take(60))); Store.touch(s); return e }
    private fun ready(): Boolean { if (!Claude.ready) { err = "Add your Claude API key in Settings first."; return false }
        if (profile().isBlank()) { err = "Add your profile on the Jobs page first, so answers use your real experience."; return false }; return true }

    fun ask(raw: String) {
        val cue = raw.trim(); if (cue.isEmpty() || !ready()) return
        live?.let { keep(it) }; job?.cancel() // the interviewer moved on: keep what was written and answer the new question
        val past = past(); val l = Live(uid(), cue); live = l; err = ""; q = ""; open = ""; tab = "live"
        job = appScope.launch {
            try {
                val r = Claude.streamEx(system(), ja(msgs(past, cue)), 1500, Claude.FAST, extra = jo("thinking" to jo("type" to "disabled"), "output_config" to jo("effort" to "low")), cache = true, onText = { l.text = it })
                if (r.stopReason == "refusal") throw ApiError("refused", "Claude declined to answer that one. Try other words.")
                if (live !== l) return@launch
                l.text = r.text; live = null; val e = keep(l) ?: throw ApiError("empty", "No answer came back. Tap Answer to try again.")
                if (e.s("web") != "no" && web) look(l.id)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (live != null && live !== l) return@launch
                live = null; val kept = entry(l.id) != null || keep(l) != null; if (q.isEmpty()) q = cue
                err = Claude.message(e) + if (kept) " The answer below may be cut short." else ""
            }
        }
    }

    /** Step two: "check" confirms, corrects or adds one line; "need" writes the rest of the answer. */
    fun look(id: String) {
        val x = entry(id) ?: return; if (id in looks) return
        val need = x.s("web") == "need"; val w = Look(need); looks[id] = w
        val m = msgs(past().filter { it.l("at") < x.l("at") }, x.s("cue").ifEmpty { x.s("q") }) + jo("role" to "assistant", "content" to told(x)) + jo("role" to "user", "content" to Claude.prompt(if (need) "interviewNeed" else "interviewCheck").trim())
        w.job = appScope.launch {
            var done: (JSONObject.() -> Unit)? = null
            try {
                val r = Claude.streamEx(system(), ja(m), 4000, spec = ToolSpec(listOf(jo("type" to "web_search_20250305", "name" to "web_search", "max_uses" to 3)), emptyList(), emptyList()), extra = jo("output_config" to jo("effort" to "low")), cache = true, onStatus = { if (it.isNotEmpty()) w.msg = it }, onText = { w.text = it })
                val none = ApiError("noweb"); if (r.sources.isEmpty() || r.stopReason == "refusal") throw none
                val src = r.top(3)
                if (need) { val p = parse(fromQ(r.text)); if (p.say.isEmpty()) throw none; done = { put("more", p.say); if (p.points.isNotEmpty()) put("points", ja(p.points)); put("chk", "ok"); put("src", ja(src)) } }
                else { val f = Regex("(FIX|ADD):\\s*([\\s\\S]+)$").find(r.text.substring(maxOf(r.text.lastIndexOf("FIX:"), r.text.lastIndexOf("ADD:"), 0)))
                    done = { if (f != null) put(if (f.groupValues[1] == "FIX") "fix" else "add", plainSay(f.groupValues[2]).replace(Regex("\\s+"), " ").trim().take(500)); put("chk", "ok"); put("src", ja(src)) } }
            } catch (e: Exception) { if (e is CancellationException) throw e; val why = if (e is ApiError && e.code == "noweb") "" else Claude.message(e); done = { put("chk", "no"); put("why", why) } }
            if (looks[id] !== w) return@launch
            looks.remove(id); entry(id)?.let { e -> done?.invoke(e); Store.touch(ses()) }
        }
    }
    fun fromQ(t: String) = t.indexOf("Q:").let { if (it < 0) t else t.substring(it) }

    /** Before the interview: research the company, then write the cheat sheet the live answers stay consistent with. */
    fun prepare() {
        if (prepMsg.isNotEmpty() || !ready()) return
        val j = theJob(); val co = j?.s("company") ?: ""; val jobId = Store.get("ivsess")?.s("job") ?: ""; val on = web; err = ""
        val writing = "Writing your cheat sheet…"; prepMsg = if (on && co.isNotEmpty()) "Researching $co…" else writing
        fun ask(w: Boolean) = Claude.prompt("interview", "CONTEXT" to context(),
            "RESEARCH" to if (w) "\n" + Claude.prompt("interviewResearch", "COMPANY" to if (co.isEmpty()) "" else Claude.prompt("interviewCompany", "NAME" to co).trim() + " ").trim() else "",
            "COMPANYRULE" to if (w) "4 to 6 short facts about the company that help in this interview, with dates where they matter. Only what the web pages or the job post say." else "up to 4 short facts about the company, only from the job post.")
        prepJob = appScope.launch {
            try {
                var r: JSONObject? = null; var src = emptyList<JSONObject>(); var miss = false
                if (on) try { val a = Claude.webJson(ask(true), 12000) { prepMsg = it.ifEmpty { writing } }; r = a.data; src = a.sources; miss = !a.searched }
                catch (e: Exception) { if (e is CancellationException || Claude.fatal(e)) throw e; miss = true; prepMsg = writing }
                val d = r ?: Claude.json(ask(false), 10000)
                fun l(k: String, n: Int) = d.strs(k).map { plainSay(it).take(600) }.take(n)
                val s = ses(); s.put("prep", jo("company" to l("company", 6), "why" to plainSay(d.s("why")).take(900), "pitch" to plainSay(d.s("pitch")).take(1500), "questions" to d.list("questions").map { jo("q" to it.s("q").take(300), "a" to plainSay(it.s("a")).take(1500)) }.filter { it.s("q").isNotEmpty() && it.s("a").isNotEmpty() }.take(12),
                    "story" to l("story", 6), "ask" to l("ask", 6), "watch" to l("watch", 4), "src" to src, "web" to (on && !miss), "for" to jobId, "at" to System.currentTimeMillis())); Store.touch(s)
                Nav.say(if (on && miss) "Cheat sheet ready, without web research this time" else "Cheat sheet ready"); prepMsg = ""
            } catch (e: Exception) { if (e is CancellationException) throw e; err = Claude.message(e); prepMsg = "" }
        }
    }
    fun stopPrep() { prepJob?.cancel(); prepMsg = "" }
}

/** Links to the pages an answer came from, shown by site name. */
@Composable fun Sources(l: List<JSONObject>) { val c = LocalContext.current
    l.filter { it.s("url").startsWith("https://") }.forEach { x -> val u = x.s("url")
        Box(Modifier.heightIn(min = 48.dp).clickable { openUrl(c, u) }, Alignment.CenterStart) { Text(runCatching { URI(u).host.removePrefix("www.") }.getOrNull() ?: u.take(40), color = C.accent, fontSize = 13.sp, textDecoration = TextDecoration.Underline, maxLines = 1) } } }

@Composable private fun Say(t: String, big: Boolean) = Column(verticalArrangement = Arrangement.spacedBy(if (big) 10.dp else 6.dp)) { t.split("\n").filter { it.isNotBlank() }.forEach { Text(it.trim(), fontSize = if (big) 20.sp else 16.sp, lineHeight = if (big) 29.sp else 24.sp) } }
@Composable private fun Part(title: String, t: String, big: Boolean, color: Color = C.accent) { if (t.isNotEmpty()) { HorizontalDivider(color = C.line); Text(title, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold); Say(t, big) } }

@OptIn(ExperimentalLayoutApi::class) @Composable private fun AnswerBody(x: JSONObject, big: Boolean) {
    val w = Iv.looks[x.id]; val more = x.s("more").ifEmpty { if (w?.need == true && "Q:" in w.text) Iv.parse(Iv.fromQ(w.text), true).say else "" }
    if (x.s("fix").isNotEmpty() && big) Chip("Correction below", C.orange)
    Say(x.s("say"), big); Part("Then say", more, big); Part("Correct this", x.s("fix"), big, C.orange); Part("You can add", x.s("add"), big)
    if (x.strs("points").isNotEmpty()) Wrap { x.strs("points").forEach { Chip(it, C.accent) } }
    when { w != null -> Spin(w.msg)
        x.s("chk") == "ok" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Hint("Checked on the web", Modifier.align(Alignment.CenterVertically)); Sources(x.list("src")) }
        x.s("chk") == "no" -> { Hint(x.s("why").ifEmpty { "The web check didn’t find a clear source." }); Btn("Check again") { Iv.look(x.id) } }
        x.s("web") == "need" && !Iv.web -> { Hint("This needs today’s information."); Btn("Turn on web check") { Iv.saveWeb(true) } } }
}

@Composable fun InterviewScreen() { Store.rev
    val s = Store.get("ivsess") ?: JSONObject(); val list = rememberLazyListState(); val keys = LocalSoftwareKeyboardController.current; val live = Iv.live; val log = Iv.log()
    fun started(undo: () -> Unit, m: String) = Nav.say(m, "Undo", undo)
    fun ask(t: String) { keys?.hide(); Iv.ask(t) } // the keyboard goes away so the whole answer is visible; the cursor stays, or Enter would press the Back button next
    LaunchedEffect(live?.id) { if (live != null) list.animateScrollToItem(3) } // brings the question box and the answer to the top
    if (Iv.tab == "live" && (live != null || log.isNotEmpty())) { val v = LocalView.current; DisposableEffect(v) { v.keepScreenOn = true; onDispose { v.keepScreenOn = false } } } // the screen must not go dark while reading an answer
    Page("Interview", state = list, actions = { if (Iv.tab == "live" && log.isNotEmpty()) Btn("New interview") { started(Iv.fresh(), "New interview started") } }) {
        one { NeedKey() }
        one { Choices(listOf("live" to "Live", "prep" to "Prepare"), Iv.tab) { Iv.tab = it } }
        one { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pick("Job", s.s("job"), listOf("" to "No specific job") + live("job").sortedByDescending { it.l("created") }.take(40).map { it.id to it.title }, Modifier.weight(1f)) { v -> if (v != s.s("job")) { val had = log.isNotEmpty(); val undo = Iv.fresh(v); if (had) started(undo, "New interview started for this job") } }
            Choice(if (Iv.web) "Web check on" else "Web check off", Iv.web) { Iv.saveWeb(!Iv.web) } } }
        if (Iv.tab == "prep") prepare(s) else {
            one("ask") { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Input(Iv.q, { Iv.q = it }, "One or two words", Modifier.weight(1f).testTag("iv-q"), done = { ask(Iv.q) }); Btn("Answer", Modifier.padding(top = 8.dp), true, Iv.q.isNotBlank() && Claude.ready) { ask(Iv.q) } } }
            if (Iv.err.isNotEmpty()) one { Err(Iv.err) }
            val cur = log.firstOrNull()
            if (live != null) one("cur") { val p = Iv.parse(live.text, true); CardBox(Modifier.testTag("iv-cur")) { Hint(p.q.ifEmpty { live.cue }); if (p.say.isEmpty()) Spin("Thinking…") else AnswerBody(jo("id" to live.id, "say" to p.say, "points" to p.points), true) } }
            else if (cur != null) one("cur") { CardBox(Modifier.testTag("iv-cur")) { Hint(cur.s("q").ifEmpty { cur.s("cue") }); AnswerBody(cur, true); Wrap { Iv.MORE.forEach { (l, t) -> Btn(l, on = Claude.ready) { ask(t) } } } } }
            else one { CardBox { Hint("Type what they are asking and read the answer aloud. Follow-ups work too: “why” or “which tools” carries on from the last question."); Wrap { Iv.CHIPS.forEach { t -> Choice(t, false) { ask(t) } } } } }
            val prev = (if (live != null) log else log.drop(1)).take(30)
            if (prev.isNotEmpty()) { head("Earlier in this interview", prev.size)
                prev.forEach { x -> one(x.id) { val on = Iv.open == x.id; CardBox(onClick = { Iv.open = if (on) "" else x.id }) { Row(verticalAlignment = Alignment.CenterVertically) { Text(x.s("q").ifEmpty { x.s("cue") }, Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp); Icon(if (on) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (on) "Hide answer" else "Show answer", tint = C.muted) }; if (on) AnswerBody(x, false) } } } }
            if (live != null || cur != null) one("room") { Spacer(Modifier.fillParentMaxHeight(.82f)) } // room to bring the question box to the top even when the answer is short
        }
    }
}
@OptIn(ExperimentalLayoutApi::class) private fun androidx.compose.foundation.lazy.LazyListScope.prepare(s: JSONObject) {
    val co = Iv.theJob()?.s("company") ?: ""; val p = Iv.sheet()
    one("notes") { CardBox { Saved("iv-notes", s.s("notes"), "Notes: which round, who, focus", lines = 2) { Iv.setNotes(it) }
        Hint(if (Iv.web && co.isNotEmpty()) "Looks up $co on the web first." else if (Iv.theJob() != null) "Uses your profile and the job post." else "Uses your profile.")
        if (Iv.prepMsg.isNotEmpty()) { Spin(Iv.prepMsg); Btn("Cancel", Modifier.fillMaxWidth()) { Iv.stopPrep() } } else Btn(if (p == null) "Prepare me" else "Prepare again", Modifier.fillMaxWidth(), true, Claude.ready) { Iv.prepare() }; Err(Iv.err) } }
    if (p == null) return
    fun block(key: String, t: String, l: List<String>, color: Color? = null, more: @Composable ColumnScope.() -> Unit = {}) { if (l.any { it.isNotBlank() }) one(key) { CardBox { Bold(t); l.filter { it.isNotBlank() }.forEach { Text(if (l.size > 1) "• $it" else it, fontSize = 16.sp, lineHeight = 24.sp, color = color ?: C.text) }; more() } } }
    head("Cheat sheet")
    block("p-co", "About the company", p.strs("company")) { if (p.list("src").isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Sources(p.list("src")) } }
    block("p-why", "Why do you want to work here?", listOf(p.s("why"))); block("p-you", "Tell me about yourself", listOf(p.s("pitch"))); block("p-story", "Your best story for this role", p.strs("story"))
    if (p.list("questions").isNotEmpty()) { head("Likely questions", p.list("questions").size); p.list("questions").forEachIndexed { i, x -> one("pq$i") { var on by remember { mutableStateOf(false) }; CardBox(onClick = { on = !on }) { Row(verticalAlignment = Alignment.CenterVertically) { Text(x.s("q"), Modifier.weight(1f), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium); Icon(if (on) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (on) "Hide answer" else "Show answer", tint = C.muted) }; if (on) Text(x.s("a"), fontSize = 16.sp, lineHeight = 24.sp) } } } }
    block("p-ask", "Ask them", p.strs("ask")); block("p-watch", "Careful with", p.strs("watch"), C.orange)
}
