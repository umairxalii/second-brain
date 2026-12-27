package io.github.umairxalii.secondbrain.app

import org.json.JSONArray
import org.json.JSONObject

// ---------- the same day, habit and project rules as the PC app ----------
fun live(kind: String) = Store.items.values.filter { it.kind == kind && !it.b("archived") }
fun companies() = live("area").sortedWith(compareBy({ if (it.has("order")) it.n("order") else 99.0 }, { it.title.lowercase() }))
fun openTasks() = live("task").filter { it.s("status") != "done" }
fun coOf(it: JSONObject?): String = when { it == null -> ""; it.kind == "area" -> it.id; else -> it.s("area").ifEmpty { Store.get(it.s("project"))?.s("area") ?: "" } }
fun nameOf(id: String) = Store.get(id)?.title ?: ""
fun validCo(id: String) = if (Store.get(id)?.kind == "area") id else ""
fun validProj(id: String) = if (Store.get(id)?.kind == "project") id else ""
val taskOrder = compareBy<JSONObject>({ if (it.s("status") == "doing") 0 else 1 }, { it.s("due").ifEmpty { "9999" } }, { listOf("high", "med", "low").indexOf(it.s("priority")).let { p -> if (p < 0) 3 else p } }, { it.l("created") })
fun myDay(d: String): List<JSONObject> { val t = today(); return live("task").filter { x -> x.s("myDay") == d || (d == t && x.s("status") != "done" && ((x.s("due").isNotEmpty() && x.s("due") <= d) || x.s("status") == "doing")) }.sortedWith(compareBy<JSONObject> { it.s("status") == "done" }.then(taskOrder)) }
fun progress(pid: String): Pair<Int, Int> { val l = live("task").filter { it.s("project") == pid }; return l.count { it.s("status") == "done" } to l.size }

fun setField(it: JSONObject, k: String, v: Any?) {
    it.put(k, v ?: JSONObject.NULL)
    if (k == "status" && it.kind == "task") it.put("doneAt", if (v == "done") System.currentTimeMillis() else JSONObject.NULL)
    if (k == "project" && v is String && v.isNotEmpty()) Store.get(v)?.s("area")?.let { a -> if (a.isNotEmpty()) it.put("area", a) }
    if (k == "area" && it.kind != "project" && it.s("project").isNotEmpty() && Store.get(it.s("project"))?.s("area") != v) it.put("project", "")
    Store.touch(it)
}
fun convert(it: JSONObject, kind: String) { it.put("kind", kind)
    when (kind) { "task" -> if (it.s("status").isEmpty()) it.put("status", "todo"); "note" -> if (it.s("ntype").isEmpty()) it.put("ntype", "Note")
        "resource" -> { if (it.s("rtype").isEmpty()) it.put("rtype", "Link"); Regex("https://\\S+").find(it.title)?.let { m -> if (it.s("url").isEmpty()) it.put("url", m.value) } }
        "project" -> { if (it.s("status").isEmpty()) it.put("status", "planning"); if (it.s("emoji").isEmpty()) it.put("emoji", "🌐") } }
    Store.touch(it) }
fun toggleTask(it: JSONObject) = setField(it, "status", if (it.s("status") == "done") "todo" else "done")

/** Quick capture: "t: Fix canonicals @lavish fri p1". Returns what to tell the user. */
fun capture(input: String): String {
    var text = input.trim(); if (text.isEmpty()) return ""; var co = ""
    Regex("(^|\\s)@([\\w-]+)").find(text)?.let { m -> findCo(m.groupValues[2])?.let { c -> co = c.id; text = text.replaceFirst(m.value, " ").replace(Regex("\\s+"), " ").trim() } }
    val m = Regex("^([tnrp]):\\s*(.*)$", RegexOption.IGNORE_CASE).find(text); val kind = when (m?.groupValues?.get(1)?.lowercase()) { "t" -> "task"; "n" -> "note"; "r" -> "resource"; "p" -> "project"; else -> "inbox" }; val title = m?.groupValues?.get(2) ?: text
    when (kind) {
        "task" -> addTask(title, co)
        "note" -> Store.create("kind" to "note", "title" to title, "area" to co, "ntype" to "Note")
        "resource" -> { val u = Regex("https://\\S+").find(title)?.value ?: ""; Store.create("kind" to "resource", "title" to (if (u.isEmpty()) title else title.replace(u, "").trim().ifEmpty { u }), "area" to co, "rtype" to "Link", "url" to u) }
        "project" -> Store.create("kind" to "project", "title" to title, "area" to co, "status" to "planning", "emoji" to "🌐")
        else -> Store.create("kind" to "inbox", "title" to title, "area" to co) }
    return (if (kind == "inbox") "Captured to Inbox" else "Added to ${KLABEL[kind]}s") + if (co.isNotEmpty()) " · " + nameOf(co) else ""
}
fun addTask(raw: String, area: String = "", project: String = "", myDay: String = ""): JSONObject { val r = parseTask(raw, area, project)
    return Store.create("kind" to "task", "title" to r.title, "status" to "todo", "area" to r.area, "project" to r.project, "due" to r.due, "at" to r.at, "est" to r.est, "priority" to r.priority, "myDay" to myDay) }

// ---------- Claude task cleanup & From Claude review queue (same format as PC/Web) ----------
fun cleanTitle(s: String): String = s.replace(Regex("^[\\s\\-*•]+(?:\\[[ xX]\\]\\s*)?"), "")
    .replace(Regex("^\\d+[.)]\\s+"), "")
    .replace(Regex("^(?:task|todo|action(?: item)?)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
    .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
    .replace(Regex("\\s+"), " ").trim().take(200)

fun splitTask(rawTitle: String, rawNotes: String): Pair<String, String> {
    var t = cleanTitle(rawTitle); var n = rawNotes.trim()
    if (t.length > 90) {
        val m = Regex("^(.{20,85}?)(?:\\s+[—–-]\\s+|:\\s+|\\.\\s+)(.+)$").find(t)
        if (m != null) { t = m.groupValues[1].trim(); n = if (n.isEmpty()) m.groupValues[2].trim() else m.groupValues[2].trim() + "\n" + n }
    }
    return t.take(160) to n.take(2000)
}

fun cnQueue(): List<JSONObject> = live("inbox").filter { it.s("src") == "connector" && it.s("cnKind") == "task" }.sortedByDescending { it.l("created") }
fun cnApprove(id: String): JSONObject? {
    val it = Store.get(id) ?: return null; val snap = JSONObject(it.toString())
    it.put("kind", "task").put("status", "todo"); if (it.s("est").isEmpty()) it.put("est", ""); if (it.s("myDay").isEmpty()) it.put("myDay", ""); if (it.s("prompt").isEmpty()) it.put("prompt", ""); it.remove("cnKind")
    Store.touch(it); return snap
}
fun cnApproveAll(): List<JSONObject> {
    val q = cnQueue(); val snaps = q.map { JSONObject(it.toString()) }
    q.forEach { it -> it.put("kind", "task").put("status", "todo"); if (it.s("est").isEmpty()) it.put("est", ""); if (it.s("myDay").isEmpty()) it.put("myDay", ""); if (it.s("prompt").isEmpty()) it.put("prompt", ""); it.remove("cnKind"); Store.touch(it) }
    return snaps
}
fun cnDismiss(id: String): JSONObject? { val it = Store.get(id) ?: return null; val snap = JSONObject(it.toString()); Store.remove(id); return snap }
fun cnDismissAll(): List<JSONObject> { val q = cnQueue(); val snaps = q.map { JSONObject(it.toString()) }; q.forEach { Store.remove(it.id) }; return snaps }

// ---------- day pages: nothing is saved until something changes ----------
fun jGet(d: String) = Store.get("j-$d"); fun hGet(d: String) = Store.get("h-$d")
fun fixed(id: String, kind: String, vararg p: Pair<String, Any?>): JSONObject = Store.get(id) ?: jo("id" to id, "kind" to kind, "created" to System.currentTimeMillis(), "updated" to 0L).apply { p.forEach { (k, v) -> put(k, v) } }
fun jEdit(d: String, f: JSONObject.() -> Unit) { val j = fixed("j-$d", "journal", "date" to d); if (j.optJSONArray("log") == null) j.put("log", JSONArray()); if (j.optJSONArray("blocks") == null) j.put("blocks", JSONArray()); j.f(); Store.touch(j) }
fun hEdit(d: String, f: JSONObject.() -> Unit) { val h = fixed("h-$d", "habitday", "date" to d); listOf("prayers", "quran", "gym", "checks").forEach { if (h.optJSONObject(it) == null) h.put(it, JSONObject()) }; h.f(); Store.touch(h) }
fun hset() = fixed("hset", "hsettings", "quranTarget" to 4, "quranPage" to 0, "khatams" to 0, "gymTarget" to 5)
fun hsetEdit(f: JSONObject.() -> Unit) { val h = hset(); h.f(); Store.touch(h) }
fun rowCo(r: JSONObject) = r.s("co").ifEmpty { Store.get(r.s("proj"))?.s("area") ?: "" }
fun loggedHours(d: String, co: String = "") = jGet(d)?.list("log").orEmpty().filter { co.isEmpty() || rowCo(it) == co }.sumOf { it.n("hours") }
fun jamaat(): List<Triple<String, String, Int>> { val j = hset().o("jamaat"); return PRAYERS.mapNotNull { (k, l) -> toMin(j.s(k))?.let { Triple(k, l, it) } } }
fun streak(test: (JSONObject?) -> Boolean): Int { var d = today(); if (!test(hGet(d))) d = addDays(d, -1); var n = 0; while (test(hGet(d)) && n < 3650) { n++; d = addDays(d, -1) }; return n }
fun quranDone(h: JSONObject?) = h != null && h.o("quran").let { it.n("pages") > 0 || it.n("minutes") > 0 || it.n("listened") > 0 }
fun allPrayed(h: JSONObject?) = h != null && PRAYERS.all { (k, _) -> h.o("prayers").s(k).let { it.isNotEmpty() && it != "missed" } }
fun gymDone(h: JSONObject?) = h?.o("gym")?.b("done") == true
fun habits() = live("habit").sortedWith(compareBy({ if (it.has("order")) it.n("order") else 99.0 }, { it.title.lowercase() }))
fun advanceQuran(delta: Int): Boolean { if (delta == 0) return false; var done = false; hsetEdit { var p = s("quranPage").toDoubleOrNull()?.toInt() ?: 0; p += delta; if (p >= QPAGES) { p -= QPAGES; put("khatams", n("khatams").toInt() + 1); done = true }; put("quranPage", maxOf(0, p)) }; return done }
fun setQuranPages(d: String, pages: Int): Boolean { val old = hGet(d)?.o("quran")?.n("pages")?.toInt() ?: 0; val k = advanceQuran(pages - old); hEdit(d) { o("quran").put("pages", pages.toString()) }; return k }
fun routine(t: String): List<String> = hset().optJSONObject("routines")?.optJSONArray(t)?.strs() ?: ROUTINES[t].orEmpty()
fun nextSplit(d: String): String { val l = Store.items.values.filter { it.kind == "habitday" && it.s("date") < d && gymDone(it) && it.o("gym").s("type") in SPLIT }.maxByOrNull { it.s("date") } ?: return SPLIT[0]; return SPLIT[(SPLIT.indexOf(l.o("gym").s("type")) + 1) % SPLIT.size] }
fun lastLift(name: String, before: String): JSONObject? { val n = name.trim().lowercase(); return Store.items.values.filter { it.kind == "habitday" && it.s("date") < before }.sortedByDescending { it.s("date") }.firstNotNullOfOrNull { h -> h.o("gym").list("exercises").find { it.s("name").trim().lowercase() == n && (it.s("sets") + it.s("reps") + it.s("weight")).isNotEmpty() } } }
fun foodTotals(h: JSONObject?): Map<String, Double> = NUTR.associateWith { k -> h?.list("food").orEmpty().sumOf { it.n(k) } }
fun foodTarget(k: String) = hset().n(k).let { if (it > 0) it else FOOD_T[k]!!.toDouble() }
fun mealNow() = nowDT().hour.let { if (it < 11) "breakfast" else if (it < 16) "lunch" else if (it < 19) "snacks" else "dinner" }
fun foodClean(x: JSONObject) = jo("id" to uid(), "name" to x.s("name").trim().take(80), "portion" to x.s("portion").trim().take(80), "note" to x.s("note").trim().take(100)).apply { NUTR.forEach { k -> put(k, Math.round(x.n(k).coerceIn(0.0, if (k == "sodium") 20000.0 else 5000.0))) } }
fun addFood(d: String, meal: String, items: List<JSONObject>) = hEdit(d) { val a = optJSONArray("food") ?: JSONArray(); items.forEach { a.put(JSONObject(it.toString()).put("id", uid()).put("meal", meal).put("at", System.currentTimeMillis())) }; put("food", a) }
fun foodRemCopy(d: String): Pair<String, String> { if (d != today()) return "Log today’s food" to "End-of-day food log check-in"; val h = hGet(d); val n = h?.list("food")?.size ?: 0; if (n <= 0) return "Log today’s food" to "Nothing logged today yet · tap to log your meals."; val k = Math.round(foodTotals(h)["kcal"] ?: 0.0); val g = Math.round(foodTarget("kcalTarget")); return "Finish today’s food log" to "${String.format(java.util.Locale.US, "%,d", k)} / ${String.format(java.util.Locale.US, "%,d", g)} kcal logged so far · anything else to add?" }
fun reviewItems() = listOf("inbox" to "Process the inbox to zero") + companies().map { "co-" + it.id to "${it.title.ifEmpty { "Untitled" }}: review projects, set next actions, check hours" } + listOf("archive" to "Archive finished projects and stale notes", "next" to "Pick the 3 most important outcomes for next week")

// ---------- personal to-dos ----------
fun todoDone(it: JSONObject, upto: String = ""): String {
    if (it.s("status") == "done") { it.put("status", "todo").put("doneAt", 0); Store.touch(it); return "Back on the list" }
    if (upto.isNotEmpty() && it.s("due") > upto) return "" // already moved past that reminder
    if (it.s("rep").isNotEmpty() && it.s("due").isNotEmpty()) { val lim = if (upto > today()) upto else today(); val dom = it.n("dom").toInt(); var n = ptNext(if (it.s("repFrom") == "done") today() else it.s("due"), it.s("rep"), dom); var i = 0
        while (i < 400 && n.isNotEmpty() && n <= lim) { n = ptNext(n, it.s("rep"), dom); i++ }
        if (n.isNotEmpty()) it.put("due", n); it.put("doneN", it.n("doneN").toInt() + 1).put("lastDone", System.currentTimeMillis()); Store.touch(it); return "Done · next: " + fmtDate(it.s("due")) + " " + fmtClock(it.s("at")) }
    it.put("status", "done").put("doneAt", System.currentTimeMillis()); Store.touch(it); return "Done"
}
fun addTodo(raw: String) { val r = ptParse(raw); val l = r.list.ifEmpty { "home" }
    Store.create("kind" to "todo", "title" to r.title.ifEmpty { raw.trim() }.take(300), "list" to l, "due" to r.due, "at" to r.at, "rep" to r.rep, "repFrom" to (if (r.repFrom.isNotEmpty()) r.repFrom else if (r.rep.isNotEmpty() && l in listOf("home", "errands", "health", "shopping")) "done" else ""), "early" to r.early, "someday" to r.someday, "dom" to (if (r.rep.startsWith("m") || r.rep.startsWith("y")) r.due.takeLast(2).toIntOrNull() ?: 0 else 0), "status" to "todo", "notes" to "") }

// ---------- study ----------
fun stName(it: JSONObject) = listOf(it.s("course"), it.title).filter { x -> x.isNotEmpty() }.joinToString(" ").ifEmpty { "Untitled" }
fun stEnd(it: JSONObject) = atMs(it.s("due"), it.s("dueAt").ifEmpty { "23:59" }) + 59_000
fun stStart(it: JSONObject) = atMs(it.s("open"), it.s("openAt").ifEmpty { "00:00" })
fun studyAll() = live("study").filter { validDate(it.s("open")).isNotEmpty() && validDate(it.s("due")).isNotEmpty() }.sortedBy { stEnd(it) }
fun studyOpen() = Clock.ms().let { n -> studyAll().filter { it.s("status") != "done" && stStart(it) <= n && stEnd(it) >= n } }
fun studyImport(raw: String): Pair<Int, Int> { var add = 0; var upd = 0; val seen = HashSet<String>(); val all = studyAll(); fun key(c: String, t: String) = "$c|$t".lowercase().replace(Regex("\\s+"), "")
    stParse(raw).forEach { x -> val k = key(x.course, x.title); if (!seen.add(k)) return@forEach
        val o = all.find { key(it.s("course"), it.title) == k && Math.abs(daysBetween(it.s("open"), x.open)) < 60 }; val f = listOf("open" to x.open, "openAt" to x.openAt, "due" to x.due, "dueAt" to x.dueAt)
        if (o == null) { Store.create("id" to "st-" + uid(), "kind" to "study", "status" to "todo", "notes" to "", "course" to x.course, "title" to x.title, "type" to x.type, *f.toTypedArray()); add++ }
        else if (f.any { (a, b) -> o.s(a) != b }) { f.forEach { (a, b) -> o.put(a, b) }; Store.touch(o); upd++ } }
    return add to upd }

// ---------- reminder settings (item "nset"); defaults only fill gaps, they are not saved until changed ----------
private val NT_DEF = mapOf("namaz" to """{"on":true,"lead":10}""", "office" to """{"on":true,"in":"10:00","out":"19:00","days":[1,2,3,4,5]}""", "meet" to """{"on":true,"lead":10,"start":true}""", "study" to """{"on":true,"at":"11:30"}""", "food" to """{"on":true,"at":"21:30"}""")
fun nset(): JSONObject { val x = fixed("nset", "nsettings"); val r = JSONObject(x.toString()); NT_DEF.forEach { (k, v) -> val d = JSONObject(v); x.optJSONObject(k)?.let { c -> c.keys().forEach { d.put(it, c.get(it)) } }; r.put(k, d) }; return r }
fun nsetEdit(f: JSONObject.() -> Unit) { val x = nset(); x.f(); Store.touch(x) }
