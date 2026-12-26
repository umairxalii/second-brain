package io.github.umairxalii.secondbrain.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/** Time zone converter matching the PC/Web Calendar Time Converter (search, natural time input, overlap finder, sliders, copy). */
object TimeConv {
    data class Place(val tz: String, val label: String, val base: Boolean = false)
    data class Overlap(val ok: Boolean, val jumpMs: Long?, val title: String, val sub: String)

    private val ABBR = mapOf(
        "PKT" to "Asia/Karachi", "PHT" to "Asia/Manila",
        "PST" to "America/Los_Angeles", "PDT" to "America/Los_Angeles", "PT" to "America/Los_Angeles",
        "MST" to "America/Denver", "MDT" to "America/Denver", "MT" to "America/Denver",
        "CST" to "America/Chicago", "CDT" to "America/Chicago", "CT" to "America/Chicago",
        "EST" to "America/New_York", "EDT" to "America/New_York", "ET" to "America/New_York",
        "GMT" to "Europe/London", "BST" to "Europe/London", "UTC" to "UTC",
        "CET" to "Europe/Paris", "CEST" to "Europe/Paris", "EET" to "Europe/Athens",
        "IST" to "Asia/Kolkata", "GST" to "Asia/Dubai", "SGT" to "Asia/Singapore",
        "JST" to "Asia/Tokyo", "KST" to "Asia/Seoul", "AEST" to "Australia/Sydney",
        "AEDT" to "Australia/Sydney", "NZST" to "Pacific/Auckland", "HKT" to "Asia/Hong_Kong",
        "WIB" to "Asia/Jakarta", "SAST" to "Africa/Johannesburg", "MSK" to "Europe/Moscow",
        "AST" to "Asia/Riyadh", "TRT" to "Europe/Istanbul"
    )
    private val WORDS = linkedMapOf(
        "pakistan" to "Asia/Karachi", "lahore" to "Asia/Karachi", "islamabad" to "Asia/Karachi", "karachi" to "Asia/Karachi",
        "philippines" to "Asia/Manila", "manila" to "Asia/Manila",
        "india" to "Asia/Kolkata", "delhi" to "Asia/Kolkata", "mumbai" to "Asia/Kolkata",
        "uae" to "Asia/Dubai", "dubai" to "Asia/Dubai", "abu dhabi" to "Asia/Dubai",
        "saudi" to "Asia/Riyadh", "riyadh" to "Asia/Riyadh", "qatar" to "Asia/Qatar",
        "uk" to "Europe/London", "england" to "Europe/London", "london" to "Europe/London",
        "new york" to "America/New_York", "nyc" to "America/New_York", "usa" to "America/New_York", "florida" to "America/New_York",
        "california" to "America/Los_Angeles", "san francisco" to "America/Los_Angeles", "los angeles" to "America/Los_Angeles",
        "texas" to "America/Chicago", "chicago" to "America/Chicago",
        "australia" to "Australia/Sydney", "sydney" to "Australia/Sydney",
        "canada" to "America/Toronto", "toronto" to "America/Toronto",
        "germany" to "Europe/Berlin", "berlin" to "Europe/Berlin",
        "france" to "Europe/Paris", "paris" to "Europe/Paris",
        "spain" to "Europe/Madrid", "italy" to "Europe/Rome", "netherlands" to "Europe/Amsterdam",
        "turkey" to "Europe/Istanbul", "istanbul" to "Europe/Istanbul",
        "china" to "Asia/Shanghai", "japan" to "Asia/Tokyo", "tokyo" to "Asia/Tokyo",
        "singapore" to "Asia/Singapore", "malaysia" to "Asia/Kuala_Lumpur", "bangladesh" to "Asia/Dhaka",
        "egypt" to "Africa/Cairo", "nigeria" to "Africa/Lagos", "south africa" to "Africa/Johannesburg",
        "brazil" to "America/Sao_Paulo", "mexico" to "America/Mexico_City", "ireland" to "Europe/Dublin",
        "poland" to "Europe/Warsaw", "sweden" to "Europe/Stockholm", "switzerland" to "Europe/Zurich",
        "vietnam" to "Asia/Ho_Chi_Minh", "thailand" to "Asia/Bangkok", "indonesia" to "Asia/Jakarta",
        "new zealand" to "Pacific/Auckland", "korea" to "Asia/Seoul", "taiwan" to "Asia/Taipei"
    )
    private val ABBR_MAP = mapOf(
        "Asia/Karachi" to "PKT", "Asia/Manila" to "PHT", "Asia/Kolkata" to "IST", "Asia/Dubai" to "GST",
        "Asia/Riyadh" to "AST", "Asia/Singapore" to "SGT", "Asia/Tokyo" to "JST", "Asia/Seoul" to "KST",
        "Asia/Shanghai" to "CST", "Asia/Hong_Kong" to "HKT", "Asia/Jakarta" to "WIB", "Asia/Bangkok" to "ICT",
        "Asia/Dhaka" to "BST", "Asia/Kuala_Lumpur" to "MYT", "Europe/Istanbul" to "TRT"
    )

    private val allIds: List<String> by lazy { (ZoneId.getAvailableZoneIds().filter { it.contains("/") && !it.startsWith("Etc/") } + "UTC").sorted() }
    fun validTz(tz: String) = runCatching { ZoneId.of(tz) }.isSuccess
    fun cityOf(tz: String) = tz.substringAfterLast("/").replace("_", " ")
    fun baseZone(): ZoneId = zone
    fun baseLabel(): String = if (baseZone().id == "Asia/Karachi") "Pakistan" else cityOf(baseZone().id)

    fun savedPlaces(c: Context): List<Place> {
        val raw = c.getSharedPreferences("cal_tz", Context.MODE_PRIVATE).getString("zones", null)
        val list = runCatching { JSONArray(raw ?: "").objs().mapNotNull { o -> val t = o.s("tz"); if (validTz(t)) Place(t, o.s("label").ifEmpty { cityOf(t) }) else null } }.getOrDefault(emptyList())
        return if (raw == null) listOf(Place("Asia/Manila", "Manila")) else list
    }

    fun savePlaces(c: Context, list: List<Place>) {
        val arr = ja(list.filter { !it.base }.map { jo("tz" to it.tz, "label" to it.label) })
        c.getSharedPreferences("cal_tz", Context.MODE_PRIVATE).edit().putString("zones", arr.toString()).apply()
    }

    fun search(q0: String): List<String> {
        val q = q0.trim().lowercase(); if (q.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        fun add(tz: String?) { if (tz != null && validTz(tz) && tz !in out) out += tz }
        add(ABBR[q.uppercase()])
        WORDS.keys.filter { it.startsWith(q) }.forEach { add(WORDS[it]) }
        allIds.filter { cityOf(it).lowercase().startsWith(q) }.forEach { add(it) }
        allIds.filter { it.lowercase().replace("_", " ").contains(q) }.forEach { add(it) }
        return out.take(6)
    }

    fun resolve(t0: String): String {
        val t = t0.trim(); if (t.isEmpty()) return baseZone().id
        return ABBR[t.uppercase()] ?: WORDS[t.lowercase()] ?: search(t).firstOrNull() ?: ""
    }

    fun labelFor(tz: String): String {
        val w = WORDS.entries.firstOrNull { it.value == tz && it.key.length > 3 }?.key
        return if (w != null && tz == "Asia/Karachi") "Pakistan" else cityOf(tz)
    }

    fun offMin(tz: String, ms: Long): Int = ZoneId.of(tz).rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds / 60
    fun offText(min: Int): String {
        val s = if (min >= 0) "+" else "-"; val a = kotlin.math.abs(min); val h = a / 60; val m = a % 60
        return "UTC$s$h" + if (m > 0) ":${pad(m)}" else ""
    }
    fun abbrOf(tz: String, ms: Long): String {
        val z = ZoneId.of(tz)
        val ab = ZonedDateTime.ofInstant(Instant.ofEpochMilli(ms), z).format(java.time.format.DateTimeFormatter.ofPattern("zzz", Locale.ENGLISH))
        return if (ab.isNotEmpty() && !ab.startsWith("GMT+") && !ab.startsWith("GMT-")) ab else ABBR_MAP[tz] ?: offText(offMin(tz, ms))
    }

    fun slotOf(hour: Double) = when { hour >= 9.0 && hour < 18.0 -> "work"; (hour >= 7.0 && hour < 9.0) || (hour >= 18.0 && hour < 21.0) -> "edge"; else -> "night" }

    fun zdt(tz: String, ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(ZoneId.of(tz))

    fun bestOverlap(places: List<Place>, refMs: Long): Overlap {
        val zs = places.map { ZoneId.of(it.tz) }
        if (zs.size < 2) return Overlap(false, null, "Add a place to find overlap", "Compare working hours across time zones.")
        val base = baseZone()
        val day = Instant.ofEpochMilli(refMs).atZone(base).toLocalDate()
        var bestA = -1; var bestB = -1; var curA = -1
        for (i in 0..96) {
            val inst = day.atStartOfDay(base).plusMinutes(i * 15L).toInstant()
            val ok = i < 96 && zs.all { z -> val t = inst.atZone(z); val h = t.hour + t.minute / 60.0; h >= 9.0 && h < 18.0 }
            if (ok) { if (curA < 0) curA = i } else if (curA >= 0) { if (bestA < 0 || (i - curA) > (bestB - bestA)) { bestA = curA; bestB = i }; curA = -1 }
        }
        if (bestA >= 0) {
            val aT = day.atStartOfDay(base).plusMinutes(bestA * 15L)
            val bT = day.atStartOfDay(base).plusMinutes(bestB * 15L)
            return Overlap(true, aT.toInstant().toEpochMilli(), "Best overlap: ${fmtClock(aT.hour * 60 + aT.minute)} – ${fmtClock(bT.hour * 60 + bT.minute)}", "${baseLabel()} time · 9–6 working hours for all ${zs.size} places")
        }
        var bestH = 0; var bestPen = Int.MAX_VALUE
        for (h in 0..23) {
            val inst = day.atTime(h, 0).atZone(base).toInstant()
            var pen = 0
            zs.forEach { z ->
                val hr = inst.atZone(z).hour
                pen += when { hr in 9..17 -> 0; hr == 8 || hr in 18..19 -> 1; hr == 7 || hr in 20..21 -> 3; else -> 12 }
            }
            if (pen < bestPen) { bestPen = pen; bestH = h }
        }
        val bestT = day.atTime(bestH, 0).atZone(base)
        return Overlap(false, bestT.toInstant().toEpochMilli(), "No 9–6 overlap · closest: ${fmtClock(bestH * 60)}", "${baseLabel()} time · fewest off-hours across all places")
    }

    fun parseQuery(q0: String, refMs: Long): Triple<String?, Long?, String> {
        val q = q0.trim(); if (q.isEmpty()) return Triple(null, null, "")
        val m = Regex("^(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a|p)?\\b\\s*(?:in\\s+)?(.*)$", RegexOption.IGNORE_CASE).find(q)
        if (m != null && (m.groupValues[2].isNotEmpty() || m.groupValues[3].isNotEmpty() || m.groupValues[4].isNotEmpty())) {
            var h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toIntOrNull() ?: 0
            val ap = m.groupValues[3].lowercase()
            if (ap.startsWith("p") && h < 12) h += 12
            if (ap.startsWith("a") && h == 12) h = 0
            val tz = resolve(m.groupValues[4])
            if (tz.isEmpty() || h > 23 || mi > 59) return Triple(null, null, "Couldn’t find that place. Try a city like “Manila” or a code like “EST”.")
            val z = ZoneId.of(tz)
            val targetDate = Instant.ofEpochMilli(refMs).atZone(z).toLocalDate()
            val newMs = targetDate.atTime(LocalTime.of(h, mi)).atZone(z).toInstant().toEpochMilli()
            val baseT = zdt(baseZone().id, newMs)
            val msg = "${fmtClock(h * 60 + mi)} in ${cityOf(tz)} = ${fmtClock(baseT.hour * 60 + baseT.minute)} in ${baseLabel()}"
            return Triple(tz, newMs, msg)
        }
        val tz = search(q).firstOrNull()
        return if (tz != null) Triple(tz, null, "") else Triple(null, null, "No match. Try a city (“Manila”), country (“UK”) or code (“PST”).")
    }

    fun copySummary(places: List<Place>, refMs: Long): String {
        val bw = zdt(baseZone().id, refMs)
        val dayStr = "${DOW[dow(bw.toLocalDate())].take(3)}, ${MON[bw.monthValue - 1]} ${bw.dayOfMonth}"
        val parts = places.map { p ->
            val w = zdt(p.tz, refMs)
            val d = (w.toLocalDate().toEpochDay() - bw.toLocalDate().toEpochDay()).toInt()
            val tag = when { d > 0 -> ", +${d}d"; d < 0 -> ", ${d}d"; else -> "" }
            "${p.label} ${fmtClock(w.hour * 60 + w.minute)} (${abbrOf(p.tz, refMs)}$tag)"
        }
        return "$dayStr · ${parts.joinToString(" · ")}"
    }
}

@Composable
fun TimeConverterSheet(close: () -> Unit) {
    val c = LocalContext.current
    val baseTz = TimeConv.baseZone().id
    var saved by remember { mutableStateOf(TimeConv.savedPlaces(c)) }
    var refMs by remember { mutableStateOf<Long?>(null) }
    var q by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    val now = refMs ?: System.currentTimeMillis()
    val places = remember(saved, baseTz) { listOf(TimeConv.Place(baseTz, TimeConv.baseLabel(), true)) + saved.filter { it.tz != baseTz } }
    val best = remember(places, now) { TimeConv.bestOverlap(places, now) }
    val isTime = q.trim().firstOrNull()?.isDigit() == true
    val sugg = remember(q) { if (q.isNotBlank() && !isTime) TimeConv.search(q) else emptyList() }

    fun addTz(tz: String) {
        if (tz == baseTz || saved.any { it.tz == tz }) return
        val next = saved + TimeConv.Place(tz, TimeConv.labelFor(tz))
        saved = next; TimeConv.savePlaces(c, next)
    }

    fun applySearch() {
        val (tz, newMs, m) = TimeConv.parseQuery(q, now)
        if (tz != null) addTz(tz)
        if (newMs != null) refMs = newMs
        msg = m
        if (tz != null) q = ""
    }

    Sheet(close) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Time converter", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Btn("Copy") { copy(c, TimeConv.copySummary(places, now)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Input(q, { q = it; msg = "" }, "City, time zone, or 3pm EST", Modifier.weight(1f), done = ::applySearch)
            if (q.isNotBlank()) Btn(if (isTime) "Convert" else "Add", primary = true) { applySearch() }
        }
        if (sugg.isNotEmpty()) {
            CardBox(pad = 6) {
                sugg.forEach { tz ->
                    val w = TimeConv.zdt(tz, now)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { addTz(tz); q = ""; msg = "" }.padding(10.dp, 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Bold(TimeConv.cityOf(tz))
                            Hint("${tz.replace("_", " ")} · ${TimeConv.offText(TimeConv.offMin(tz, now))}")
                        }
                        Text(fmtClock(w.hour * 60 + w.minute), fontWeight = FontWeight.SemiBold, color = C.accent, fontSize = 14.sp)
                    }
                }
            }
        }
        if (msg.isNotEmpty()) Hint(msg, color = C.accent)

        val baseZdt = TimeConv.zdt(baseTz, now)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            DateBox("Date", baseZdt.toLocalDate().toString(), Modifier.weight(1f), clear = false) { picked ->
                day(picked)?.let { d -> refMs = d.atTime(baseZdt.toLocalTime()).atZone(TimeConv.baseZone()).toInstant().toEpochMilli(); msg = "" }
            }
            Btn("−1h") { refMs = now - 3600_000L; msg = "" }
            Btn("+1h") { refMs = now + 3600_000L; msg = "" }
            Btn("Now", primary = refMs == null) { refMs = null; msg = "" }
        }

        CardBox(pad = 12) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(best.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (best.ok) C.green else C.text)
                    Hint(best.sub)
                }
                if (best.jumpMs != null) Btn("Jump") { refMs = best.jumpMs; msg = "" }
            }
        }

        val baseOff = TimeConv.offMin(baseTz, now)
        places.forEach { p ->
            val w = TimeConv.zdt(p.tz, now)
            val mins = w.hour * 60 + w.minute
            val slot = TimeConv.slotOf(mins / 60.0)
            val dotColor = when (slot) { "work" -> C.green; "edge" -> C.orange; else -> C.muted.copy(alpha = .5f) }
            val off = TimeConv.offMin(p.tz, now)
            val diffH = (off - baseOff) / 60.0
            val rel = when {
                p.base -> "You"
                diffH == 0.0 -> "Same time"
                else -> "${fmtH(kotlin.math.abs(diffH))}h ${if (diffH > 0) "ahead" else "behind"}"
            }
            val dayDiff = (w.toLocalDate().toEpochDay() - baseZdt.toLocalDate().toEpochDay()).toInt()
            val dayTag = when { dayDiff > 0 -> "+${dayDiff}d"; dayDiff < 0 -> "${dayDiff}d"; else -> "" }
            val sub = if (p.base) "${TimeConv.abbrOf(p.tz, now)} · ${TimeConv.offText(off)} · You" else "${TimeConv.abbrOf(p.tz, now)} · $rel"

            CardBox(pad = 12) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                            Bold(p.label)
                            if (!p.base) Icon(
                                Icons.Outlined.Close, "Remove ${p.label}",
                                Modifier.size(20.dp).clickable { val next = saved.filter { it.tz != p.tz }; saved = next; TimeConv.savePlaces(c, next) }.padding(2.dp),
                                C.muted
                            )
                        }
                        Hint(sub)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fmtClock(mins), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (p.base) C.accent else C.text)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Hint("${DOW[dow(w.toLocalDate())].take(3)}, ${MON[w.monthValue - 1]} ${w.dayOfMonth}")
                            if (dayTag.isNotEmpty()) Chip(dayTag, C.orange)
                        }
                    }
                }
                Slider(
                    value = (mins - mins % 15).toFloat(),
                    onValueChange = { v ->
                        val stepMin = (v.toInt() / 15) * 15
                        val updated = w.toLocalDate().atTime(stepMin / 60, stepMin % 60).atZone(ZoneId.of(p.tz)).toInstant().toEpochMilli()
                        refMs = updated; msg = ""
                    },
                    valueRange = 0f..1425f,
                    steps = 94
                )
            }
        }
        Hint("Green dot = 9am–6pm working hours · Amber = early/evening · Grey = night.")
    }
}
