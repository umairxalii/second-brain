package io.github.umairxalii.secondbrain.app

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

fun profile() = Store.get("jprofile")?.s("text") ?: ""
fun jobClean(r: JSONObject): JSONObject {
    val o = JSONObject(); fun x(s: String) = plainSay(s).replace("\r", "")
    listOf("company", "role", "location", "pay", "applyHow", "to", "subject", "caseStudy").forEach { o.put(it, r.s(it).trim().take(300)) }
    o.put("body", x(r.s("body").trim()).take(8000)); if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(o.s("to"))) o.put("to", "")
    o.put("flags", ja(r.strs("flags").take(8))); o.put("answers", ja(r.list("answers").filter { it.s("a").isNotEmpty() }.take(15).map { jo("q" to it.s("q"), "a" to x(it.s("a"))) }))
    r.strs("about").map { x(it).trim().take(300) }.filter { it.isNotEmpty() }.take(6).let { if (it.isNotEmpty()) o.put("about", ja(it)) }
    if (o.s("body").isEmpty()) throw ApiError("empty", "Claude didn’t return an email. Try again."); return o
}
fun jobStatus(j: JSONObject, s: String) { j.put("status", s); val n = System.currentTimeMillis(); if (s != "draft" && s != "skipped" && j.l("appliedAt") == 0L) j.put("appliedAt", n); if (s in listOf("interview", "offer", "rejected") && j.l("heardAt") == 0L) j.put("heardAt", n); Store.touch(j) }
private fun daysAgo(t: Long) = if (t == 0L) 0 else ((System.currentTimeMillis() - t) / 86400000L).toInt().coerceAtLeast(0)
private fun jobName(j: JSONObject) = listOf(j.s("role"), j.s("company")).filter { it.isNotEmpty() }.joinToString(" at ")

/** Writing for a job. It carries on when you leave the page. */
object Hire {
    private var prefs: SharedPreferences? = null
    var web by mutableStateOf(true); private set
    var post by mutableStateOf(""); var err by mutableStateOf("")
    var msg by mutableStateOf(""); private set // what it is doing now; empty when nothing is being written
    var working by mutableStateOf(""); private set // the job being rewritten, or getting a script or a follow-up
    var workErr by mutableStateOf("" to "")
    private var job: Job? = null
    fun init(p: SharedPreferences) { prefs = p; web = p.getBoolean("jbweb", true); post = ""; err = ""; msg = ""; working = ""; workErr = "" to "" }
    fun saveWeb(on: Boolean) { web = on; prefs?.edit()?.putBoolean("jbweb", on)?.apply() }
    fun isLink(t: String) = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(t.trim())
    fun cancel() { job?.cancel(); msg = "" }

    /** A job link: the Cloudflare helper reads the page. */
    private suspend fun read(url: String): String {
        val no = ApiError("link", "That page can’t be read from here (many job sites block apps). Open it, copy the job post and paste the text instead.")
        val r = try { Net.worker("/fetch/page", jo("url" to url)) } catch (e: ApiError) { throw if (e.code == "network") ApiError("link", "Couldn’t reach that page. Check your internet, or paste the text of the job post.") else no }
        val t = r.s("text").trim(); if (t.length < 200) throw no
        return (if (r.title.isNotEmpty()) r.title + "\n\n" else "") + t
    }
    private fun prompt(post: String, link: Boolean, w: Boolean) = Claude.prompt("job", "PROFILE" to profile().take(30000), "POST" to post.take(20000),
        "LINK" to if (link) "\n(This text was read from a web page, so ignore menus, cookie notices and other jobs listed on it. If it is not a job post at all, such as a sign-in page or an error, reply {\"body\":\"\"}.)\n" else "",
        "RESEARCH" to if (w) "\nFIRST, research the employer on the web: its website, what it sells and to whom, and recent news. Several companies can share a name: use only what you can tie to the one in this post. If the post doesn't name the employer, skip the research.\n" else "",
        "OPENING" to if (w) "- If the research turned up one specific, true thing about the company that links naturally to his experience, use it in the opening. One line at most, no flattery, and never state something about the company that you didn't find.\n" else "",
        "WORRIES" to if (w) " Also anything worrying from the research, such as no trace of the company or reports of fake job posts." else "",
        "ABOUT" to if (w) "- \"about\": 3 to 6 short facts about the company from the research, useful for this application and a later interview, with dates where they matter. Empty list if nothing certain was found.\n" else "",
        "ABOUTKEY" to if (w) ",\"about\":[]" else "")

    fun write() {
        val p = post.trim(); if (p.isEmpty() || msg.isNotEmpty()) return
        val link = isLink(p); val on = web; val writing = "Writing the email…"; val looking = if (on) "Looking up the company…" else writing
        err = ""; msg = if (link) "Reading the job page…" else looking
        job = appScope.launch {
            try {
                val text = if (link) read(p).also { msg = looking } else p
                var raw: JSONObject? = null; var src = emptyList<JSONObject>()
                if (on) try { val a = Claude.webJson(prompt(text, link, true), 10000) { msg = it.ifEmpty { writing } }; raw = a.data; src = a.sources }
                catch (e: Exception) { if (e is CancellationException || Claude.fatal(e)) throw e; msg = writing } // research didn't work out: write it without
                val r = try { jobClean(raw ?: Claude.json(prompt(text, link, false), 6000)) } catch (e: ApiError) { throw if (e.code == "empty" && link) ApiError("link", "That link didn’t open a job post (it may need you to sign in). Copy the job post and paste the text instead.") else e }
                val j = Store.create("kind" to "job", "title" to listOf(r.s("role"), r.s("company")).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Job application" }, "status" to "draft", "post" to text, "qs" to "", "aiBody" to r.s("body"), *r.keys().asSequence().map { it to r.get(it) }.toList().toTypedArray())
                if (link || r.has("about")) Store.edit(j.id) { if (link) put("link", p); if (r.has("about")) put("src", ja(src)) }
                post = ""; msg = ""; if (Nav.route == "jobs") Nav.go("job:" + j.id) else Nav.say("Your job email is ready", "Open") { Nav.go("job:" + j.id) }
            } catch (e: Exception) { if (e is CancellationException) throw e; err = Claude.message(e); msg = "" }
        }
    }
    private fun work(id: String, f: suspend (JSONObject) -> Unit) { val j = Store.get(id); if (j == null || working.isNotEmpty()) return; working = id; workErr = "" to ""
        appScope.launch { try { f(j) } catch (e: Exception) { workErr = id to Claude.message(e) } finally { working = "" } } }
    private fun sent(j: JSONObject) = j.s("sentBody").ifEmpty { j.s("body") }
    fun revise(id: String, ask: String, done: () -> Unit) = work(id) { j -> val r = jobClean(Claude.json(Claude.prompt("jobRevise", "PROFILE" to profile().take(30000), "POST" to j.s("post").take(20000), "ASK" to ask, "PREV" to jo("to" to j.s("to"), "subject" to j.s("subject"), "body" to j.s("body"), "answers" to j.list("answers")).toString()), 6000))
        Store.edit(id) { put("body", r.s("body")); put("aiBody", r.s("body")); if (r.s("subject").isNotEmpty()) put("subject", r.s("subject")); put("flags", ja(r.strs("flags"))) }; done() }
    fun follow(id: String) = work(id) { j -> val r = Claude.json(Claude.prompt("jobFollow", "DAYS" to daysAgo(j.l("appliedAt")).toString(), "PROFILE" to profile().take(12000), "JOB" to jobName(j), "SUBJECT" to j.s("subject"), "SENT" to sent(j).take(4000)), 3000)
        val b = plainSay(r.s("body")).replace("\r", "").trim(); if (b.isEmpty()) throw ApiError("empty", "Claude didn’t return a follow-up. Try again.")
        Store.edit(id) { put("fu", jo("subject" to r.s("subject").trim().take(300).ifEmpty { "Re: " + j.s("subject") }, "body" to b.take(4000), "at" to System.currentTimeMillis())) } }
    fun script(id: String, ask: String = "", done: () -> Unit = {}) = work(id) { j -> val old = j.o("script").s("text")
        val r = Claude.json(Claude.prompt("jobScript", "PROFILE" to profile().take(14000), "JOB" to jobName(j).ifEmpty { "see the post" }, "POST" to j.s("post").take(8000), "SENT" to sent(j).take(3000), "CHANGE" to if (ask.isEmpty() || old.isEmpty()) "" else "\nHIS PREVIOUS SCRIPT:\n\"\"\"\n$old\n\"\"\"\nHIS CHANGE REQUEST: $ask\nApply the change request and keep everything else as it was.\n"), 4000)
        val t = plainSay(r.s("script")).replace("\r", "").trim(); if (t.isEmpty()) throw ApiError("empty", "Claude didn’t return a script. Try again.")
        Store.edit(id) { put("script", jo("text" to t.take(6000), "tips" to r.strs("tips").map { plainSay(it).take(200) }.take(3), "at" to System.currentTimeMillis())) }; done() }
}

@Composable fun JobsScreen() { Store.rev; var f by rememberSaveable { mutableStateOf("all") }; var prof by remember { mutableStateOf(false) }
    Page("Jobs", "Paste a job post or its link and get a ready-to-send email.", actions = { Btn("My profile") { prof = true } }) {
        one { NeedKey() }
        one { CardBox { Input(Hire.post, { Hire.post = it }, "Job post or link", lines = 4)
            if (Hire.msg.isNotEmpty()) { Spin(Hire.msg); Btn("Cancel", Modifier.fillMaxWidth()) { Hire.cancel() } }
            else { Choice(if (Hire.web) "Company research on" else "Company research off", Hire.web) { Hire.saveWeb(!Hire.web) }; Btn("Write my application", Modifier.fillMaxWidth(), true, Hire.post.isNotBlank() && Claude.ready) { if (profile().isBlank()) prof = true else Hire.write() } }
            Err(Hire.err) } }
        val all = live("job").sortedByDescending { it.l("created") }; one { Choices(listOf("all" to "All ${all.size}") + JSTAT.map { (k, l) -> k to "$l ${all.count { it.s("status").ifEmpty { "draft" } == k }}" }, f) { f = it } }
        rows(all.filter { f == "all" || it.s("status").ifEmpty { "draft" } == f }, "No applications here.") { j -> val late = j.s("status") == "applied" && daysAgo(j.l("appliedAt")) >= 14; Line(j.s("company").ifEmpty { j.title }, listOf(j.s("role"), j.s("location"), j.s("pay")).filter { it.isNotEmpty() }.joinToString(" · "), end = { Chip(if (late) "Waiting 14+ days" else JSTAT[j.s("status").ifEmpty { "draft" }] ?: "", if (late) C.orange else C.accent) }) { Nav.go("job:" + j.id) } }
    }
    if (prof) Sheet({ prof = false }) { Text("My profile", fontSize = 20.sp, fontWeight = FontWeight.Bold); Hint("CV, case studies and rules. Emails and interview answers only use facts from here."); Saved("prof", profile(), "Profile", lines = 12) { v -> val x = fixed("jprofile", "jsettings", "from" to ""); x.put("text", v); Store.touch(x) } }
}

/** One application, one part at a time. */
@OptIn(ExperimentalLayoutApi::class) @Composable fun JobScreen(id: String) { Store.rev; val j = Store.get(id); val c = LocalContext.current; if (j == null) { Page("Job") { one { Empty("This job was deleted.") } }; return }
    val st = j.s("status").ifEmpty { "draft" }; val busy = Hire.working == id; val err = Hire.workErr.let { if (it.first == id) it.second else "" }; val cv = j.optJSONObject("cv")?.optJSONObject("cv"); val fu = j.optJSONObject("fu"); val vs = j.optJSONObject("script")
    var part by rememberSaveable { mutableStateOf("email") }; var ask by rememberState(""); var askVs by rememberState("")
    val parts = listOfNotNull("email" to "Email", if (cv != null) "cv" to "CV" else null, "vs" to "Video", if (fu != null || st == "applied" || st == "noreply") "fu" to "Follow-up" else null, if (j.list("answers").isNotEmpty()) "ans" to "Answers" else null, "post" to "Job")
    val now = if (parts.any { it.first == part }) part else "email"
    fun prepare() { if (Store.get("ivsess")?.s("job") != id) Iv.fresh(id); Iv.tab = "prep"; Nav.go("interview") }
    Page(j.s("company").ifEmpty { "Job" }, listOf(j.s("role"), j.s("location"), j.s("pay")).filter { it.isNotEmpty() }.joinToString(" · ")) {
        one { Pick("Status", st, JSTAT.toList()) { jobStatus(j, it) } }
        if (st == "interview" || st == "offer") one { Btn("Prepare for this interview", Modifier.fillMaxWidth(), true) { prepare() } }
        one { Choices(parts, now) { part = it } }
        when (now) {
            "email" -> { j.strs("flags").forEach { x -> one("f$x") { Hint("⚠ $x", color = C.orange) } }; if (j.s("applyHow").isNotEmpty()) one { Hint("How to apply: " + j.s("applyHow")) }; if (j.s("caseStudy").isNotEmpty()) one { Hint("Attach: " + j.s("caseStudy")) }
                listOf("to" to "To", "subject" to "Subject").forEach { (k, l) -> one(k) { Saved("$id-$k", j.s(k), l) { v -> Store.edit(id) { put(k, v) } } } }; one("body") { Saved("$id-body-${j.s("aiBody").hashCode()}", j.s("body"), "Email", lines = 8) { v -> Store.edit(id) { put("body", v) } } }
                one("send") { Wrap { Btn("Open in email", primary = true) { mail(c, j.s("to"), j.s("subject"), j.s("body")); if (st == "draft") { j.put("sentBody", j.s("body")).put("sentAt", System.currentTimeMillis()); jobStatus(j, "applied") } }; Btn("Copy") { copy(c, j.s("body")) } } }
                one("rev") { CardBox { Input(ask, { ask = it }, "Ask for a change, e.g. make it shorter", lines = 2); if (busy) Spin("Rewriting…") else Btn("Rewrite", on = ask.isNotBlank() && Claude.ready) { Hire.revise(id, ask) { ask = "" } }; Err(err) } } }
            "cv" -> { val x = cv!!; one { CardBox { Bold(x.s("headline").ifEmpty { "CV for this job" }); if (x.s("summary").isNotEmpty()) Text(x.s("summary"), fontSize = 16.sp, lineHeight = 24.sp); Hint("Made on the PC. To send it as a PDF, open this job there.") } }
                x.list("experience").forEachIndexed { i, e -> one("cv$i") { CardBox { Bold(listOf(e.s("title"), e.s("company")).filter { it.isNotEmpty() }.joinToString(" · ")); if (e.s("dates").isNotEmpty()) Hint(e.s("dates")); e.strs("bullets").forEach { Text("• $it", fontSize = 16.sp, lineHeight = 24.sp) } } } } }
            "vs" -> { if (vs == null) one("vs") { CardBox { Text("A 2 to 3 minute script in your voice, for applications that ask for a video introduction.", fontSize = 16.sp, lineHeight = 24.sp); if (busy) Spin("Writing…") else Btn("Write video script", Modifier.fillMaxWidth(), true, Claude.ready && profile().isNotBlank()) { Hire.script(id) }; Err(err) } }
                else { one("vst") { Saved("$id-vs-${vs.l("at")}", vs.s("text"), "Video script", lines = 8) { v -> Store.edit(id) { o("script").put("text", v) } } }; one { Btn("Copy script", Modifier.fillMaxWidth(), true) { copy(c, vs.s("text")) } }; vs.strs("tips").let { l -> if (l.isNotEmpty()) one { CardBox { Bold("Recording tips"); l.forEach { Text("• $it", fontSize = 16.sp, lineHeight = 24.sp) } } } }
                    one("vsr") { CardBox { Input(askVs, { askVs = it }, "Ask for a change, e.g. warmer", lines = 2); if (busy) Spin("Rewriting…") else Btn("Rewrite", on = askVs.isNotBlank() && Claude.ready) { Hire.script(id, askVs) { askVs = "" } }; Err(err) } } } }
            "fu" -> { val d = daysAgo(j.l("appliedAt")); if (fu == null) one("fu") { CardBox { Text(if (j.l("appliedAt") == 0L) "Not marked as applied yet." else "Applied $d day${if (d == 1) "" else "s"} ago. " + if (d >= 14) "A short, polite follow-up often gets an answer." else "Most teams reply within two weeks.", fontSize = 16.sp, lineHeight = 24.sp); if (busy) Spin("Writing…") else Btn("Draft a follow-up", Modifier.fillMaxWidth(), d >= 14, Claude.ready) { Hire.follow(id) }; Err(err) } }
                else { if (j.l("followedAt") > 0) one { Hint("Sent ${daysAgo(j.l("followedAt"))} days ago") }; val k = "$id-fu-${fu.l("at")}"; one("fus") { Saved("$k-s", fu.s("subject"), "Subject") { v -> Store.edit(id) { o("fu").put("subject", v) } } }; one("fub") { Saved(k, fu.s("body"), "Follow-up", lines = 7) { v -> Store.edit(id) { o("fu").put("body", v) } } }
                    one { Wrap { Btn("Open in email", primary = true) { mail(c, j.s("to"), fu.s("subject"), fu.s("body")); Store.edit(id) { put("followedAt", System.currentTimeMillis()) } }; Btn("Copy") { copy(c, fu.s("body")) } } }; one { if (busy) Spin("Writing…") else Btn("Write again", on = Claude.ready) { Hire.follow(id) }; Err(err) } } }
            "ans" -> j.list("answers").forEach { a -> one("a" + a.s("q")) { CardBox(onClick = { copy(c, a.s("a")) }) { Bold(a.s("q")); Text(a.s("a"), fontSize = 16.sp, lineHeight = 24.sp); Hint("Tap to copy") } } }
            else -> { if (j.strs("about").isNotEmpty()) one("about") { CardBox { Bold("About " + j.s("company").ifEmpty { "the company" }); j.strs("about").forEach { Text("• $it", fontSize = 16.sp, lineHeight = 24.sp) }; if (j.list("src").isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Sources(j.list("src")) } } }
                if (st != "interview" && st != "offer") one { Btn("Prepare for this interview", Modifier.fillMaxWidth()) { prepare() } }
                one("post") { CardBox { Bold("Job post"); if (j.s("link").startsWith("https://")) FlowRow { Sources(listOf(jo("url" to j.s("link")))) }; Text(j.s("post").take(12000).ifEmpty { "No job post saved." }, fontSize = 16.sp, lineHeight = 24.sp) } }; one { Delete("Delete application") { Nav.back(); Store.remove(id) } } }
        }
    }
}
