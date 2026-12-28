package io.github.umairxalii.secondbrain.app

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Appearance: font, main colour, background and Home banner. Same choices and colour values as the website's Appearance pop-up. Saved on this phone only, like light/dark. The first option of each group is the standard look. */
object Look {
    class Surf(bg: Long, card: Long, soft: Long, elevated: Long, line: Long, lineStrong: Long) { val bg = Color(bg); val card = Color(card); val soft = Color(soft); val elevated = Color(elevated); val line = Color(line); val lineStrong = Color(lineStrong) }
    val fonts = listOf("device" to "This phone", "std" to "Clean", "read" to "Easy to read", "round" to "Rounded", "crisp" to "Crisp", "book" to "Book")
    val colors = listOf("blue" to "Blue", "teal" to "Teal", "plum" to "Plum", "rose" to "Rose", "copper" to "Copper", "graphite" to "Graphite")
    val bgs = listOf("day" to "Time of day", "plain" to "Plain", "dots" to "Dot grid", "paper" to "Paper", "sage" to "Sage", "pure" to "Pure")
    val heroes = listOf("sky" to "Colour", "plain" to "Plain")
    private val groups = mapOf("font" to fonts, "color" to colors, "bg" to bgs, "hero" to heroes)

    private var prefs: SharedPreferences? = null
    private var picked by mutableStateOf(mapOf<String, String>())
    fun init(p: SharedPreferences) { prefs = p; picked = groups.keys.mapNotNull { k -> p.getString("look-$k", null)?.let { k to it } }.toMap() }
    /** The chosen option; anything unknown falls back to the standard one. */
    operator fun get(k: String): String = groups.getValue(k).let { g -> picked[k]?.takeIf { v -> g.any { it.first == v } } ?: g[0].first }
    operator fun set(k: String, v: String) = replace(if (v == groups.getValue(k)[0].first) picked - k else picked + (k to v))
    fun replace(m: Map<String, String>) { picked = m; prefs?.edit()?.apply { groups.keys.forEach { k -> m[k]?.let { putString("look-$k", it) } ?: remove("look-$k") } }?.apply() }
    val all get() = picked

    private val light = Surf(0xFFF6F7F9, 0xFFFFFFFF, 0xFFEEF1F5, 0xFFFFFFFF, 0xFFDBE0E8, 0xFFBCC6D4); private val dark = Surf(0xFF090B10, 0xFF12161F, 0xFF1A202C, 0xFF222A3A, 0xFF252D3D, 0xFF384359)
    private val paper = Surf(0xFFF5F0E6, 0xFFFFFDF8, 0xFFF0E9DB, 0xFFFFFFFF, 0xFFDFD5C1, 0xFFC2B498); private val paperDark = Surf(0xFF14110D, 0xFF1D1914, 0xFF28231B, 0xFF322B21, 0xFF393126, 0xFF564A39)
    private val sage = Surf(0xFFEDF3ED, 0xFFFCFEFC, 0xFFE4ECE4, 0xFFFFFFFF, 0xFFCEDBCF, 0xFFA7BBA9); private val sageDark = Surf(0xFF0B110D, 0xFF131B16, 0xFF1C2720, 0xFF243229, 0xFF2A3A30, 0xFF43594C)
    private val pure = Surf(0xFFFFFFFF, 0xFFFFFFFF, 0xFFF2F3F5, 0xFFFFFFFF, 0xFFCFD4DC, 0xFF9AA3B1); private val pureDark = Surf(0xFF000000, 0xFF0B0B0D, 0xFF17181B, 0xFF212327, 0xFF2E3138, 0xFF4A4F59)
    fun surf(k: String, d: Boolean) = when (k) { "paper" -> if (d) paperDark else paper; "sage" -> if (d) sageDark else sage; "pure" -> if (d) pureDark else pure; else -> if (d) dark else light }
    /** Links, chosen items and small marks. */
    fun accent(k: String, d: Boolean) = Color(when (k) { "teal" -> if (d) 0xFF2DBFAE else 0xFF0F766E; "plum" -> if (d) 0xFFD98BE0 else 0xFF8B2F8F; "rose" -> if (d) 0xFFF27BA5 else 0xFFB8255F; "copper" -> if (d) 0xFFEDA063 else 0xFF9A4A12; "graphite" -> if (d) 0xFFCBD5E1 else 0xFF334155; else -> if (d) 0xFF60A5FA else 0xFF2563EB })
    /** Main buttons: always carries white text. */
    fun cta(k: String, d: Boolean) = Color(when (k) { "teal" -> 0xFF0F766E; "plum" -> 0xFF8B2F8F; "rose" -> 0xFFB8255F; "copper" -> 0xFF9A4A12; "graphite" -> if (d) 0xFF52617A else 0xFF334155; else -> 0xFF2563EB })

    @OptIn(ExperimentalTextApi::class) private fun load(id: Int) = FontFamily(listOf(400, 500, 600, 700).map { Font(id, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })
    private val families by lazy { mapOf("std" to load(R.font.inter), "read" to load(R.font.atkinson), "round" to load(R.font.nunito), "crisp" to load(R.font.plex), "book" to load(R.font.source_serif)) }
    /** Null = the phone's own font. */
    fun family(k: String = this["font"]): FontFamily? = families[k]
    fun type(f: FontFamily?) = Typography().run { if (f == null) this else copy(displayLarge.copy(fontFamily = f), displayMedium.copy(fontFamily = f), displaySmall.copy(fontFamily = f), headlineLarge.copy(fontFamily = f), headlineMedium.copy(fontFamily = f), headlineSmall.copy(fontFamily = f), titleLarge.copy(fontFamily = f), titleMedium.copy(fontFamily = f), titleSmall.copy(fontFamily = f), bodyLarge.copy(fontFamily = f), bodyMedium.copy(fontFamily = f), bodySmall.copy(fontFamily = f), labelLarge.copy(fontFamily = f), labelMedium.copy(fontFamily = f), labelSmall.copy(fontFamily = f)) }
}
/** Numbers of equal width, in the chosen font. A plain TextStyle(...) would drop the font. */
fun tnum() = TextStyle(fontFeatureSettings = "tnum", fontFamily = Look.family())

private fun Modifier.dots(c: Color, gap: Float = 22f) = drawWithCache { val g = gap.dp.toPx(); val w = size.width; val h = size.height; val p = buildList { var y = g / 2; while (y < h) { var x = g / 2; while (x < w) { add(Offset(x, y)); x += g }; y += g } }; onDrawBehind { drawPoints(p, PointMode.Points, c, 2.dp.toPx(), StrokeCap.Round) } }
/** The page background: the chosen colour, with the time-of-day light or the dots on top. */
@Composable fun Modifier.pageBg(top: Float, radius: Float): Modifier = background(C.bg).then(when (Look["bg"]) { "day" -> Modifier.background(Brush.radialGradient(listOf(Tod.of().ambientA, Color.Transparent), center = Offset(920f, top), radius = radius)); "dots" -> Modifier.dots(C.lineStrong.copy(alpha = .6f)); else -> Modifier })
@Composable fun Modifier.heroBg(tod: TodPalette): Modifier = if (Look["hero"] == "plain") background(C.card).drawWithCache { val w = 1.dp.toPx(); val c = C.line; onDrawBehind { drawLine(c, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w) } }
    else background(Brush.linearGradient(tod.heroStops, start = Offset(0f, 0f), end = Offset(1100f, 900f))).background(Brush.radialGradient(listOf(tod.lightBloom, Color.Transparent), center = Offset(920f, 0f), radius = 820f)).background(Brush.verticalGradient(listOf(Color(0x3D070A14), Color(0x6B070A14), Color(0x9E070A14))))

@Composable private fun RowScope.Tile(k: String, v: String, name: String, font: FontFamily? = null, small: Boolean = false, pv: @Composable () -> Unit) { val on = Look[k] == v; val sh = RoundedCornerShape(12.dp)
    Column(Modifier.weight(1f).clip(sh).border(if (on) 2.dp else 0.dp, if (on) C.accent else Color.Transparent, sh).selectable(on, role = Role.RadioButton) { Look[k] = v }.testTag("look-$k-$v").heightIn(min = 48.dp).padding(if (small) 0.dp else 6.dp, 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { pv()
        Text(name, fontSize = if (small) 12.sp else 13.sp, lineHeight = 18.sp, letterSpacing = 0.sp, fontFamily = font, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
@Composable private fun Group(t: String, c: @Composable ColumnScope.() -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(t, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = C.muted); c() }
@Composable private fun Pills(l: List<Pair<String, String>>, v: String, f: (String) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { l.forEach { (k, t) -> Choice(t, k == v) { f(k) } } }
/** Short enough that the blurred app stays in view above it. */
@OptIn(ExperimentalLayoutApi::class) @Composable fun LookSheet(close: () -> Unit) = Sheet(close) { var was by remember { mutableStateOf<Map<String, String>?>(null) }; val pick = Look.all
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("Appearance", fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold); Hint("Saved on this phone only.") }
        if (pick.isNotEmpty()) TextButton({ was = pick; Look.replace(emptyMap()) }) { Text("Reset") } else was?.let { w -> TextButton({ Look.replace(w); was = null }) { Text("Undo") } }; Btn("Done", Modifier, true, f = close) }
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Arrangement.spacedBy(16.dp)) {
        Group("Mode") { Pills(listOf("" to "Auto", "light" to "Light", "dark" to "Dark"), C.mode) { C.saveTheme(it) } }
        Group("Banner on Home") { Pills(Look.heroes, Look["hero"]) { Look["hero"] = it } } }
    Group("Font") { Look.fonts.chunked(3).forEach { l -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { l.forEach { (k, n) -> val f = Look.family(k) ?: FontFamily.Default; Tile("font", k, n, f) { Box(Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(8.dp)).background(C.soft), Alignment.Center) { Text("Aa", fontSize = 20.sp, lineHeight = 24.sp, fontFamily = f, fontWeight = FontWeight.SemiBold) } } } } } }
    Group("Main colour") { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) { Look.colors.forEach { (k, n) -> Tile("color", k, n, small = true) { Box(Modifier.size(32.dp).clip(CircleShape).background(Look.cta(k, C.dark)), Alignment.Center) { if (Look["color"] == k) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), Color.White) } } } } }
    Group("Background") { Look.bgs.chunked(3).forEach { l -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { l.forEach { (k, n) -> val s = Look.surf(k, C.dark); val sh = RoundedCornerShape(8.dp); Tile("bg", k, n) {
        Box(Modifier.fillMaxWidth().height(32.dp).clip(sh).background(s.bg).then(when (k) { "day" -> Modifier.background(Brush.horizontalGradient(listOf(Color.Transparent, Tod.of().accent.copy(alpha = .35f)))); "dots" -> Modifier.dots(s.lineStrong, 10f); else -> Modifier }).border(1.dp, s.line, sh).padding(6.dp)) { Box(Modifier.fillMaxWidth(.7f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(s.card).border(1.dp, s.lineStrong, RoundedCornerShape(5.dp))) } } } } } } }
