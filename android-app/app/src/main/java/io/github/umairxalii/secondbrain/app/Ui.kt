package io.github.umairxalii.secondbrain.app

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject

/** Colours from the Second Brain Obsidian Craft design (DESIGN.md): calibrated slate/obsidian surfaces, hairline borders, precision cobalt accent. */
object C {
    private var prefs: android.content.SharedPreferences? = null
    var mode by mutableStateOf(""); private set // "" = auto, "light", "dark"
    var dark by mutableStateOf(false)
    fun init(c: android.content.Context) { prefs = c.applicationContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE); mode = prefs?.getString("theme", "") ?: "" }
    fun saveTheme(m: String) { mode = m; prefs?.edit()?.putString("theme", m)?.apply() }
    val bg get() = if (dark) Color(0xFF0A0B0E) else Color(0xFFF7F8FA); val card get() = if (dark) Color(0xFF13161D) else Color.White; val soft get() = if (dark) Color(0xFF1C202A) else Color(0xFFE8ECF2)
    val elevated get() = if (dark) Color(0xFF1A1E28) else Color.White
    val text get() = if (dark) Color(0xFFE6E8EE) else Color(0xFF181A20); val muted get() = if (dark) Color(0xFF9198A6) else Color(0xFF5A6270); val line get() = if (dark) Color(0x1AFFFFFF) else Color(0x170F172A)
    val accent get() = if (dark) Color(0xFF3B82F6) else Color(0xFF2563EB); val red get() = if (dark) Color(0xFFEF4444) else Color(0xFFDC2626); val orange get() = if (dark) Color(0xFFF59E0B) else Color(0xFFD97706); val green get() = if (dark) Color(0xFF22C55E) else Color(0xFF16A34A); val purple = Color(0xFF8E5CC8)
    fun co(id: String) = when (Store.get(id)?.s("color")) { "blue" -> Color(0xFF3B82F6); "purple" -> purple; "red" -> red; "orange" -> orange; "green" -> green; "teal" -> Color(0xFF14B8A6); "pink" -> Color(0xFFEC4899); "yellow" -> Color(0xFFEAB308); else -> Color(0xFF858D9C) }
    fun hex(s: String) = runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(accent)
}
@Composable fun AppTheme(content: @Composable () -> Unit) {
    val sysDark = isSystemInDarkTheme()
    val d = when (C.mode) { "dark" -> true; "light" -> false; else -> sysDark }
    SideEffect { C.dark = d }; if (C.dark != d) C.dark = d
    val s = (if (d) darkColorScheme() else lightColorScheme()).copy(primary = C.accent, onPrimary = Color.White, background = C.bg, onBackground = C.text, surface = C.card, onSurface = C.text, onSurfaceVariant = C.muted, surfaceContainer = C.card, surfaceContainerHigh = C.elevated, surfaceContainerLow = C.card, surfaceContainerHighest = C.soft, outline = C.line, outlineVariant = C.line, secondaryContainer = C.accent.copy(alpha = .15f), onSecondaryContainer = C.text)
    MaterialTheme(s) { CompositionLocalProvider(LocalContentColor provides C.text, content = content) } }

@Composable fun Page(title: String, sub: String = "", state: LazyListState = rememberLazyListState(), actions: @Composable RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) { Store.rev
    Column(Modifier.fillMaxSize()) { Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (Nav.route !in Nav.tabs) IconBtn(Icons.AutoMirrored.Outlined.ArrowBack, "Back") { Nav.back() } else Spacer(Modifier.width(10.dp))
        Text(title, Modifier.weight(1f), fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis); actions() }
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(16.dp, 6.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { Store.rev; if (sub.isNotEmpty()) item { Hint(sub) }; content() } } }
fun LazyListScope.one(key: Any? = null, c: @Composable LazyItemScope.() -> Unit) = item(key, content = c)
fun LazyListScope.head(t: String, n: Int? = null) = item { Text(buildAnnotatedString { append(t); if (n != null) withStyle(SpanStyle(C.muted, fontWeight = FontWeight.Normal)) { append("  $n") } }, Modifier.padding(top = 10.dp, start = 4.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp) }
fun LazyListScope.rows(l: List<JSONObject>, empty: String, row: @Composable (JSONObject) -> Unit) { if (l.isEmpty()) item { Empty(empty) } else items(l.size, { l[it].id.ifEmpty { it } }) { row(l[it]) } }
@Composable fun CardBox(m: Modifier = Modifier, onClick: (() -> Unit)? = null, pad: Int = 14, c: @Composable ColumnScope.() -> Unit) = Column(m.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.card).border(1.dp, C.line, RoundedCornerShape(14.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(pad.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = c)
@Composable fun Hint(t: String, m: Modifier = Modifier, color: Color = C.muted) = Text(t, m, color = color, fontSize = 13.sp, lineHeight = 18.sp)
@Composable fun Bold(t: String, m: Modifier = Modifier) = Text(t, m, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
@Composable fun Empty(t: String) = Text(t, Modifier.fillMaxWidth().padding(14.dp), color = C.muted, fontSize = 14.sp)
@Composable fun Err(t: String) { if (t.isNotEmpty()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.red.copy(alpha = .12f)).border(1.dp, C.red.copy(alpha = .28f), RoundedCornerShape(10.dp)).padding(12.dp)) { Text(t, color = C.red, fontSize = 14.sp) } }
@Composable fun IconBtn(i: ImageVector, d: String, tint: Color = C.text, on: Boolean = true, f: () -> Unit) = IconButton(f, enabled = on) { Icon(i, d, tint = tint) }
@Composable fun Btn(t: String, m: Modifier = Modifier, primary: Boolean = false, on: Boolean = true, danger: Boolean = false, f: () -> Unit) = Button(f, m.heightIn(min = 42.dp), on, RoundedCornerShape(10.dp), ButtonDefaults.buttonColors(if (primary) C.accent else C.soft, if (primary) Color.White else if (danger) C.red else C.text), border = if (primary) null else BorderStroke(1.dp, C.line), contentPadding = PaddingValues(14.dp, 8.dp)) { Text(t, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1) }
@OptIn(ExperimentalLayoutApi::class) @Composable fun Wrap(m: Modifier = Modifier, c: @Composable FlowRowScope.() -> Unit) = FlowRow(m, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), content = c)
@Composable fun Chip(t: String, color: Color = C.muted) { if (t.isNotEmpty()) Text(t, Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = .14f)).padding(7.dp, 2.dp), color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
@Composable fun Choice(t: String, on: Boolean, f: () -> Unit) = Text(t, Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) C.accent else C.soft).border(1.dp, if (on) Color.Transparent else C.line, RoundedCornerShape(10.dp)).clickable(onClick = f).padding(13.dp, 8.dp), color = if (on) Color.White else C.text, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2)
@Composable fun Choices(l: List<Pair<String, String>>, v: String, f: (String) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { l.forEach { (k, t) -> Choice(t, k == v) { f(k) } } }
@Composable fun Tick(on: Boolean, label: String, color: Color = C.accent, f: () -> Unit) = Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = f).semantics { contentDescription = label }, Alignment.Center) { Box(Modifier.size(22.dp).clip(CircleShape).background(if (on) color else Color.Transparent).border(1.5.dp, if (on) color else C.muted.copy(alpha = .55f), CircleShape), Alignment.Center) { if (on) Icon(Icons.Outlined.Check, null, Modifier.size(14.dp), Color.White) } }
@Composable fun Dot(c: Color) = Box(Modifier.size(9.dp).clip(CircleShape).background(c))
@Composable fun Bar(v: Float, c: Color = C.accent) = Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(C.soft)) { Box(Modifier.fillMaxWidth(v.coerceIn(0f, 1f)).fillMaxHeight().background(c)) }
@Composable fun Line(title: String, sub: String = "", color: Color? = null, icon: ImageVector? = null, end: @Composable RowScope.() -> Unit = {}, f: (() -> Unit)? = null) = CardBox(onClick = f, pad = 12) { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { if (color != null) Dot(color); if (icon != null) Icon(icon, null, tint = C.accent); Column(Modifier.weight(1f)) { Text(title.ifEmpty { "Untitled" }, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis); if (sub.isNotEmpty()) Hint(sub) }; end() } }
@Composable fun Switchy(t: String, sub: String = "", on: Boolean, f: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(t, fontSize = 15.sp); if (sub.isNotEmpty()) Hint(sub) }; Switch(on, f) }

@Composable fun Input(v: String, set: (String) -> Unit, label: String, m: Modifier = Modifier.fillMaxWidth(), lines: Int = 1, number: Boolean = false, secret: Boolean = false, done: (() -> Unit)? = null, focus: (Boolean) -> Unit = {}) = OutlinedTextField(v, set, m.onFocusChanged { focus(it.isFocused) }, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = lines == 1, minLines = lines, shape = RoundedCornerShape(10.dp),
    visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions = KeyboardOptions(capitalization = if (secret) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, autoCorrectEnabled = !secret, keyboardType = if (number) KeyboardType.Decimal else if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = if (done != null) ImeAction.Done else ImeAction.Default), keyboardActions = KeyboardActions(onDone = { done?.invoke() }),
    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = C.card, unfocusedContainerColor = C.card, unfocusedBorderColor = C.line, focusedBorderColor = C.accent.copy(alpha = .75f)))
/** A field that saves by itself shortly after typing stops, and when you leave it. */
@Composable fun Saved(id: String, v: String, label: String, m: Modifier = Modifier.fillMaxWidth(), lines: Int = 1, number: Boolean = false, save: (String) -> Unit) { var t by remember(id) { mutableStateOf(v) }; var edited by remember(id) { mutableStateOf(false) }; var foc by remember(id) { mutableStateOf(false) }; val s by rememberUpdatedState(save)
    LaunchedEffect(v) { if (!foc && !edited) t = v }; LaunchedEffect(t) { if (edited) { delay(600); s(t); edited = false } }
    DisposableEffect(id) { onDispose { if (edited) s(t) } }; Input(t, { t = it; edited = true }, label, m, lines, number, focus = { foc = it }) }
@Composable fun AddBox(label: String, button: String = "Add", busy: Boolean = false, f: (String) -> Unit) { var t by rememberState(""); fun go() { if (t.isNotBlank() && !busy) { f(t.trim()); t = "" } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Input(t, { t = it }, label, Modifier.weight(1f), done = ::go); Btn(button, primary = true, on = t.isNotBlank() && !busy, f = ::go) } }
@Composable fun rememberState(v: String) = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(v) }
@Composable fun Pick(label: String, v: String, l: List<Pair<String, String>>, m: Modifier = Modifier, f: (String) -> Unit) { var o by remember { mutableStateOf(false) }; Box(m) { Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.soft).border(1.dp, C.line, RoundedCornerShape(10.dp)).clickable { o = true }.padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Hint(label); Text(l.find { it.first == v }?.second ?: v.ifEmpty { "None" }, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Icon(Icons.Outlined.ExpandMore, null, tint = C.muted) }
    DropdownMenu(o, { o = false }) { l.forEach { (k, t) -> DropdownMenuItem({ Text(t, fontWeight = if (k == v) FontWeight.Bold else null) }, { o = false; f(k) }) } } } }
@Composable private fun Tap(label: String, t: String, m: Modifier, clear: (() -> Unit)?, f: () -> Unit) = Row(m.clip(RoundedCornerShape(10.dp)).background(C.soft).border(1.dp, C.line, RoundedCornerShape(10.dp)).clickable(onClick = f).padding(12.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Hint(label); Text(t.ifEmpty { "Not set" }, fontSize = 15.sp, maxLines = 1) }; if (clear != null && t.isNotEmpty()) Icon(Icons.Outlined.Close, "Clear $label", Modifier.size(28.dp).clickable(onClick = clear).padding(4.dp), C.muted) }
@Composable fun DateBox(label: String, v: String, m: Modifier = Modifier.fillMaxWidth(), clear: Boolean = true, f: (String) -> Unit) { val c = LocalContext.current; Tap(label, fmtDate(v), m, if (clear) ({ f("") }) else null) { val d = day(v) ?: day(today())!!; DatePickerDialog(c, { _, y, mo, da -> f("$y-${pad(mo + 1)}-${pad(da)}") }, d.year, d.monthValue - 1, d.dayOfMonth).show() } }
@Composable fun TimeBox(label: String, v: String, m: Modifier = Modifier.fillMaxWidth(), clear: Boolean = true, f: (String) -> Unit) { val c = LocalContext.current; Tap(label, fmtClock(v), m, if (clear) ({ f("") }) else null) { val t = toMin(v) ?: (nowMin() / 60 * 60); TimePickerDialog(c, { _, h, mi -> f(pad(h) + ":" + pad(mi)) }, t / 60, t % 60, false).show() } }
@Composable fun DayNav(d: String, set: (String) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { IconBtn(Icons.Outlined.ChevronLeft, "Previous day") { set(addDays(d, -1)) }; DateBox("Day", d, Modifier.weight(1f), false) { set(it) }; if (d != today()) Btn("Today") { set(today()) }; IconBtn(Icons.Outlined.ChevronRight, "Next day") { set(addDays(d, 1)) } }
@Composable fun Delete(t: String = "Delete", f: () -> Unit) { var sure by remember { mutableStateOf(false) }; LaunchedEffect(sure) { if (sure) { delay(4000); sure = false } }; Btn(if (sure) "Tap again to delete" else t, danger = true) { if (sure) f() else sure = true } }
@OptIn(ExperimentalMaterial3Api::class) @Composable fun Sheet(close: () -> Unit, c: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = C.bg) { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 28.dp), Arrangement.spacedBy(12.dp), content = c) }
@Composable fun Spin(t: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Hint(t) }
fun coChoices(none: String = "None") = listOf("" to none) + companies().map { it.id to it.title.ifEmpty { "Untitled" } }
fun projChoices(co: String) = listOf("" to "None") + live("project").filter { (co.isEmpty() || it.s("area") == co) && it.s("status") != "done" }.map { it.id to it.title.ifEmpty { "Untitled" } }
fun copy(c: android.content.Context, t: String) { c.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Second Brain", t)); Nav.say("Copied") }
fun mail(c: android.content.Context, to: String, sub: String, body: String) { runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + android.net.Uri.encode(to) + "?subject=" + android.net.Uri.encode(sub) + "&body=" + android.net.Uri.encode(body)))) }.onFailure { Nav.say("No email app found") } }

@Composable fun TaskLine(t: JSONObject, day: Boolean = true) { Store.rev; val done = t.s("status") == "done"; val due = t.s("due"); val co = coOf(t)
    CardBox(onClick = { Nav.go("item:" + t.id) }, pad = 6) { Row(verticalAlignment = Alignment.CenterVertically) { Tick(done, if (done) "Mark not done" else "Mark done") { val snap = JSONObject(t.toString()); toggleTask(t); if (!done) Nav.say("Done", "Undo") { Store.restore(snap) } }
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) { Text(t.title.ifEmpty { "Untitled" }, fontSize = 15.sp, color = if (done) C.muted else C.text, textDecoration = if (done) TextDecoration.LineThrough else null, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val sub = listOf(nameOf(co), nameOf(t.s("project")), if (t.s("status") == "doing") "In progress" else "", t.s("est").let { if (it.isEmpty()) "" else "${it}h" }).filter { it.isNotEmpty() }.joinToString(" · ")
            if (sub.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { if (co.isNotEmpty()) Dot(C.co(co)); Hint(sub) }
            if (!done && (t.s("priority") == "high" || due.isNotEmpty())) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp)) { if (t.s("priority") == "high") Chip("High", C.red); if (due.isNotEmpty()) Chip(fmtDate(due) + if (t.s("at").isNotEmpty()) " " + fmtClock(t.s("at")) else "", if (due < today()) C.red else if (due == today()) C.orange else C.muted) } }
        if (day && !done) { val inn = t.s("myDay") == today(); IconBtn(Icons.Outlined.WbSunny, if (inn) "Remove from My Day" else "Add to My Day", if (inn) C.orange else C.muted.copy(alpha = .5f)) { setField(t, "myDay", if (inn) "" else today()); Nav.say(if (inn) "Removed from My Day" else "Added to My Day") } } } } }

/** Claude's Markdown: headings, lists, bold, code, tables (as rows). */
@Composable fun Markdown(src: String) { val parts = remember(src) { src.split("```") }; Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { parts.forEachIndexed { i, p -> if (i % 2 == 1) { val c = LocalContext.current; val code = p.substringAfter("\n", p).trimEnd(); Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.soft).padding(10.dp)) { Text("Copy", Modifier.align(Alignment.End).clickable { copy(c, code) }.padding(4.dp), C.accent, 12.sp); Text(code, Modifier.horizontalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, fontSize = 13.sp) } }
    else p.trim('\n').lines().forEach { l -> if (l.isBlank()) return@forEach; val h = Regex("^(#{1,6})\\s+(.*)").find(l); val li = Regex("^(\\s*)([-*•]|\\d+[.)])\\s+(.*)").find(l)
        when { h != null -> Text(inline(h.groupValues[2]), fontWeight = FontWeight.Bold, fontSize = 17.sp); li != null -> Row(Modifier.padding(start = (li.groupValues[1].length * 6).dp)) { Text(if (li.groupValues[2][0].isDigit()) li.groupValues[2] + " " else "•  ", fontSize = 15.sp); Text(inline(li.groupValues[3]), fontSize = 15.sp, lineHeight = 22.sp) }
            Regex("^\\|?[\\s:|-]+\\|[\\s:|-]*$").matches(l) || Regex("^-{3,}$").matches(l.trim()) -> HorizontalDivider(color = C.line); l.trim().startsWith("|") -> Text(inline(l.trim().trim('|').split("|").joinToString("   ·   ") { it.trim() }), fontSize = 14.sp); else -> Text(inline(l.removePrefix("> ")), fontSize = 15.sp, lineHeight = 22.sp) } } } } }
private fun inline(s: String) = buildAnnotatedString { var i = 0; Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|(?<![*\\w])\\*([^*]+)\\*(?!\\w)").findAll(s).forEach { m -> append(s.substring(i, m.range.first)); i = m.range.last + 1; val g = m.groupValues
    when { g[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[1]) }; g[2].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = C.soft)) { append(g[2]) }; g[3].isNotEmpty() -> { pushLink(androidx.compose.ui.text.LinkAnnotation.Url(g[4], androidx.compose.ui.text.TextLinkStyles(SpanStyle(C.accent)))); append(g[3]); pop() }; else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[5]) } } }; append(s.substring(i)) }
