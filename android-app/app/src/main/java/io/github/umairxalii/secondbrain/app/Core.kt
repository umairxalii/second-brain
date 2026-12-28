package io.github.umairxalii.secondbrain.app

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.IsoFields
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

// ---------- JSON helpers. Items stay plain JSON so fields this app doesn't know about are never lost. ----------
fun JSONObject.s(k: String): String = if (isNull(k)) "" else optString(k)
fun JSONObject.n(k: String): Double = if (isNull(k)) 0.0 else s(k).toDoubleOrNull() ?: 0.0
fun JSONObject.l(k: String): Long = if (isNull(k)) 0L else optLong(k)
fun JSONObject.b(k: String): Boolean = when (val v = opt(k)) { is Boolean -> v; is Number -> v.toDouble() != 0.0; is String -> v.isNotEmpty(); null, JSONObject.NULL -> false; else -> true }
fun JSONObject.o(k: String): JSONObject = optJSONObject(k) ?: JSONObject()
fun JSONObject.list(k: String): List<JSONObject> = optJSONArray(k).objs()
fun JSONObject.strs(k: String): List<String> = optJSONArray(k).strs()
fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONArray?.strs(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotEmpty() }
fun jo(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { (k, v) -> put(k, if (v is Collection<*>) JSONArray(v) else v ?: JSONObject.NULL) } }
fun ja(l: Collection<Any>) = JSONArray(l)

val JSONObject.id get() = s("id")
val JSONObject.kind get() = s("kind")
val JSONObject.title get() = s("title")

// ---------- dates (same formats as the PC app: "YYYY-MM-DD" and "HH:MM") ----------
object Clock { var fixed: Long? = null; fun ms() = fixed ?: System.currentTimeMillis() }
val zone: ZoneId get() = ZoneId.systemDefault()
fun nowDT(): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(Clock.ms()), zone)
fun today(): String = nowDT().toLocalDate().toString()
fun day(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()
fun addDays(s: String, n: Int): String = (day(s) ?: nowDT().toLocalDate()).plusDays(n.toLong()).toString()
fun pad(n: Int) = n.toString().padStart(2, '0')
fun toMin(t: String): Int? = Regex("^(\\d{1,2}):(\\d{2})").find(t)?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
fun nowMin(): Int = nowDT().let { it.hour * 60 + it.minute }
fun nowHM(): String = nowDT().let { pad(it.hour) + ":" + pad(it.minute) }
fun fmtClock(m: Int): String { val h = m / 60; val mi = m % 60; return "${(h + 11) % 12 + 1}${if (mi != 0) ":" + pad(mi) else ""}${if (h % 24 >= 12) "pm" else "am"}" }
fun fmtClock(hm: String): String = toMin(hm)?.let { fmtClock(it) } ?: ""
fun fmtH(h: Double): String { val r = Math.round(h * 100) / 100.0; return if (r % 1.0 == 0.0) r.toLong().toString() else r.toString() }
val MON = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
val DOW = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
fun dow(d: LocalDate) = d.dayOfWeek.value % 7 // 0 = Sunday
fun fmtDate(s: String): String { val d = day(s) ?: return ""; val t = today(); return when (s) { t -> "Today"; addDays(t, 1) -> "Tomorrow"; addDays(t, -1) -> "Yesterday"
    else -> MON[d.monthValue - 1] + " " + d.dayOfMonth + if (d.year != nowDT().year) ", " + d.year else "" } }
fun longDate(s: String): String { val d = day(s) ?: return ""; return "${DOW[dow(d)]}, ${MON[d.monthValue - 1]} ${d.dayOfMonth}" }
fun shortDate(s: String): String { val d = day(s) ?: return ""; return "${DOW[dow(d)].take(3)} ${d.dayOfMonth} ${MON[d.monthValue - 1]}" }
fun isoWeek(): String { val d = nowDT().toLocalDate(); return "${d.get(IsoFields.WEEK_BASED_YEAR)}-W${pad(d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))}" }
fun weekStart(s: String): String = (day(s) ?: nowDT().toLocalDate()).with(DayOfWeek.MONDAY).toString()
fun daysBetween(a: String, b: String): Int = ((day(b)?.toEpochDay() ?: 0) - (day(a)?.toEpochDay() ?: 0)).toInt()
fun atMs(d: String, hm: String): Long = runCatching { val m = toMin(hm)!!; LocalDateTime.of(day(d)!!, LocalTime.of(m / 60, m % 60)).atZone(zone).toInstant().toEpochMilli() }.getOrDefault(0L)
fun dayOf(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()
fun hmOf(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).let { pad(it.hour) + ":" + pad(it.minute) }
fun validDate(s: String) = if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(s) && day(s) != null) s else ""
fun uid(): String = System.currentTimeMillis().toString(36) + (1..5).map { "0123456789abcdefghijklmnopqrstuvwxyz"[Random.nextInt(36)] }.joinToString("")

// ---------- fixed lists, same keys as the PC app ----------
val PSTATUS = linkedMapOf("planning" to "Planning", "active" to "Active", "hold" to "On hold", "done" to "Done")
val PRIO = linkedMapOf("high" to "High", "med" to "Medium", "low" to "Low")
val TSTATUS = linkedMapOf("todo" to "To do", "doing" to "In progress", "done" to "Done")
val RTYPES = listOf("Doc", "Sheet", "Report", "Audit", "Tool", "Competitor", "Link")
val NTYPES = listOf("Note", "Meeting", "Client call", "Idea", "Audit finding", "Reference")
/** "1 task", "2 tasks" */
fun nOf(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
val KLABEL = linkedMapOf("task" to "Task", "project" to "Project", "area" to "Company", "resource" to "Resource", "note" to "Note", "inbox" to "Inbox", "habit" to "Habit")
val PRAYERS = listOf("fajr" to "Fajr", "dhuhr" to "Dhuhr", "asr" to "Asr", "maghrib" to "Maghrib", "isha" to "Isha")
val PST = listOf("masjid" to "Masjid", "home" to "Home", "qaza" to "Qaza", "missed" to "Missed")
val MEALS = listOf("breakfast" to "Breakfast", "lunch" to "Lunch", "snacks" to "Snacks", "dinner" to "Dinner")
val NUTR = listOf("kcal", "protein", "carbs", "fat", "fiber", "sugar", "sodium")
val FOOD_T = mapOf("kcalTarget" to 2200, "proteinTarget" to 130, "carbsTarget" to 250, "fatTarget" to 70)
val JSTAT = linkedMapOf("draft" to "Drafted", "applied" to "Applied", "interview" to "Interview", "offer" to "Offer", "rejected" to "Rejected", "noreply" to "No reply", "skipped" to "Skipped")
val PT_LISTS = linkedMapOf("home" to "Home", "errands" to "Errands", "bills" to "Bills", "family" to "Family", "health" to "Health", "shopping" to "Shopping")
val PT_REP = linkedMapOf("" to "Doesn’t repeat", "d1" to "Every day", "wd" to "Every weekday", "w1" to "Every week", "w2" to "Every 2 weeks", "m1" to "Every month", "m3" to "Every 3 months", "y1" to "Every year")
val ST_KIND = linkedMapOf("quiz" to "Quiz", "assignment" to "Assignment", "gdb" to "Discussion", "exam" to "Exam")
val SPLIT = listOf("Push", "Pull", "Legs", "Upper", "Lower")
val GYMTYPES = SPLIT + listOf("Cardio", "Other")
val ROUTINES = mapOf(
    "Push" to listOf("Push Ups", "Incline Dumbbell Chest Press", "Pec Deck", "Cable Flys (lower chest)", "Lateral Raises (cuff)", "Tricep Pushdown", "Tricep Overhead Extension"),
    "Pull" to listOf("Lat Pulldown", "Seated Cable Rows", "Butterfly", "Cable Face Pulls", "Hyperextension", "Preacher Curls", "Cable Hammer Curls"),
    "Legs" to listOf("Hack Squat", "Leg Extension", "Leg Curls", "Calves on Hack Machine"),
    "Upper" to listOf("Lat Pulldown", "Seated Cable Rows", "Machine Shoulder Press", "Lateral Raises", "Shrugs", "Tricep Cable Pushdown (standing)", "Preacher Curls", "Incline Chest Press (Smith machine)", "Cable Flys (lower chest)"),
    "Lower" to listOf("Hack Squat", "Leg Extension", "Leg Curls", "Calves on Hack Machine"))
const val QPAGES = 604
const val SITE = "https://umairxalii.github.io"
const val WORKER = "https://secondbrainauth.ua201386.workers.dev"
