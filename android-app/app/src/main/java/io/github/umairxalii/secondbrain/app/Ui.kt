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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject

/** Time-of-day atmospheric gradients and top-right ambient light tokens matching the web dashboard. */
data class TodPalette(val heroStops: List<Color>, val lightBloom: Color, val ambientA: Color, val accent: Color)
object Tod {
    fun of(hour: Int = nowDT().hour): TodPalette = when (hour) {
        in 5..11 -> TodPalette(
            listOf(Color(0xFF2A1222), Color(0xFF5B241D), Color(0xFF8C3D1E)),
            Color(0x66FBBF24), Color(0x22F59E0B), Color(0xFFD97706)
        )
        in 12..17 -> TodPalette(
            listOf(Color(0xFF091E36), Color(0xFF0F3B62), Color(0xFF135B73)),
            Color(0x5E38BDF8), Color(0x200EA5E9), Color(0xFF0284C7)
        )
        else -> TodPalette(
            listOf(Color(0xFF080C1D), Color(0xFF141D3F), Color(0xFF1E1B4B)),
            Color(0x5E818CF8), Color(0x226366F1), Color(0xFF6366F1)
        )
    }
}

/** Reusable design tokens: WCAG AA solid surfaces, type scale (24 page / 18 section / 16 text / 13 details; nothing smaller), 8pt grid, hero glass. */
object C {
    private var prefs: android.content.SharedPreferences? = null
    var mode by mutableStateOf(""); private set // "" = auto, "light", "dark"
    var dark by mutableStateOf(false)
    fun init(c: android.content.Context) { prefs = c.applicationContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE); mode = prefs?.getString("theme", "") ?: ""; Look.init(prefs!!) }
    fun saveTheme(m: String) { mode = m; prefs?.edit()?.putString("theme", m)?.apply() }
    // Surfaces and the main colour follow the Appearance choices (Look.kt)
    private val sf get() = Look.surf(Look["bg"], dark)
    val bg get() = sf.bg
    val card get() = sf.card
    val soft get() = sf.soft
    val elevated get() = sf.elevated
    val text get() = if (dark) Color(0xFFF1F5F9) else Color(0xFF0F172A)
    val muted get() = if (dark) Color(0xFF94A3B8) else Color(0xFF475569)
    val line get() = sf.line
    val lineStrong get() = sf.lineStrong
    val accent get() = Look.accent(Look["color"], dark)
    /** Main buttons, and anything else with white text on the main colour: deep enough in both themes for the white to stay readable. */
    val cta get() = Look.cta(Look["color"], dark)
    /** Text on a filled status colour: white on the deep light-theme colours, near-black on the pale dark-theme ones. */
    val onFill get() = if (dark) Color(0xFF0B0F17) else Color.White
    /** Outline of an empty tick box: at least 3:1 against the card. */
    val tickLine get() = if (dark) Color(0xFF6B7A90) else Color(0xFF7B8AA0)
    val red get() = if (dark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
    /** Paper and Sage are a little darker than the standard light page, so orange and green text is a little deeper there. */
    private val tinted get() = Look["bg"] == "paper" || Look["bg"] == "sage"
    val orange get() = if (dark) Color(0xFFFCD34D) else if (tinted) Color(0xFFA54A06) else Color(0xFFB45309)
    val green get() = if (dark) Color(0xFF4ADE80) else if (tinted) Color(0xFF127237) else Color(0xFF15803D)
    val purple = Color(0xFF8E5CC8)
    // Layered glass tokens — used ONLY over the Home full-bleed hero
    private val plainHero get() = Look["hero"] == "plain"
    val glassBg get() = if (plainHero) bg else Color(0x780A0E1A)
    val glassBorder get() = if (plainHero) line else Color(0x3BFFFFFF)
    val heroInk get() = if (plainHero) text else Color.White
    val heroInkSoft get() = if (plainHero) text else Color(0xE6F8FAFC)
    val heroInkMuted get() = if (plainHero) muted else Color(0xD6E2E8F0)
    val heroAlert get() = if (plainHero) red else Color(0xFFFECACA)
    fun co(id: String) = when (Store.get(id)?.s("color")) { "blue" -> Color(0xFF3B82F6); "purple" -> purple; "red" -> Color(0xFFEF4444); "orange" -> Color(0xFFF59E0B); "green" -> Color(0xFF22C55E); "teal" -> Color(0xFF14B8A6); "pink" -> Color(0xFFEC4899); "yellow" -> Color(0xFFEAB308); else -> Color(0xFF858D9C) }
    fun hex(s: String) = runCatching { Color(android.graphics.Color.parseColor(s)) }.getOrDefault(accent)
}
@Composable fun AppTheme(content: @Composable () -> Unit) {
    val sysDark = isSystemInDarkTheme()
    val d = when (C.mode) { "dark" -> true; "light" -> false; else -> sysDark }
    SideEffect { C.dark = d }; if (C.dark != d) C.dark = d
    val s = (if (d) darkColorScheme() else lightColorScheme()).copy(primary = C.accent, onPrimary = C.onFill, inversePrimary = if (Look["color"] != "blue") Look.accent(Look["color"], !d) else if (d) Color(0xFF1D4ED8) else Color(0xFF93C5FD), inverseSurface = if (d) C.text else Color(0xFF1E293B), inverseOnSurface = if (d) C.card else Color.White, background = C.bg, onBackground = C.text, surface = C.card, onSurface = C.text, onSurfaceVariant = C.muted, surfaceContainer = C.card, surfaceContainerHigh = C.elevated, surfaceContainerLow = C.card, surfaceContainerHighest = C.soft, outline = C.line, outlineVariant = C.line, secondaryContainer = C.soft, onSecondaryContainer = C.text)
    val f = Look.family(); MaterialTheme(s, typography = remember(f) { Look.type(f) }) { CompositionLocalProvider(LocalContentColor provides C.text, content = content) } }

@Composable fun Page(title: String, sub: String = "", state: LazyListState = rememberLazyListState(), actions: @Composable RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) { Store.rev
    Box(Modifier.fillMaxSize().pageBg(0f, 960f)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (Nav.route !in Nav.tabs) IconBtn(Icons.AutoMirrored.Outlined.ArrowBack, "Back") { Nav.back() } else Spacer(Modifier.width(8.dp))
                Text(title, Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis); actions()
            }
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { Store.rev; if (sub.isNotEmpty()) item { Hint(sub) }; content() }
        }
    }
}
fun LazyListScope.one(key: Any? = null, c: @Composable LazyItemScope.() -> Unit) = item(key, content = c)
fun LazyListScope.head(t: String, n: Int? = null) = item { SecTitle(t, n) }
@Composable fun SecTitle(t: String, n: Int? = null) = Text(buildAnnotatedString { append(t); if (n != null) withStyle(SpanStyle(C.muted, fontWeight = FontWeight.Normal, fontSize = 13.sp)) { append("  $n") } }, Modifier.padding(top = 8.dp, start = 4.dp), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, style = tnum())
fun LazyListScope.rows(l: List<JSONObject>, empty: String, row: @Composable (JSONObject) -> Unit) { if (l.isEmpty()) item { Empty(empty) } else items(l.size, { l[it].id.ifEmpty { it } }) { row(l[it]) } }
@Composable fun CardBox(m: Modifier = Modifier, onClick: (() -> Unit)? = null, pad: Int = 16, c: @Composable ColumnScope.() -> Unit) = Column(m.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.card).border(1.dp, C.line, RoundedCornerShape(16.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(pad.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = c)
/** Slim page header: one short row with the page's main number, what it counts, and the details in grey. Long or enlarged text wraps to a second line instead of being cut. */
@OptIn(ExperimentalLayoutApi::class) @Composable fun FocalHeader(num: String, label: String, meta: String = "", act: (@Composable () -> Unit)? = null) = Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    FlowRow(Modifier.fillMaxWidth().testTag("focal").semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
        Text(buildAnnotatedString { withStyle(SpanStyle(fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)) { append(num) }; append("  $label") }, Modifier.align(Alignment.CenterVertically), fontSize = 16.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, color = C.text, style = tnum())
        if (meta.isNotEmpty()) Hint(meta, Modifier.align(Alignment.CenterVertically))
    }
    act?.invoke()
}
/** Frosted layered glass panel — used ONLY over the Home full-bleed hero. */
@Composable fun GlassCard(m: Modifier = Modifier, alert: Boolean = false, onClick: (() -> Unit)? = null, c: @Composable ColumnScope.() -> Unit) = Column(m.clip(RoundedCornerShape(16.dp)).background(C.glassBg).border(1.dp, if (alert) Color(0x8CF87171) else C.glassBorder, RoundedCornerShape(16.dp)).let { if (onClick != null) it.clickable(onClick = onClick) else it }.heightIn(min = 56.dp).padding(12.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp), content = c)
@Composable fun Hint(t: String, m: Modifier = Modifier, color: Color = C.muted) = Text(t, m, color = color, fontSize = 13.sp, lineHeight = 18.sp, style = tnum())
@Composable fun Bold(t: String, m: Modifier = Modifier) = Text(t, m, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp)
@Composable fun Empty(t: String) = Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(C.soft).border(1.dp, C.line, RoundedCornerShape(8.dp)).padding(16.dp)) { Text(t, color = C.muted, fontSize = 16.sp, lineHeight = 24.sp) }
@Composable fun Err(t: String) { if (t.isNotEmpty()) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(C.red.copy(alpha = .12f)).border(1.dp, C.red.copy(alpha = .32f), RoundedCornerShape(8.dp)).padding(16.dp)) { Text(t, color = C.red, fontSize = 16.sp, lineHeight = 24.sp) } }
@Composable fun IconBtn(i: ImageVector, d: String, tint: Color = C.text, on: Boolean = true, f: () -> Unit) = IconButton(f, Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), enabled = on) { Icon(i, d, tint = tint) }
@Composable fun Btn(t: String, m: Modifier = Modifier, primary: Boolean = false, on: Boolean = true, danger: Boolean = false, f: () -> Unit) = Button(f, m.heightIn(min = 48.dp), on, RoundedCornerShape(10.dp), ButtonDefaults.buttonColors(if (primary) C.cta else C.soft, if (primary) Color.White else if (danger) C.red else C.text), border = if (primary) null else BorderStroke(1.dp, C.line), contentPadding = PaddingValues(if (primary) 20.dp else 16.dp, 8.dp)) { Text(t, fontSize = 16.sp, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
@OptIn(ExperimentalLayoutApi::class) @Composable fun Wrap(m: Modifier = Modifier, c: @Composable FlowRowScope.() -> Unit) = FlowRow(m, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), content = c)
@Composable fun Chip(t: String, color: Color = C.muted) { if (t.isNotEmpty()) Text(t, Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = .14f)).padding(8.dp, 4.dp), color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tnum()) }
@Composable fun Choice(t: String, on: Boolean, f: () -> Unit) = Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(if (on) C.accent.copy(alpha = .14f) else C.card).border(1.dp, if (on) C.accent else C.line, RoundedCornerShape(8.dp)).clickable(onClick = f).padding(16.dp, 8.dp), contentAlignment = Alignment.Center) { Text(t, color = if (on) C.text else C.muted, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2) }
@Composable fun Choices(l: List<Pair<String, String>>, v: String, f: (String) -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { l.forEach { (k, t) -> Choice(t, k == v) { f(k) } } }
@Composable fun Tick(on: Boolean, label: String, color: Color = C.cta, f: () -> Unit) = Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = f).semantics { contentDescription = label }, Alignment.Center) { Box(Modifier.size(24.dp).clip(RoundedCornerShape(8.dp)).background(if (on) color else Color.Transparent).border(1.5.dp, if (on) color else C.tickLine, RoundedCornerShape(8.dp)), Alignment.Center) { if (on) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), if (color == C.cta) Color.White else C.onFill) } }
@Composable fun Dot(c: Color) = Box(Modifier.size(8.dp).clip(CircleShape).background(c))
@Composable fun Bar(v: Float, c: Color = C.accent) = Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(C.soft)) { Box(Modifier.fillMaxWidth(v.coerceIn(0f, 1f)).fillMaxHeight().background(c)) }
@Composable fun Line(title: String, sub: String = "", color: Color? = null, icon: ImageVector? = null, end: @Composable RowScope.() -> Unit = {}, f: (() -> Unit)? = null) = CardBox(onClick = f, pad = 16) { Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { if (color != null) Dot(color); if (icon != null) Icon(icon, null, tint = C.muted); Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title.ifEmpty { "Untitled" }, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis); if (sub.isNotEmpty()) Hint(sub) }; end() } }
@Composable fun Switchy(t: String, sub: String = "", on: Boolean, f: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(t, fontSize = 16.sp); if (sub.isNotEmpty()) Hint(sub) }; Switch(on, f) }

@Composable fun Input(v: String, set: (String) -> Unit, label: String, m: Modifier = Modifier.fillMaxWidth(), lines: Int = 1, number: Boolean = false, secret: Boolean = false, done: (() -> Unit)? = null, focus: (Boolean) -> Unit = {}) = OutlinedTextField(v, set, m.onFocusChanged { focus(it.isFocused) }, label = { Text(label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }, textStyle = TextStyle(fontSize = 16.sp, color = C.text, fontFamily = Look.family()), singleLine = lines == 1, minLines = lines, shape = RoundedCornerShape(8.dp),
    visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions = KeyboardOptions(capitalization = if (secret) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, autoCorrectEnabled = !secret, keyboardType = if (number) KeyboardType.Decimal else if (secret) KeyboardType.Password else KeyboardType.Text, imeAction = if (done != null) ImeAction.Done else ImeAction.Default), keyboardActions = KeyboardActions(onDone = { done?.invoke() }),
    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = C.card, unfocusedContainerColor = C.card, unfocusedBorderColor = C.line, focusedBorderColor = C.lineStrong))
/** A field that saves by itself shortly after typing stops, and when you leave it. */
@Composable fun Saved(id: String, v: String, label: String, m: Modifier = Modifier.fillMaxWidth(), lines: Int = 1, number: Boolean = false, save: (String) -> Unit) { var t by remember(id) { mutableStateOf(v) }; var edited by remember(id) { mutableStateOf(false) }; var foc by remember(id) { mutableStateOf(false) }; val s by rememberUpdatedState(save)
    LaunchedEffect(v) { if (!foc && !edited) t = v }; LaunchedEffect(t) { if (edited) { delay(600); s(t); edited = false } }
    DisposableEffect(id) { onDispose { if (edited) s(t) } }; Input(t, { t = it; edited = true }, label, m, lines, number, focus = { foc = it }) }
@Composable fun AddBox(label: String, button: String = "Add", busy: Boolean = false, f: (String) -> Unit) { var t by rememberState(""); fun go() { if (t.isNotBlank() && !busy) { f(t.trim()); t = "" } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Input(t, { t = it }, label, Modifier.weight(1f), done = ::go); Btn(button, Modifier.padding(top = 8.dp), true, t.isNotBlank() && !busy, f = ::go) } }
@Composable fun rememberState(v: String) = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(v) }
@Composable fun Pick(label: String, v: String, l: List<Pair<String, String>>, m: Modifier = Modifier, f: (String) -> Unit) { var o by remember { mutableStateOf(false) }; Box(m) { Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(C.soft).border(1.dp, C.line, RoundedCornerShape(8.dp)).clickable { o = true }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Hint(label); Text(l.find { it.first == v }?.second ?: v.ifEmpty { "None" }, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }; Icon(Icons.Outlined.ExpandMore, null, tint = C.muted) }
    DropdownMenu(o, { o = false }) { l.forEach { (k, t) -> DropdownMenuItem({ Text(t, fontSize = 16.sp, fontWeight = if (k == v) FontWeight.SemiBold else FontWeight.Normal) }, { o = false; f(k) }) } } } }
@Composable private fun Tap(label: String, t: String, m: Modifier, clear: (() -> Unit)?, f: () -> Unit) = Row(m.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(C.soft).border(1.dp, C.line, RoundedCornerShape(8.dp)).clickable(onClick = f).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Hint(label); Text(t.ifEmpty { "Not set" }, fontSize = 16.sp, maxLines = 1) }; if (clear != null && t.isNotEmpty()) Icon(Icons.Outlined.Close, "Clear $label", Modifier.size(32.dp).clickable(onClick = clear).padding(4.dp), C.muted) }
@Composable fun DateBox(label: String, v: String, m: Modifier = Modifier.fillMaxWidth(), clear: Boolean = true, f: (String) -> Unit) { val c = LocalContext.current; Tap(label, fmtDate(v), m, if (clear) ({ f("") }) else null) { val d = day(v) ?: day(today())!!; DatePickerDialog(c, { _, y, mo, da -> f("$y-${pad(mo + 1)}-${pad(da)}") }, d.year, d.monthValue - 1, d.dayOfMonth).show() } }
@Composable fun TimeBox(label: String, v: String, m: Modifier = Modifier.fillMaxWidth(), clear: Boolean = true, f: (String) -> Unit) { val c = LocalContext.current; Tap(label, fmtClock(v), m, if (clear) ({ f("") }) else null) { val t = toMin(v) ?: (nowMin() / 60 * 60); TimePickerDialog(c, { _, h, mi -> f(pad(h) + ":" + pad(mi)) }, t / 60, t % 60, false).show() } }
@Composable fun DayNav(d: String, set: (String) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { IconBtn(Icons.Outlined.ChevronLeft, "Previous day") { set(addDays(d, -1)) }; DateBox("Day", d, Modifier.weight(1f), false) { set(it) }; if (d != today()) Btn("Today") { set(today()) }; IconBtn(Icons.Outlined.ChevronRight, "Next day") { set(addDays(d, 1)) } }
@Composable fun Delete(t: String = "Delete", f: () -> Unit) { var sure by remember { mutableStateOf(false) }; LaunchedEffect(sure) { if (sure) { delay(4000); sure = false } }; Btn(if (sure) "Tap again to delete" else t, danger = true) { if (sure) f() else sure = true } }
@OptIn(ExperimentalMaterial3Api::class) @Composable fun Sheet(close: () -> Unit, c: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = C.card) { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 32.dp), Arrangement.spacedBy(16.dp), content = c) }
@Composable fun Spin(t: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = C.text); Hint(t) }
fun coChoices(none: String = "None") = listOf("" to none) + companies().map { it.id to it.title.ifEmpty { "Untitled" } }
fun projChoices(co: String) = listOf("" to "None") + live("project").filter { (co.isEmpty() || it.s("area") == co) && it.s("status") != "done" }.map { it.id to it.title.ifEmpty { "Untitled" } }
fun copy(c: android.content.Context, t: String) { c.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Second Brain", t)); Nav.say("Copied") }
fun mail(c: android.content.Context, to: String, sub: String, body: String) { runCatching { c.startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + android.net.Uri.encode(to) + "?subject=" + android.net.Uri.encode(sub) + "&body=" + android.net.Uri.encode(body)))) }.onFailure { Nav.say("No email app found") } }

/** Takes only [h] of the row's height but keeps its full tap area. */
private fun Modifier.slim(h: Dp) = layout { m, c -> val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity)); val hh = h.roundToPx(); layout(p.width, hh) { p.place(0, (hh - p.height) / 2) } }
/** The to-do row used everywhere: tick and name on the first line, details and button on the second. Put the most important detail first: a long line is cut at its end. */
@Composable fun TickRow(title: String, done: Boolean, details: List<Pair<String, Color>>, dot: Color? = null, tick: () -> Unit, end: (@Composable () -> Unit)? = null, open: () -> Unit) { val d = details.filter { it.first.isNotBlank() }; val tight = LocalConfiguration.current.screenWidthDp < 370 || LocalDensity.current.fontScale > 1.15f // small phone or large text: wrap rather than cut
    CardBox(Modifier.testTag("tickrow"), open, 0) { Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) { Tick(done, if (done) "Mark not done" else "Mark done", f = tick)
        Column(Modifier.weight(1f).padding(top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row { Text(title.ifEmpty { "Untitled" }, Modifier.weight(1f).padding(end = 8.dp), fontSize = 16.sp, lineHeight = 24.sp, color = if (done) C.muted else C.text, textDecoration = if (done) TextDecoration.LineThrough else null, maxLines = 2, overflow = TextOverflow.Ellipsis); if (d.isEmpty() && end != null) Box(Modifier.slim(24.dp)) { end() } }
            if (d.isNotEmpty()) Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (dot != null) Dot(dot)
                Text(buildAnnotatedString { d.forEachIndexed { i, (s, c) -> if (i > 0) append(" · "); withStyle(SpanStyle(c, fontWeight = if (c == C.muted) FontWeight.Normal else FontWeight.Medium)) { append(if (tight) s.replace(' ', '\u00a0') else s) } } }, Modifier.weight(1f).padding(end = 8.dp), C.muted, 13.sp, lineHeight = 18.sp, maxLines = if (tight) 2 else 1, overflow = TextOverflow.Ellipsis, style = tnum())
                if (end != null) Box(Modifier.slim(24.dp)) { end() } } } } } }
fun dueColor(d: String) = if (d < today()) C.red else if (d == today()) C.orange else C.muted
@Composable fun TaskLine(t: JSONObject, day: Boolean = true) { Store.rev; val done = t.s("status") == "done"; val due = t.s("due"); val co = coOf(t); val inn = t.s("myDay") == today()
    TickRow(t.title, done, listOf((if (done || due.isEmpty()) "" else (fmtDate(due) + " " + fmtClock(t.s("at"))).trim()) to dueColor(due), (if (!done && t.s("priority") == "high") "High" else "") to C.red, (if (t.s("status") == "doing") "In progress" else "") to C.accent, t.s("est").let { if (it.isEmpty()) "" else "$it h" } to C.muted, nameOf(co) to C.muted, nameOf(t.s("project")) to C.muted), if (co.isEmpty()) null else C.co(co),
        tick = { val snap = JSONObject(t.toString()); toggleTask(t); if (!done) Nav.say("Done", "Undo") { Store.restore(snap) } },
        end = if (day && !done) ({ IconBtn(Icons.Outlined.WbSunny, if (inn) "Remove from My Day" else "Add to My Day", if (inn) C.orange else C.muted) { setField(t, "myDay", if (inn) "" else today()); Nav.say(if (inn) "Removed from My Day" else "Added to My Day") } }) else null) { Nav.go("item:" + t.id) } }

/** Claude's Markdown: headings, lists, bold, code, tables (as rows). */
@Composable fun Markdown(src: String) { val parts = remember(src) { src.split("```") }; Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { parts.forEachIndexed { i, p -> if (i % 2 == 1) { val c = LocalContext.current; val code = p.substringAfter("\n", p).trimEnd(); Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.soft).padding(10.dp)) { Text("Copy", Modifier.align(Alignment.End).clickable { copy(c, code) }.padding(4.dp), C.accent, 13.sp); Text(code, Modifier.horizontalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, fontSize = 13.sp) } }
    else p.trim('\n').lines().forEach { l -> if (l.isBlank()) return@forEach; val h = Regex("^(#{1,6})\\s+(.*)").find(l); val li = Regex("^(\\s*)([-*•]|\\d+[.)])\\s+(.*)").find(l)
        when { h != null -> Text(inline(h.groupValues[2]), fontWeight = FontWeight.Bold, fontSize = 17.sp); li != null -> Row(Modifier.padding(start = (li.groupValues[1].length * 6).dp)) { Text(if (li.groupValues[2][0].isDigit()) li.groupValues[2] + " " else "•  ", fontSize = 15.sp); Text(inline(li.groupValues[3]), fontSize = 15.sp, lineHeight = 22.sp) }
            Regex("^\\|?[\\s:|-]+\\|[\\s:|-]*$").matches(l) || Regex("^-{3,}$").matches(l.trim()) -> HorizontalDivider(color = C.line); l.trim().startsWith("|") -> Text(inline(l.trim().trim('|').split("|").joinToString("   ·   ") { it.trim() }), fontSize = 14.sp); else -> Text(inline(l.removePrefix("> ")), fontSize = 15.sp, lineHeight = 22.sp) } } } } }
private fun inline(s: String) = buildAnnotatedString { var i = 0; Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|(?<![*\\w])\\*([^*]+)\\*(?!\\w)").findAll(s).forEach { m -> append(s.substring(i, m.range.first)); i = m.range.last + 1; val g = m.groupValues
    when { g[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[1]) }; g[2].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = C.soft)) { append(g[2]) }; g[3].isNotEmpty() -> { pushLink(androidx.compose.ui.text.LinkAnnotation.Url(g[4], androidx.compose.ui.text.TextLinkStyles(SpanStyle(C.accent)))); append(g[3]); pop() }; else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[5]) } } }; append(s.substring(i)) }
