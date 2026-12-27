package io.github.umairxalii.secondbrain.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

private fun LazyListScope.solid(key: Any? = null, body: @Composable ColumnScope.() -> Unit) = item(key) { Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = body) }

@Composable fun FromClaudeBanner() {
    Store.rev
    val q = cnQueue(); if (q.isEmpty()) return
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = C.accent)
            Column(Modifier.weight(1f)) {
                Bold("${q.size} task${if (q.size == 1) "" else "s"} from Claude")
                Hint("Waiting in Inbox to review")
            }
            Btn("Review") { Nav.go("inbox") }
            Btn("Add all") {
                val snaps = cnApproveAll()
                Nav.say("Added ${snaps.size} task${if (snaps.size == 1) "" else "s"} from Claude", "Undo") { snaps.forEach { Store.restore(it) } }
            }
        }
    }
}

@Composable fun HomeScreen() {
    Store.rev
    val t = today(); val h = nowDT().hour; val tod = Tod.of(h)
    val greet = if (h < 5) "Working late" else if (h < 12) "Good morning" else if (h < 17) "Good afternoon" else "Good evening"
    val md = myDay(t); val open = md.filter { it.s("status") != "done" }; val doneCnt = md.size - open.size
    val hrs = loggedHours(t)
    val overdueCnt = openTasks().count { it.s("due").isNotEmpty() && it.s("due") < t }
    val inboxCnt = live("inbox").size
    val hd = hGet(t); val S = hset()
    val masjid = PRAYERS.count { hd?.o("prayers")?.s(it.first) == "masjid" }
    val qPages = hd?.o("quran")?.n("pages")?.toInt() ?: 0; val qTarget = S.n("quranTarget").toInt().coerceAtLeast(1)
    val c = LocalContext.current
    val now = System.currentTimeMillis()
    val next = Cal.meetings().firstOrNull { it.end > now && dayOf(it.start) == t }
    val nextP = jamaat().firstOrNull { it.third > nowMin() && hd?.o("prayers")?.s(it.first).isNullOrEmpty() }
    val focalSub = when {
        md.isNotEmpty() -> "$doneCnt of ${md.size} done" + if (hrs > 0) " · ${fmtH(hrs)} h logged" else ""
        hrs > 0 -> "${fmtH(hrs)} h logged today"
        else -> "Clear slate — plan your day below"
    }
    val nextLabel = if (next != null) (if (next.start <= now) "Live now" else "Next meeting") else if (nextP != null) "Next jamaat" else "Next up"
    val nextTitle = next?.title ?: nextP?.let { "${it.second} jamaat" } ?: "Clear schedule ahead"
    val nextSub = next?.let { fmtClock(hmOf(it.start)) + " – " + fmtClock(hmOf(it.end)) } ?: nextP?.let { "At " + fmtClock(it.third) } ?: "Add blocks in My Day"
    val nextDest = if (next != null) "calendar" else if (nextP != null) "habits" else "myday"

    Box(Modifier.fillMaxSize().background(C.bg).background(Brush.radialGradient(listOf(tod.ambientA, Color.Transparent), center = Offset(920f, 520f), radius = 1000f))) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Store.rev
            // 4. FULL-BLEED EDGE-TO-EDGE HERO + 5. LAYERED GLASS OVER HERO ONLY
            item("hero") {
                Box(
                    Modifier.fillMaxWidth()
                        .background(Brush.linearGradient(tod.heroStops, start = Offset(0f, 0f), end = Offset(1100f, 900f)))
                        .background(Brush.radialGradient(listOf(tod.lightBloom, Color.Transparent), center = Offset(920f, 0f), radius = 820f))
                        .background(Brush.verticalGradient(listOf(Color(0x3D070A14), Color(0x6B070A14), Color(0x9E070A14))))
                ) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        // Greeting, Date, Top actions & 56sp Focal Count directly on the hero
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(longDate(t), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.heroInkMuted)
                                    Text("$greet, Umair", fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.4).sp, color = C.heroInkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                IconBtn(Icons.Outlined.Search, "Search", C.heroInk) { Nav.go("search") }
                                IconBtn(Icons.Outlined.AutoAwesome, "Ask Claude", C.heroInk) { Nav.go("claude") }
                            }
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text("${open.size}", fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.8).sp, color = C.heroInk, style = TextStyle(fontFeatureSettings = "tnum"))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(if (open.size == 1) "task left today" else "tasks left today", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = C.heroInk)
                                    Text(focalSub, fontSize = 13.sp, color = C.heroInkMuted, style = TextStyle(fontFeatureSettings = "tnum"))
                                }
                            }
                            // Strictly ONE primary button on Home
                            Button(
                                onClick = { Nav.go("myday") },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0F172A)),
                                contentPadding = PaddingValues(24.dp, 8.dp)
                            ) { Text("Open My Day", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                        }

                        // Layered frosted glass summary cards floating over the hero
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                GlassCard(Modifier.weight(1f), onClick = { if (next != null && next.meet.isNotEmpty()) openUrl(c, next.meet) else Nav.go(nextDest) }) {
                                    Text(nextLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.heroInkMuted, maxLines = 1)
                                    Text(nextTitle, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, color = C.heroInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(nextSub, fontSize = 13.sp, color = C.heroInkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFeatureSettings = "tnum"))
                                }
                                GlassCard(Modifier.weight(1f), alert = overdueCnt > 0, onClick = { Nav.go("tasks") }) {
                                    Text("Overdue", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.heroInkMuted)
                                    Text("$overdueCnt", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = if (overdueCnt > 0) Color(0xFFFECACA) else C.heroInk, style = TextStyle(fontFeatureSettings = "tnum"))
                                    Text(if (overdueCnt > 0) "Needs attention" else "All caught up", fontSize = 13.sp, color = C.heroInkMuted)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                GlassCard(Modifier.weight(1f), onClick = { Nav.go("inbox") }) {
                                    Text("Inbox", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.heroInkMuted)
                                    Text("$inboxCnt", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = C.heroInk, style = TextStyle(fontFeatureSettings = "tnum"))
                                    Text(if (inboxCnt > 0) "Ready to triage" else "Inbox zero", fontSize = 13.sp, color = C.heroInkMuted)
                                }
                                GlassCard(Modifier.weight(1f), onClick = { Nav.go("habits") }) {
                                    Text("Namaz & Quran", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.heroInkMuted, maxLines = 1)
                                    Text("$masjid/5", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = C.heroInk, style = TextStyle(fontFeatureSettings = "tnum"))
                                    Text("$qPages/$qTarget p · ${streak(::quranDone)}d streak", fontSize = 13.sp, color = C.heroInkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFeatureSettings = "tnum"))
                                }
                            }
                        }
                    }
                }
            }

            // Solid surfaces below the hero (zero glass)
            if (Update.found != null) solid("update") { UpdateCard() }
            if (!Sync.on) solid("sync") { CardBox(onClick = { Nav.go("settings") }) { Bold("Connect your Second Brain"); Hint("Add the sync code from your PC to see your tasks, notes and habits here. Tap to set up.") } }
            else if (Sync.error.isNotEmpty()) solid("syncerr") { Err(Sync.error) }
            if (cnQueue().isNotEmpty()) solid("cn") { FromClaudeBanner() }
            if (next != null && next.meet.isNotEmpty()) solid("meet") { CardBox(onClick = { Nav.go("calendar") }) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Column(Modifier.weight(1f)) { Hint(if (next.start <= now) "Happening now" else "Next meeting"); Bold(next.title); Hint(fmtClock(hmOf(next.start)) + " – " + fmtClock(hmOf(next.end))) }; Btn("Join") { openUrl(c, next.meet) } } } }
            if (nextP != null) solid("jamaat") { CardBox { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Column(Modifier.weight(1f)) { Bold("${nextP.second} jamaat"); Hint("at " + fmtClock(nextP.third)) }; Btn("Masjid") { hEdit(t) { o("prayers").put(nextP.first, "masjid") } }; Btn("Home") { hEdit(t) { o("prayers").put(nextP.first, "home") } } } } }
            solid("md-h") { Text("My Day  ${open.size}", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, style = TextStyle(fontFeatureSettings = "tnum")) }
            if (open.isEmpty()) solid("md-e") { Empty("Nothing planned. Tap the sun on any task to add it here.") }
            else items(open.take(8).size, { open[it].id.ifEmpty { "md-$it" } }) { Box(Modifier.padding(horizontal = 16.dp)) { TaskLine(open[it]) } }
            if (open.size > 8) solid("md-all") { Btn("See all ${open.size}") { Nav.go("myday") } }
            val todo = live("todo").filter { it.s("status") != "done" && it.s("due").isNotEmpty() && it.s("due") <= t }.sortedBy { it.s("due") + it.s("at") }
            if (todo.isNotEmpty()) { solid("pt-h") { Text("Personal  ${todo.size}", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp) }; items(todo.size, { todo[it].id.ifEmpty { "pt-$it" } }) { Box(Modifier.padding(horizontal = 16.dp)) { TodoLine(todo[it]) } } }
            val st = studyOpen()
            if (st.isNotEmpty()) { solid("st-h") { Text("Study  ${st.size}", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp) }; items(st.take(5).size, { st[it].id.ifEmpty { "st-$it" } }) { Box(Modifier.padding(horizontal = 16.dp)) { StudyLine(st[it]) } } }
            val pin = live("note").filter { it.b("pinned") }
            if (pin.isNotEmpty()) { solid("pn-h") { Text("Pinned notes", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp) }; items(pin.size, { pin[it].id.ifEmpty { "pn-$it" } }) { Box(Modifier.padding(horizontal = 16.dp)) { Line(pin[it].title, f = { Nav.go("item:" + pin[it].id) }) } } }
            val rv = Store.get("review-" + isoWeek())?.optJSONObject("checks"); val done = reviewItems().count { rv?.b(it.first) == true }
            if (dow(nowDT().toLocalDate()) in listOf(5, 6, 0) || done > 0) {
                solid("rv-h") { Text("Weekly review  $done", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp) }
                solid("rv-b") { CardBox(pad = 8) { reviewItems().forEach { (k, l) -> val on = rv?.b(k) == true; Row(verticalAlignment = Alignment.CenterVertically) { Tick(on, l) { val x = fixed("review-" + isoWeek(), "review", "week" to isoWeek()); x.put("checks", x.o("checks").put(k, !on)); Store.touch(x) }; Text(l, fontSize = 16.sp) } } } }
            }
        }
    }
}
@Composable fun Stat(n: String, l: String, m: Modifier, f: () -> Unit) = CardBox(m, f, 16) { Text(n, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(fontFeatureSettings = "tnum")); Hint(l) }

@Composable fun MoreScreen() = Page("More") { @Composable fun L(r: String, l: String, i: ImageVector) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { Nav.go(r) }.padding(8.dp, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Icon(i, null, tint = C.muted); Text(l, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium); Icon(Icons.Outlined.ChevronRight, null, tint = C.muted) }
    fun g(t: String, vararg x: Triple<String, String, ImageVector>) { head(t); one { CardBox(pad = 8) { x.forEach { L(it.first, it.second, it.third) } } } }
    g("Today", Triple("calendar", "Calendar", Icons.Outlined.CalendarMonth), Triple("personal", "Personal", Icons.Outlined.Checklist), Triple("inbox", "Inbox", Icons.Outlined.Inbox))
    g("Work", Triple("projects", "Projects", Icons.Outlined.Language), Triple("companies", "Companies", Icons.Outlined.Business), Triple("notes", "Notes", Icons.Outlined.Description), Triple("resources", "Resources", Icons.Outlined.Bookmarks), Triple("notetaker", "Notetaker", Icons.Outlined.Mic), Triple("jobs", "Jobs", Icons.Outlined.WorkOutline), Triple("interview", "Interview prep", Icons.Outlined.QuestionAnswer))
    g("Claude", Triple("claude", "My Claude", Icons.Outlined.AutoAwesome), Triple("notebooks", "Notebooks", Icons.AutoMirrored.Outlined.MenuBook))
    g("Life", Triple("habits", "Namaz and habits", Icons.Outlined.Spa), Triple("quran:0", "Quran", Icons.AutoMirrored.Outlined.MenuBook), Triple("azkar", "Azkar", Icons.Outlined.WbTwilight), Triple("gym", "Gym", Icons.Outlined.FitnessCenter), Triple("food", "Food", Icons.Outlined.Restaurant), Triple("study", "Study", Icons.Outlined.School))
    g("App", Triple("reminders", "Reminders", Icons.Outlined.Notifications), Triple("widgets", "Home screen widgets", Icons.Outlined.Widgets), Triple("archive", "Archive", Icons.Outlined.Archive), Triple("settings", "Settings and sync", Icons.Outlined.Settings)) }

@Composable fun CaptureSheet() { val t = Nav.captureText; var k by rememberSaveable { mutableStateOf("") }; fun close() { VoiceClip.cancel(); Nav.capture = false; Nav.captureText = "" }
    Sheet(::close) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Capture", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            VoiceMicBtn { spoken -> Nav.captureText = if (Nav.captureText.isBlank()) spoken else "${Nav.captureText} $spoken" }
        }
        if (VoiceClip.recording) Hint("Listening… tap stop when done.", color = C.red)
        else if (VoiceClip.busy) Spin("Transcribing voice…")
        Input(t, { Nav.captureText = it }, "An idea, a task, a link…", lines = 3)
        Choices(listOf("" to "Inbox", "t" to "Task", "todo" to "Personal", "n" to "Note", "r" to "Link"), k) { k = it }
        if (k == "t" && t.isNotBlank()) { val r = parseTask(t); Wrap { Chip(r.title, C.text); Chip(nameOf(r.area), C.co(r.area)); Chip(nameOf(r.project)); Chip(fmtDate(r.due) + " " + fmtClock(r.at), C.accent); if (r.est.isNotEmpty()) Chip(r.est + " h"); Chip(PRIO[r.priority] ?: "", C.red) } }
        if (k == "todo" && t.isNotBlank()) { val r = ptParse(t); Wrap { Chip(r.title, C.text); Chip(PT_LISTS[r.list.ifEmpty { "home" }]!!); if (r.due.isNotEmpty()) Chip(fmtDate(r.due) + " " + fmtClock(r.at), C.accent); if (r.rep.isNotEmpty()) Chip(repLabel(r.rep)) } }
        Btn("Save", Modifier.fillMaxWidth(), true, t.isNotBlank()) { if (k == "todo") { addTodo(t); Nav.say("Added to Personal") } else Nav.say(capture(if (k.isEmpty()) t else "$k: ${t.trim()}")); close() }
        Hint("Write or dictate naturally: “Fix hreflang @lavish fri 2pm ~45m p1” or “Pay electricity bill every month 6pm”.") } }

@Composable fun MyDayScreen() { Store.rev; var d by rememberSaveable { mutableStateOf(today()) }; var tab by rememberSaveable { mutableStateOf("tasks") }; var add by remember { mutableStateOf(false) }
    Page("My Day") { val j = jGet(d); val tasks = myDay(d); val openN = tasks.count { it.s("status") != "done" }
        one("focal") { FocalHeader("$openN", if (openN == 1) "task open" else "tasks open", "${fmtH(loggedHours(d))} h logged · ${tasks.size} planned") }
        one { DayNav(d) { d = it } }; one { Choices(listOf("tasks" to "Tasks", "blocks" to "Plan", "log" to "Hours", "end" to "Shutdown"), tab) { tab = it } }
        when (tab) {
            "tasks" -> { one { AddBox("Add a task for ${fmtDate(d)}") { addTask(it, myDay = d) } }; rows(tasks, "Nothing planned yet.") { TaskLine(it) }; val ids = tasks.map { it.id }.toSet(); val s = openTasks().filter { it.id !in ids && (it.s("priority") == "high" || (it.s("due").isNotEmpty() && it.s("due") <= addDays(d, 3))) }.sortedWith(taskOrder).take(5); if (s.isNotEmpty()) { head("Suggested"); rows(s, "") { x -> Line(x.title, nameOf(coOf(x)), C.co(coOf(x)), end = { Btn("Add") { setField(x, "myDay", d) } }) { Nav.go("item:" + x.id) } } } }
            "blocks" -> { val b = j?.list("blocks").orEmpty(); if (b.isEmpty()) one { Empty("No time blocks yet.") }; b.withIndex().sortedBy { toMin(it.value.s("start")) ?: 9999 }.forEach { (i, x) -> one("b$i") { Line(x.s("focus").ifEmpty { nameOf(x.s("co")).ifEmpty { "Focus" } }, fmtClock(x.s("start")) + " – " + fmtClock(x.s("end")) + "  " + nameOf(x.s("co")), C.co(x.s("co")), end = { IconBtn(Icons.Outlined.Close, "Remove block", C.muted) { jEdit(d) { getJSONArray("blocks").remove(i) } } }) } }; one { Btn("Add a time block", primary = true) { add = true } } }
            "log" -> { val l = j?.list("log").orEmpty(); one { CardBox { Bold("${fmtH(loggedHours(d))} h logged"); companies().forEach { c -> val v = loggedHours(d, c.id); val tg = c.n("dailyHours"); if (v > 0 || tg > 0) { Row { Text(c.title, Modifier.weight(1f), fontSize = 16.sp); Hint(fmtH(v) + (if (tg > 0) " / " + fmtH(tg) else "") + " h") }; if (tg > 0) Bar((v / tg).toFloat(), C.co(c.id)) } } } }; l.forEachIndexed { i, x -> one("l$i") { Line(x.s("what"), nameOf(rowCo(x)) + " · ${x.s("hours")} h", C.co(rowCo(x)), end = { IconBtn(Icons.Outlined.Close, "Remove entry", C.muted) { jEdit(d) { getJSONArray("log").remove(i) } } }) } }; one { Btn("Log work", primary = true) { add = true } } }
            else -> listOf("wins" to "Wins today", "blockers" to "Blockers", "tomorrow" to "First thing tomorrow").forEach { (k, l) -> one(k) { Saved("$d-$k", j?.s(k) ?: "", l, lines = 3) { v -> jEdit(d) { put(k, v) } } } } } }
    if (add) Sheet({ add = false }) { var co by remember { mutableStateOf("") }; var tx by remember { mutableStateOf("") }; val h0 = nowMin() / 60; var a by remember { mutableStateOf(pad(minOf(h0 + 1, 22)) + ":00") }; var b by remember { mutableStateOf(pad(minOf(h0 + 2, 23)) + ":00") }; var hrs by remember { mutableStateOf("") }; val plan = tab == "blocks"
        Text(if (plan) "Time block" else "Log work", fontSize = 24.sp, fontWeight = FontWeight.SemiBold); Pick("Company", co, coChoices()) { co = it }; Input(tx, { tx = it }, if (plan) "Focus" else "What did you do?")
        if (plan) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TimeBox("Start", a, Modifier.weight(1f), false) { a = it }; TimeBox("End", b, Modifier.weight(1f), false) { b = it } } else Input(hrs, { hrs = it }, "Hours, e.g. 1.5", number = true)
        val ok = if (plan) b > a else tx.isNotBlank() && (hrs.toDoubleOrNull() ?: 0.0) > 0; Btn("Save", Modifier.fillMaxWidth(), true, ok) { jEdit(d) { if (plan) getJSONArray("blocks").put(jo("start" to a, "end" to b, "co" to co, "focus" to tx)) else getJSONArray("log").put(jo("what" to tx, "co" to co, "proj" to "", "hours" to fmtH(hrs.toDouble()))) }; add = false } } }

@Composable fun TasksScreen() { Store.rev; var co by rememberSaveable { mutableStateOf("all") }; var f by rememberSaveable { mutableStateOf("open") }
    val allOpen = openTasks().filter { co == "all" || coOf(it) == co }; val od = allOpen.count { it.s("due").isNotEmpty() && it.s("due") < today() }; val td = allOpen.count { it.s("due") == today() || it.s("myDay") == today() }
    Page("Tasks", actions = { IconBtn(Icons.Outlined.Search, "Search") { Nav.go("search") } }) {
        one("focal") { FocalHeader("${allOpen.size}", if (allOpen.size == 1) "open task" else "open tasks", "$od overdue · $td due today") }
        if (cnQueue().isNotEmpty()) one("cn") { FromClaudeBanner() }
        one { AddBox("Add a task… fri 2pm ~45m p1") { addTask(it, if (co == "all") "" else co) } }; one { Choices(listOf("open" to "Open", "today" to "Due", "doing" to "In progress", "done" to "Done"), f) { f = it } }; one { Choices(listOf("all" to "All companies") + companies().map { it.id to it.title }, co) { co = it } }
        val l = live("task").filter { (co == "all" || coOf(it) == co) && when (f) { "done" -> it.s("status") == "done"; "today" -> it.s("status") != "done" && it.s("due").isNotEmpty() && it.s("due") <= today(); "doing" -> it.s("status") == "doing"; else -> it.s("status") != "done" } }
        if (f == "done") rows(l.sortedByDescending { it.l("doneAt") }.take(100), "Nothing done yet.") { TaskLine(it) }
        else if (co != "all") rows(l.sortedWith(taskOrder), "No tasks here.") { TaskLine(it) }
        else if (l.isEmpty()) one { Empty("No tasks here.") } else l.groupBy { coOf(it) }.toList().sortedBy { (k, _) -> companies().indexOfFirst { it.id == k }.let { if (it < 0) 99 else it } }.forEach { (k, x) -> head(nameOf(k).ifEmpty { "No company" }, x.size); rows(x.sortedWith(taskOrder), "") { TaskLine(it) } } } }

@Composable fun InboxScreen() {
    Store.rev
    val q = cnQueue()
    val regular = live("inbox").filter { !(it.s("src") == "connector" && it.s("cnKind") == "task") }.sortedByDescending { it.l("created") }
    val tot = q.size + regular.size
    Page("Inbox", "Turn each item into a task, note, resource or project.") {
        one("focal") { FocalHeader("$tot", if (tot == 1) "item to process" else "items to process", if (q.isNotEmpty()) "${q.size} from Claude · ${regular.size} captured" else if (tot > 0) "Ready to triage" else "Inbox zero") }
        one { AddBox("Capture anything", "Save") { Nav.say(capture(it)) } }
        if (q.isNotEmpty()) {
            one("cn-head") {
                CardBox {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.AutoAwesome, null, tint = C.accent)
                        Bold("From Claude  (${q.size})", Modifier.weight(1f))
                    }
                    Wrap {
                        Btn("Add all (${q.size})") {
                            val snaps = cnApproveAll()
                            Nav.say("Added ${snaps.size} task${if (snaps.size == 1) "" else "s"} from Claude", "Undo") { snaps.forEach { Store.restore(it) } }
                        }
                        Btn("Dismiss all") {
                            val snaps = cnDismissAll()
                            Nav.say("Dismissed ${snaps.size} item${if (snaps.size == 1) "" else "s"}", "Undo") { snaps.forEach { Store.restore(it) } }
                        }
                    }
                }
            }
            q.forEach { x ->
                one("cn-${x.id}") {
                    CardBox {
                        Saved("cn-t-${x.id}", x.title, "Task title") { v -> Store.edit(x.id) { put("title", v.take(160)) } }
                        if (x.s("body").isNotEmpty()) Hint(x.s("body"))
                        val co = coOf(x); val pr = x.s("project"); val due = validDate(x.s("due"))
                        Wrap {
                            if (co.isNotEmpty()) Chip(nameOf(co), C.co(co))
                            if (pr.isNotEmpty()) Chip(nameOf(pr))
                            if (due.isNotEmpty()) Chip("due ${fmtDate(due)}", C.accent)
                            PRIO[x.s("priority")]?.let { Chip(it, if (x.s("priority") == "high") C.red else C.muted) }
                            if (x.s("cnSource").isNotEmpty()) Chip(x.s("cnSource"))
                            else if (x.s("cnFrom").isNotEmpty()) Chip("From ${x.s("cnFrom")}")
                        }
                        Wrap {
                            Btn("Add") {
                                val snap = cnApprove(x.id)
                                if (snap != null) Nav.say("Added to Tasks", "Undo") { Store.restore(snap) }
                            }
                            Btn("Dismiss") {
                                val snap = cnDismiss(x.id)
                                if (snap != null) Nav.say("Dismissed", "Undo") { Store.restore(snap) }
                            }
                        }
                    }
                }
            }
        }
        if (q.isNotEmpty() && regular.isNotEmpty()) head("Inbox", regular.size)
        if (q.isEmpty() || regular.isNotEmpty()) rows(regular, "Inbox zero.") { x ->
            CardBox {
                Text(x.title, Modifier.fillMaxWidth().clickable { Nav.go("item:" + x.id) }, fontSize = 16.sp)
                Wrap {
                    listOf("task", "note", "resource", "project").forEach { k -> Btn(KLABEL[k]!!) { convert(x, k); Nav.say("Moved to ${KLABEL[k]}s") } }
                    IconBtn(Icons.Outlined.Delete, "Delete", C.muted) { val snap = JSONObject(x.toString()); Store.remove(x.id); Nav.say("Deleted", "Undo") { Store.restore(snap) } }
                }
            }
        }
    }
}
@Composable fun ProjectsScreen() { val allP = live("project"); val actN = allP.count { it.s("status").ifEmpty { "planning" } == "active" }
    Page("Projects", actions = { IconBtn(Icons.Outlined.Add, "New project") { Nav.go("item:" + Store.create("kind" to "project", "title" to "", "emoji" to "🌐", "status" to "active", "area" to "").id) } }) {
        one("focal") { FocalHeader("$actN", if (actN == 1) "active project" else "active projects", "${allP.size} total") }
        PSTATUS.forEach { (k, l) -> val p = allP.filter { it.s("status").ifEmpty { "planning" } == k }; if (p.isNotEmpty()) { head(l, p.size); rows(p.sortedBy { it.title.lowercase() }, "") { ProjLine(it) } } }; if (allP.isEmpty()) one { Empty("No projects yet.") } } }
@Composable fun ProjLine(p: JSONObject) { Store.rev; val (d, n) = progress(p.id); CardBox(onClick = { Nav.go("item:" + p.id) }) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Text(p.s("emoji").ifEmpty { "🌐" }, fontSize = 16.sp); Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Bold(p.title.ifEmpty { "Untitled" }); Hint(listOf(nameOf(p.s("area")), "$d/$n tasks", p.s("deadline").let { if (it.isEmpty()) "" else "due " + fmtDate(it) }).filter { it.isNotEmpty() }.joinToString(" · ")) } }; if (n > 0) Bar(d / n.toFloat(), C.co(p.s("area"))) } }
@Composable fun CompaniesScreen() { val cos = companies()
    Page("Companies", actions = { IconBtn(Icons.Outlined.Add, "New company") { val n = cos.size; Nav.go("item:" + Store.create("kind" to "area", "title" to "", "emoji" to "🏢", "color" to listOf("blue", "purple", "green", "orange", "teal", "pink", "red", "yellow")[n % 8], "order" to n).id) } }) {
        one("focal") { FocalHeader("${cos.size}", if (cos.size == 1) "company" else "companies", "${openTasks().size} open tasks across workspace") }
        rows(cos, "No companies yet.") { c -> Line((c.s("emoji") + " " + c.title).trim(), "Projects ${live("project").count { it.s("area") == c.id && it.s("status") != "done" }} · Open tasks ${openTasks().count { coOf(it) == c.id }}", C.co(c.id)) { Nav.go("item:" + c.id) } } } }
@Composable fun NotesScreen() { Store.rev; var f by rememberSaveable { mutableStateOf("All") }; var q by rememberState(""); val allN = live("note"); Page("Notes", actions = { IconBtn(Icons.Outlined.Add, "New note") { Nav.go("item:" + Store.create("kind" to "note", "title" to "", "ntype" to (if (f == "All") "Note" else f), "project" to "", "area" to "").id) } }) {
    one("focal") { FocalHeader("${allN.size}", if (allN.size == 1) "note" else "notes", "${allN.count { it.b("pinned") }} pinned") }
    one { Input(q, { q = it }, "Search notes") }; one { Choices((listOf("All") + NTYPES).map { it to it }, f) { f = it } }
    rows(allN.filter { (f == "All" || it.s("ntype").ifEmpty { "Note" } == f) && (q.isBlank() || (it.title + " " + it.s("body")).contains(q.trim(), true)) }.sortedWith(compareBy({ !it.b("pinned") }, { -it.l("updated") })), "No notes here.") { n -> Line((if (n.b("pinned")) "📌 " else "") + n.title.ifEmpty { "Untitled" }, listOf(n.s("ntype").ifEmpty { "Note" }, nameOf(coOf(n)), fmtDate(dayOf(n.l("updated")))).filter { it.isNotEmpty() }.joinToString(" · ")) { Nav.go("item:" + n.id) } } } }
@Composable fun ResourcesScreen() { Store.rev; var f by rememberSaveable { mutableStateOf("All") }; val c = LocalContext.current; val allR = live("resource"); Page("Resources", actions = { IconBtn(Icons.Outlined.Add, "New resource") { Nav.go("item:" + Store.create("kind" to "resource", "title" to "", "rtype" to (if (f == "All") "Link" else f), "url" to "", "project" to "", "area" to "").id) } }) {
    one("focal") { FocalHeader("${allR.size}", if (allR.size == 1) "saved resource" else "saved resources", if (f == "All") "All resource types" else "Filtered by $f") }
    one { Choices((listOf("All") + RTYPES).map { it to it }, f) { f = it } }; rows(allR.filter { f == "All" || it.s("rtype").ifEmpty { "Link" } == f }.sortedByDescending { it.l("updated") }, "Nothing saved here.") { r -> Line(r.title, listOf(r.s("rtype"), nameOf(coOf(r)), r.s("tags")).filter { it.isNotEmpty() }.joinToString(" · "), end = { if (r.s("url").startsWith("https://")) IconBtn(Icons.AutoMirrored.Outlined.OpenInNew, "Open link", C.accent) { openUrl(c, r.s("url")) } }) { Nav.go("item:" + r.id) } } } }
@Composable fun ArchiveScreen() { val arch = Store.items.values.filter { it.b("archived") && it.kind in KLABEL }.sortedByDescending { it.l("updated") }
    Page("Archive") { one("focal") { FocalHeader("${arch.size}", if (arch.size == 1) "archived item" else "archived items", "Restore any time") }
        rows(arch, "Archive is empty.") { x -> Line(x.title, KLABEL[x.kind]!!, end = { Btn("Restore") { x.put("archived", false); Store.touch(x) } }) { if (x.kind != "habit") Nav.go("item:" + x.id) } } } }
@Composable fun SearchScreen() { Store.rev; var q by rememberState(""); Page("Search") { one { Input(q, { q = it }, "Search everything") }; if (q.trim().length > 1) rows(Store.items.values.filter { it.kind in listOf("task", "note", "project", "area", "resource", "inbox", "todo", "study", "convo", "job") && (it.title + " " + it.s("body") + " " + it.s("company")).contains(q.trim(), true) }.sortedWith(compareBy({ it.b("archived") }, { !it.title.contains(q.trim(), true) }, { -it.l("updated") })).take(60), "Nothing found.") { x -> Line(x.title, listOf(KLABEL[x.kind] ?: mapOf("todo" to "Personal", "study" to "Study", "convo" to "Chat", "job" to "Job")[x.kind]!!, nameOf(coOf(x)), if (x.b("archived")) "Archived" else "").filter { it.isNotEmpty() }.joinToString(" · ")) { Nav.go(when (x.kind) { "todo" -> "personal"; "study" -> "study"; "convo" -> if (x.s("nb").isNotEmpty()) "nb:" + x.s("nb") else "chat:" + x.id; "job" -> "job:" + x.id; else -> "item:" + x.id }) } } } }

@Composable fun ItemScreen(id: String) { Store.rev; val it = Store.get(id); val c = LocalContext.current; if (it == null) { Page("Not found") { one { Empty("This item was deleted.") } }; return }; val k = it.kind; val co = coOf(it)
    fun set(f: String, v: Any?) { Store.get(id)?.let { x -> setField(x, f, v) } }
    Page(KLABEL[k] ?: "Item", actions = { if (k == "task") Btn(if (it.s("status") == "done") "Reopen" else "Done", primary = it.s("status") != "done") { toggleTask(it) } }) {
        one("t") { Saved("$id-t", it.title, "Title", lines = if (k == "project" || k == "area") 1 else 2) { v -> set("title", v) } }
        if (k in listOf("inbox", "task", "note", "resource")) one("k") { Choices(listOf("inbox", "task", "note", "resource", "project").map { x -> x to KLABEL[x]!! }, k) { x -> if (x != k) convert(it, x) } }
        if (k != "area") one("co") { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Pick("Company", co, coChoices(), Modifier.weight(1f)) { v -> set("area", v) }; if (k != "project" && k != "inbox") Pick("Project", it.s("project"), projChoices(co), Modifier.weight(1f)) { v -> set("project", v) } } }
        when (k) {
            "task" -> { one("st") { Choices(TSTATUS.toList(), it.s("status").ifEmpty { "todo" }) { v -> set("status", v) } }; one("pr") { Choices(listOf("" to "No priority") + PRIO.toList().reversed(), it.s("priority")) { v -> set("priority", v) } }
                one("du") { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { DateBox("Due", it.s("due"), Modifier.weight(1f)) { v -> set("due", v) }; TimeBox("Reminder time", it.s("at"), Modifier.weight(1f)) { v -> if (v.isNotEmpty() && it.s("due").isEmpty()) it.put("due", today()); set("at", v) } } }
                one("md") { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { DateBox("My Day", it.s("myDay"), Modifier.weight(1f)) { v -> set("myDay", v) }; Saved("$id-e", it.s("est"), "Hours", Modifier.weight(1f), number = true) { v -> set("est", v) } } } }
            "note" -> one("nt") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Pick("Note type", it.s("ntype").ifEmpty { "Note" }, NTYPES.map { x -> x to x }) { v -> set("ntype", v) }; Switchy("Pin to Home", on = it.b("pinned")) { v -> set("pinned", v) } } }
            "resource" -> one("rs") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Pick("Type", it.s("rtype").ifEmpty { "Link" }, RTYPES.map { x -> x to x }) { v -> set("rtype", v) }; Saved("$id-u", it.s("url"), "Link, https://…") { v -> set("url", v.trim()) }; if (it.s("url").startsWith("https://")) Btn("Open link") { openUrl(c, it.s("url")) }; Saved("$id-g", it.s("tags"), "Tags, comma separated") { v -> set("tags", v) } } }
            "project" -> one("pj") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Choices(PSTATUS.toList(), it.s("status").ifEmpty { "planning" }) { v -> set("status", v) }; Saved("$id-w", it.s("site"), "Website, https://…") { v -> set("site", v.trim()) }; if (it.s("site").startsWith("https://")) Btn("Open website") { openUrl(c, it.s("site")) }; DateBox("Deadline", it.s("deadline")) { v -> set("deadline", v) }; Saved("$id-o", it.s("goal"), "Goal: what does done look like?", lines = 2) { v -> set("goal", v) } } }
            "area" -> one("ar") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Saved("$id-r", it.s("role"), "My role") { v -> set("role", v) }; Saved("$id-h", it.s("dailyHours"), "Daily hours target", number = true) { v -> set("dailyHours", v) }; Saved("$id-s", it.s("timesheetUrl"), "Timesheet link, https://…") { v -> set("timesheetUrl", v.trim()) }; if (it.s("timesheetUrl").startsWith("https://")) Btn("Open timesheet") { openUrl(c, it.s("timesheetUrl")) }; Hint("Colour"); Choices(listOf("blue", "purple", "red", "orange", "green", "teal", "pink", "yellow", "gray").map { x -> x to x }, it.s("color")) { v -> set("color", v) } } } }
        if (k == "note" && it.s("ntype") == "Meeting" && it.s("body").contains(MARK)) one("mt") { MeetingCard(it) }
        one("b") { Saved("$id-b", it.s("body"), if (k == "note") "Write your note…" else "Details", lines = if (k == "note") 10 else 5) { v -> set("body", v) } }
        if (k == "task") { if (it.s("prompt").isNotEmpty()) one("p") { CardBox { Row(verticalAlignment = Alignment.CenterVertically) { Bold("Claude prompt", Modifier.weight(1f)); Btn("Copy") { copy(c, it.s("prompt")) } }; Hint(it.s("prompt").take(400)) } }
            head("Updates"); one("ua") { AddBox("What happened today?") { v -> Store.edit(id) { val a = optJSONArray("updates") ?: JSONArray(); a.put(jo("id" to uid(), "date" to today(), "text" to v.take(2000), "at" to System.currentTimeMillis())); put("updates", a) } } }; it.list("updates").sortedByDescending { u -> u.s("date") + u.l("at") }.forEach { u -> one("u" + u.id) { Line(u.s("text"), fmtDate(u.s("date")), end = { IconBtn(Icons.Outlined.Close, "Delete update", C.muted) { Store.edit(id) { put("updates", ja(list("updates").filter { x -> x.id != u.id })) } } }) } } }
        if (k == "project" || k == "area") { val ts = openTasks().filter { x -> if (k == "area") coOf(x) == id else x.s("project") == id }.sortedWith(taskOrder); if (k == "area") { val ps = live("project").filter { x -> x.s("area") == id }; head("Projects", ps.size); rows(ps, "No projects yet.") { x -> ProjLine(x) } }
            head("Open tasks", ts.size); one("at") { AddBox("Add a task here") { v -> if (k == "area") addTask(v, id) else addTask(v, it.s("area"), id) } }; rows(ts, "No open tasks.") { x -> TaskLine(x) }
            listOf("note" to "Notes", "resource" to "Resources").forEach { (kk, l) -> val x = live(kk).filter { n -> if (k == "area") coOf(n) == id else n.s("project") == id }.sortedByDescending { n -> n.l("updated") }; if (x.isNotEmpty()) { head(l, x.size); rows(x, "") { n -> Line(n.title, fmtDate(dayOf(n.l("updated")))) { Nav.go("item:" + n.id) } } } } }
        one("z") { Wrap(Modifier.padding(top = 12.dp)) { Btn(if (it.b("archived")) "Restore" else "Archive") { val snap = JSONObject(it.toString()); val a = !it.b("archived"); set("archived", a); if (a) { Nav.back(); Nav.say("Archived", "Undo") { Store.restore(snap) } } }; Delete { val snap = JSONObject(it.toString()); Nav.back(); Store.remove(id); Nav.say("Deleted", "Undo") { Store.restore(snap) } } } } } }

// ---------- Personal ----------
@Composable fun TodoLine(t: JSONObject, edit: () -> Unit = { Nav.go("personal") }) { Store.rev; val done = t.s("status") == "done"; Line(t.title, listOf(PT_LISTS[t.s("list")] ?: "Home", listOf(fmtDate(t.s("due")), fmtClock(t.s("at"))).filter { it.isNotEmpty() }.joinToString(" "), if (t.s("rep").isEmpty()) "" else repLabel(t.s("rep"))).filter { it.isNotEmpty() }.joinToString(" · "), end = { if (!done && t.s("due").isNotEmpty() && t.s("due") < today()) Chip("Late", C.red); Tick(done, if (done) "Mark not done" else "Mark done") { Nav.say(todoDone(t)) } }, f = edit) }
@Composable fun PersonalScreen() { Store.rev; var f by rememberSaveable { mutableStateOf("") }; var ed by rememberSaveable { mutableStateOf("") }; Page("Personal", "Home, errands, bills and family, kept apart from work.") { one { AddBox("Pay electricity bill fri 6pm") { addTodo(it) } }; one { Choices(listOf("" to "All") + PT_LISTS.toList(), f) { f = it } }
        val l = live("todo").filter { f.isEmpty() || it.s("list") == f }; val o = l.filter { it.s("status") != "done" }.sortedBy { it.s("due").ifEmpty { "9999" } + it.s("at").ifEmpty { "99" } }; val t = today(); val now = o.filter { it.s("due").isNotEmpty() && it.s("due") <= t }; val later = o.filter { it.s("due") > t }; val no = o.filter { it.s("due").isEmpty() }
        head("Today", now.size); rows(now, "Nothing due today.") { x -> TodoLine(x) { ed = x.id } }; if (later.isNotEmpty()) { head("Coming up", later.size); rows(later, "") { x -> TodoLine(x) { ed = x.id } } }; if (no.isNotEmpty()) { head("No date", no.size); rows(no, "") { x -> TodoLine(x) { ed = x.id } } }; val dn = l.filter { it.s("status") == "done" }.sortedByDescending { it.l("doneAt") }.take(20); if (dn.isNotEmpty()) { head("Done"); rows(dn, "") { x -> TodoLine(x) { ed = x.id } } } }
    val it = Store.get(ed); if (it != null) Sheet({ ed = "" }) { Store.rev; fun set(k: String, v: Any) { val it = Store.get(ed) ?: return; it.put(k, v); if (k == "rep" && v != "" && it.s("due").isEmpty()) it.put("due", today()); if (k == "at" && v != "" && it.s("due").isEmpty()) it.put("due", if (v.toString() > nowHM()) today() else addDays(today(), 1)); it.put("dom", if (Regex("^[my]").containsMatchIn(it.s("rep")) && it.s("due").isNotEmpty()) it.s("due").takeLast(2).toInt() else 0); Store.touch(it) }
        Saved("$ed-t", it.title, "What to do") { v -> set("title", v.take(300)) }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { DateBox("Date", it.s("due"), Modifier.weight(1f)) { v -> set("due", v) }; TimeBox("Reminder", it.s("at"), Modifier.weight(1f)) { v -> set("at", v) } }
        Pick("List", it.s("list").ifEmpty { "home" }, PT_LISTS.toList()) { v -> set("list", v) }; Pick("Repeat", it.s("rep"), PT_REP.toList() + if (it.s("rep") in PT_REP) emptyList() else listOf(it.s("rep") to repLabel(it.s("rep")))) { v -> set("rep", v) }
        if (it.s("rep").isNotEmpty()) Pick("Next date counts from", it.s("repFrom"), listOf("" to "The due date", "done" to "When I tick it done")) { v -> set("repFrom", v) }; if (it.s("at").isNotEmpty()) Pick("Also remind", it.n("early").toInt().toString(), listOf("0" to "Only at the time", "1" to "1 day before", "2" to "2 days before", "3" to "3 days before", "7" to "A week before")) { v -> set("early", v.toInt()) }
        Saved("$ed-n", it.s("notes"), "Notes", lines = 3) { v -> set("notes", v.take(5000)) }; Delete { val x = ed; ed = ""; Store.remove(x) } } }
