package io.github.umairxalii.secondbrain.app

import java.time.LocalDate

/** Plain-words parsing, ported line by line from the PC app (ptParse, ptNext, parseTask, stParse) and tested against it. */
data class Parsed(var title: String = "", var due: String = "", var at: String = "", var rep: String = "", var list: String = "", var someday: Boolean = false, var repFrom: String = "", var early: Int = 0)
data class ParsedTask(var title: String = "", var area: String = "", var project: String = "", var due: String = "", var at: String = "", var est: String = "", var priority: String = "")

private const val WD = "(sun(?:day)?|mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:rs?|rsday)?|fri(?:day)?|sat(?:urday)?)"
private const val MO = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"
private val I = RegexOption.IGNORE_CASE
private fun clampDay(first: LocalDate, d: Int) = first.withDayOfMonth(minOf(d, first.lengthOfMonth()))

fun ptNext(due: String, rep: String, dom: Int): String {
    var d = day(due) ?: return ""
    if (rep == "wd") { do d = d.plusDays(1) while (dow(d) == 0 || dow(d) == 6); return d.toString() }
    val m = Regex("^([dwmy])(\\d+)$").find(rep) ?: return ""; val n = m.groupValues[2].toLong()
    return when (m.groupValues[1]) { "d" -> d.plusDays(n); "w" -> d.plusDays(7 * n)
        else -> clampDay(d.withDayOfMonth(1).plusMonths(if (m.groupValues[1] == "y") 12 * n else n), if (dom > 0) dom else d.dayOfMonth) }.toString()
}
fun repLabel(r: String): String = PT_REP[r] ?: Regex("^([dwmy])(\\d+)$").find(r)?.let { "Every ${it.groupValues[2]} ${mapOf("d" to "day", "w" to "week", "m" to "month", "y" to "year")[it.groupValues[1]]}s" } ?: ""

fun ptParse(raw: String): Parsed {
    var s = " " + raw.replace(Regex("\\s+"), " ") + " "; val r = Parsed(); val t = today(); val td = day(t)!!
    fun take(p: String): MatchResult? { val m = Regex(p, I).find(s); if (m != null) s = s.substring(0, m.range.first) + " " + s.substring(m.range.last + 1); return m }
    if (take("\\bsomeday\\b") != null) r.someday = true
    if (take("\\b(?:after (?:done|completion|finishing)|from completion|when done)\\b") != null) r.repFrom = "done"
    val e = take("\\bremind(?: me)? (\\d{1,2}) days? (?:before|early)\\b"); if (e != null) r.early = e.groupValues[1].toInt() else if (take("\\b(?:a )?day (?:before|early)\\b") != null) r.early = 1
    fun wdi(x: String) = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat").indexOf(x.take(3).lowercase())
    fun nextWd(w: Int, skip: Boolean): String { var k = (w - dow(td) + 7) % 7; if (k == 0 && skip) k = 7; return addDays(t, k) }
    fun moi(x: String) = MON.indexOfFirst { it.equals(x.take(3), true) }
    fun dm(d: Int, mo: Int): String { fun mk(y: Int) = LocalDate.of(y, 1, 1).plusMonths(mo.toLong()).plusDays(d - 1L)
    val x = mk(td.year); return (if (x < td) mk(td.year + 1) else x).toString() }
    var m: MatchResult?
    Regex("\\s#([a-z]+)", I).find(s)?.let { q0 -> val q = q0.groupValues[1].lowercase(); val l = if (q.length > 1) PT_LISTS.entries.find { it.key.startsWith(q) || it.value.lowercase().startsWith(q) } else null; if (l != null) { r.list = l.key; take("\\s#[a-z]+") } }
    if (Regex("\\bevery!", I).containsMatchIn(s)) { r.repFrom = "done"; s = s.replace(Regex("\\bevery!", I), "every") }
    m = take("\\b(?:every|each)\\s+$WD\\b")
    if (m != null) { r.rep = "w1"; r.due = nextWd(wdi(m.groupValues[1]), false) }
    else { m = take("\\b(?:every|each)\\s+(\\d{1,3})\\s*(day|week|month|year)s?\\b")
        if (m != null) r.rep = m.groupValues[2].take(1).lowercase() + maxOf(1, m.groupValues[1].toInt())
        else if (take("\\b(?:every|each)\\s+weekdays?\\b|\\bweekdays\\b") != null) r.rep = "wd"
        else if (take("\\b(?:every|each)\\s*day\\b|\\bdaily\\b") != null) r.rep = "d1"
        else if (take("\\b(?:every|each)\\s*week\\b|\\bweekly\\b") != null) r.rep = "w1"
        else if (take("\\b(?:every|each)\\s*month\\b|\\bmonthly\\b") != null) r.rep = "m1"
        else if (take("\\b(?:every|each)\\s*year\\b|\\byearly\\b|\\bannually\\b") != null) r.rep = "y1" }
    fun setT(h: Int, mi: Int) { if (h in 0..23 && mi in 0..59) r.at = pad(h) + ":" + pad(mi) }
    m = take("\\b(?:at\\s+)?(\\d{1,2})(?:[:.](\\d{2}))?\\s*(am|pm)\\b")
    if (m != null) { var h = m.groupValues[1].toInt() % 12; if (m.groupValues[3].lowercase() == "pm") h += 12; setT(h, m.groupValues[2].toIntOrNull() ?: 0) }
    else { m = take("\\b(?:at\\s+)?([01]?\\d|2[0-3]):([0-5]\\d)\\b")
        if (m != null) { var h = m.groupValues[1].toInt(); if (h in 1..7) h += 12; setT(h, m.groupValues[2].toInt()) }
        else { m = take("\\bat\\s+(\\d{1,2})\\b"); if (m != null) { var h = m.groupValues[1].toInt(); if (h in 1..7) h += 12; setT(h, 0) } } }
    if (take("\\btonight\\b") != null) { if (r.due.isEmpty()) r.due = t; if (r.at.isEmpty()) r.at = "20:00" }
    if (r.at.isEmpty()) { if (take("\\b(?:in the\\s+)?morning\\b") != null) r.at = "09:00" else if (take("\\b(?:at\\s+)?noon\\b") != null) r.at = "12:00" else if (take("\\b(?:in the\\s+)?afternoon\\b") != null) r.at = "15:00" else if (take("\\b(?:in the\\s+)?evening\\b") != null) r.at = "18:00" else if (take("\\b(?:at\\s+)?night\\b") != null) r.at = "21:00" }
    if (r.due.isEmpty()) run {
        take("\\bin\\s+(\\d{1,3})\\s*(mins?|minutes?|hours?|hrs?)\\b")?.let { val x = Clock.ms() + it.groupValues[1].toLong() * (if (it.groupValues[2].startsWith("h", true)) 60 else 1) * 60000; r.due = dayOf(x); r.at = hmOf(x); return@run }
        take("\\bin\\s+(\\d{1,3})\\s*(days?|weeks?|months?)\\b")?.let { val n = it.groupValues[1].toInt(); r.due = when (it.groupValues[2].take(1).lowercase()) { "m" -> td.withDayOfMonth(1).plusMonths(n.toLong()).plusDays(td.dayOfMonth - 1L).toString(); "w" -> addDays(t, 7 * n); else -> addDays(t, n) }; return@run }
        if (take("\\b(?:the\\s+)?day after tomorrow\\b") != null) { r.due = addDays(t, 2); return@run }
        if (take("\\b(?:tomorrow|tomorow|tmrw|tmr)\\b") != null) { r.due = addDays(t, 1); return@run }
        if (take("\\btoday\\b") != null) { r.due = t; return@run }
        if (take("\\bnext week\\b") != null) { r.due = nextWd(1, true); return@run }
        if (take("\\b(?:this\\s+)?weekend\\b") != null) { r.due = nextWd(6, false); return@run }
        take("\\b(?:on\\s+)?(next\\s+)?$WD\\b")?.let { r.due = nextWd(wdi(it.groupValues[2]), it.groupValues[1].isNotEmpty()); return@run }
        take("\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?$MO\\b")?.let { r.due = dm(it.groupValues[1].toInt(), moi(it.groupValues[2])); return@run }
        take("\\b$MO\\s+(\\d{1,2})(?:st|nd|rd|th)?\\b")?.let { r.due = dm(it.groupValues[2].toInt(), moi(it.groupValues[1])); return@run }
        take("\\b(?:on\\s+)?(?:the\\s+)?(\\d{1,2})(st|nd|rd|th)\\b(?:\\s+of\\s+(?:the|every|each)\\s+month)?")?.let { val n = it.groupValues[1].toInt(); if (n in 1..31) r.due = clampDay(td.withDayOfMonth(1).plusMonths(if (n < td.dayOfMonth) 1 else 0), n).toString() }
    }
    if (r.at.isNotEmpty() && r.due.isEmpty()) r.due = if (r.at > nowHM()) t else addDays(t, 1)
    if (r.rep.isNotEmpty() && r.due.isEmpty()) r.due = t
    var x = s.replace(Regex("^\\s*(?:remind me to|remember to|don'?t forget to)\\s+", I), " ").replace(Regex("\\s+"), " ").trim()
    repeat(3) { x = x.replace(Regex("[\\s,;:-]+(?:on|at|by|in|for|the|from|and)?\\s*$", I), "").replace(Regex("^(?:on|at|by)\\s+", I), "").trim() }
    r.title = x.replaceFirstChar { it.uppercaseChar() }
    val w = " " + x.lowercase() + " "; fun has(p: String) = Regex("\\b($p)\\b").containsMatchIn(w)
    if (r.list.isEmpty()) r.list = when { has("pay|bills?|rent|fees?|recharge|installment|invoice") -> "bills"; has("buy|groceries|grocery|order") -> "shopping"; has("doctor|dentist|medicine|meds|checkup|pharmacy") -> "health"
        has("bill|bills|payment|fee|fees|tax") -> "bills"; has("dr|medicines|hospital|vaccine|clinic") -> "health"; has("shopping") -> "shopping"
        has("mama|papa|abbu|ammi|bhai|baji|family|wife|kids|nani|dadi|chacha|mamu") -> "family"; else -> "" }
    return r
}

private fun sq(x: String) = x.lowercase().replace(Regex("[^a-z0-9]"), "")
private fun inits(x: String) = x.lowercase().split(Regex("\\s+")).mapNotNull { it.firstOrNull() }.joinToString("")
fun findCo(tok: String): org.json.JSONObject? { val k = sq(tok); if (k.isEmpty()) return null; val c = companies(); return c.find { sq(it.title).startsWith(k) } ?: c.find { inits(it.title) == k } ?: c.find { sq(it.title).contains(k) } }
fun findProj(tok: String, co: String): org.json.JSONObject? { val k = sq(tok); if (k.isEmpty()) return null; val c = live("project").filter { it.s("status") != "done" && (co.isEmpty() || it.s("area") == co) }; return c.find { sq(it.title).startsWith(k) } ?: c.find { inits(it.title) == k } ?: c.find { sq(it.title).contains(k) } }

fun parseTask(raw: String, area: String = "", project: String = ""): ParsedTask {
    var s = " " + raw.replace(Regex("\\s+"), " ") + " "; val r = ParsedTask(area = area, project = project)
    fun take(p: String): MatchResult? { val m = Regex(p, I).find(s); if (m != null) s = s.substring(0, m.range.first) + " " + s.substring(m.range.last + 1); return m }
    Regex("\\s@([\\w-]+)").find(s)?.let { findCo(it.groupValues[1])?.let { c -> r.area = c.id; if (Store.get(r.project)?.s("area") != c.id) r.project = ""; take("\\s@[\\w-]+") } }
    Regex("\\s#([\\w-]+)").find(s)?.let { findProj(it.groupValues[1], r.area)?.let { p -> r.project = p.id; r.area = p.s("area").ifEmpty { r.area }; take("\\s#[\\w-]+") } }
    take("\\s(?:p([123])|!(high|med|medium|low))(?=\\s)")?.let { r.priority = if (it.groupValues[1].isNotEmpty()) listOf("high", "med", "low")[it.groupValues[1].toInt() - 1] else it.groupValues[2].lowercase().let { p -> if (p.startsWith("med")) "med" else p } }
    val m = take("\\s~\\s?(\\d+(?:\\.\\d+)?)\\s?(m|min|mins|h|hr|hrs)?(?=\\s)")
    if (m != null) { val n = m.groupValues[1].toDouble(); val u = m.groupValues[2].lowercase(); r.est = fmtH(if (u.startsWith("m") || (u.isEmpty() && n >= 10)) n / 60 else n) }
    else { val h = take("\\s(\\d+(?:\\.\\d+)?)\\s?(h|hr|hrs|hour|hours)(?=\\s)"); if (h != null) r.est = fmtH(h.groupValues[1].toDouble()) else take("\\s(\\d+)\\s?(m|min|mins|minutes)(?=\\s)")?.let { r.est = fmtH(it.groupValues[1].toDouble() / 60) } }
    val p = ptParse(s); r.due = p.due; r.at = p.at; r.title = p.title.ifEmpty { raw.trim() }
    return r
}

data class StudyRow(val course: String, val title: String, val type: String, val open: String, val openAt: String, val due: String, val dueAt: String)
fun stParse(raw: String): List<StudyRow> {
    val d = "([A-Z][a-z]{2})[a-z]*\\.?\\s+(\\d{1,2}),?\\s+(\\d{4})(?:\\s+(\\d{1,2}):(\\d{2})\\s*([AaPp][Mm]))?"; val c = "[A-Z]{2,4}\\d{3}[A-Z]?"
    fun dd(mo: String, x: String, y: String): String { val m = MON.indexOf(mo.lowercase().replaceFirstChar { it.uppercaseChar() }); return if (m < 0) "" else runCatching { LocalDate.of(y.toInt(), m + 1, x.toInt()).toString() }.getOrDefault("") }
    fun hm(h: String, m: String, ap: String) = if (h.isEmpty()) "" else pad(h.toInt() % 12 + if (ap.startsWith("p", true)) 12 else 0) + ":" + m
    return Regex("\\b($c)\\s+((?:(?!\\b$c\\s)[\\s\\S]){1,160}?)\\s+$d\\s+$d").findAll(raw.replace('\u00a0', ' ')).mapNotNull {
        val g = it.groupValues; val ti = g[2].replace(Regex("\\s+"), " ").trim(); val op = dd(g[3], g[4], g[5]); val du = dd(g[9], g[10], g[11]); if (op.isEmpty() || du.isEmpty() || du < op) return@mapNotNull null
        val oa = hm(g[6], g[7], g[8])
        val type = when { Regex("quiz", I).containsMatchIn(ti) -> "quiz"; Regex("\\bgdb\\b|discussion", I).containsMatchIn(ti) -> "gdb"; Regex("\\bexam|mid-?term|final term", I).containsMatchIn(ti) -> "exam"; else -> "assignment" }
        StudyRow(g[1], ti.take(200), type, op, if (oa == "00:00") "" else oa, du, hm(g[12], g[13], g[14])) }.toList()
}
