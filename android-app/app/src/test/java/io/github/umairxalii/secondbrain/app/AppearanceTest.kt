package io.github.umairxalii.secondbrain.app
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.core.view.WindowCompat
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.*
import org.junit.Assert.*
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Appearance: fonts, colours, backgrounds and the Home banner. */
abstract class LookBase : ScreenBase() {
    @After fun back() { Nav.look = false; Look.replace(emptyMap()); C.saveTheme(""); C.dark = false; Nav.snack.currentSnackbarData?.dismiss() }
    /** For checks that need no screen. Without any screen nothing picks up changed settings, and the next test would wait for that forever. */
    fun noScreen() = r.setContent { }
    fun open(route: String) { r.runOnIdle { Nav.go(route) }; r.waitForIdle() }
    fun use(font: String = "device", color: String = "blue", bg: String = "day", hero: String = "sky") { Look["font"] = font; Look["color"] = color; Look["bg"] = bg; Look["hero"] = hero }
}
class AppearanceTest : LookBase() {
    private fun ratio(a: Color, b: Color): Double { val x = a.compositeOver(b).luminance(); val y = b.luminance(); return (maxOf(x, y) + .05) / (minOf(x, y) + .05) }
    @Test fun everyLookIsReadable() { noScreen(); val bad = mutableListOf<String>(); listOf(false, true).forEach { d -> C.dark = d; Look.bgs.forEach { (b, _) -> Look.colors.forEach { (c, _) -> use(color = c, bg = b, hero = "plain")
        fun ok(n: String, x: Color, y: Color, min: Double = 4.5) { val v = ratio(x, y); if (v < min) bad += "${if (d) "dark" else "light"} $b $c $n ${"%.2f".format(v)}" }
        listOf("page" to C.bg, "card" to C.card).forEach { (n, y) -> listOf("text" to C.text, "grey" to C.muted, "main colour" to C.accent, "red" to C.red, "orange" to C.orange, "green" to C.green).forEach { (m, x) -> ok("$m on $n", x, y) } }
        ok("grey on soft", C.muted, C.soft); ok("main button", Color.White, C.cta); ok("text on main colour", C.onFill, C.accent); ok("overdue on banner", C.heroAlert, C.glassBg); ok("chosen filter", C.text, C.accent.copy(alpha = .14f).compositeOver(C.card)); ok("empty tick", C.tickLine, C.card, 3.0); ok("chosen outline", C.accent, C.card, 3.0) } } }
        assertTrue(bad.distinct().joinToString("\n"), bad.isEmpty()) }
    @Test fun standardLookIsUnchanged() { noScreen(); listOf(false, true).forEach { d -> C.dark = d; assertEquals(if (d) Color(0xFF090B10) else Color(0xFFF6F7F9), C.bg); assertEquals(if (d) Color(0xFF12161F) else Color.White, C.card); assertEquals(if (d) Color(0xFF60A5FA) else Color(0xFF2563EB), C.accent); assertEquals(Color(0xFF2563EB), C.cta); assertEquals(Color.White, C.heroInk) }; assertNull(Look.family()) }
    @Test fun pickKeepResetUndo() { r.setContent { SecondBrain() }; open("more"); r.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Appearance")); r.onNodeWithText("Appearance").performClick(); r.waitForIdle(); assertTrue(Nav.look); assertEquals("the sheet opens over the same page", "more", Nav.route)
        listOf("font-book", "color-teal", "bg-paper").forEach { r.onNodeWithTag("look-$it").performScrollTo().performClick(); r.waitForIdle(); r.onNodeWithTag("look-$it").assertIsSelected() }; r.onNodeWithTag("look-font-device").assertIsNotSelected(); r.onNodeWithTag("look-color-teal").assertHeightIsAtLeast(48.dp)
        assertEquals("book", Look["font"]); assertNotNull(Look.family()); assertEquals(Color(0xFF0F766E), C.cta); assertEquals(Color(0xFFF5F0E6), C.bg)
        r.runOnIdle { C.init(ctx) }; assertEquals("kept after a restart", mapOf("font" to "book", "color" to "teal", "bg" to "paper"), Look.all)
        r.onNodeWithText("Reset").performScrollTo().performClick(); r.waitForIdle(); assertTrue(Look.all.isEmpty()); r.runOnIdle { C.init(ctx) }; assertTrue(Look.all.isEmpty())
        r.onNodeWithText("Undo").performClick(); r.waitForIdle(); assertEquals("paper", Look["bg"]); r.onNodeWithText("Done").performScrollTo().performClick(); r.waitForIdle(); assertFalse(Nav.look) }
    @Test fun openFromSettings() { r.setContent { SecondBrain() }; open("settings"); r.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Change fonts and colours")); r.onNodeWithText("Change fonts and colours").performClick(); r.waitForIdle(); assertTrue(Nav.look); assertEquals("settings", Nav.route) }
    @Test fun clockAndBatteryIconsFollowTheApp() { RuntimeEnvironment.setQualifiers("+night"); lateinit var w: android.view.Window; r.setContent { w = (LocalContext.current as android.app.Activity).window; SecondBrain() }; fun darkIcons() = WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightStatusBars
        r.waitForIdle(); assertFalse(darkIcons()); r.runOnIdle { C.saveTheme("light") }; r.waitForIdle(); assertTrue("phone dark, app light: the icons must be dark", darkIcons()); r.runOnIdle { C.saveTheme("dark") }; r.waitForIdle(); assertFalse(darkIcons()) }
    @Test fun unknownChoiceFallsBack() { noScreen(); ctx.getSharedPreferences("ui", 0).edit().putString("look-font", "comic").putString("look-bg", "").commit(); C.init(ctx); assertEquals("device", Look["font"]); assertEquals("day", Look["bg"]); assertNull(Look.family()) }
}
class AppearanceFontsTest : LookBase() {
    @Test fun everyFontFits() { r.setContent { SecondBrain() }; Look.fonts.forEach { (f, _) -> r.runOnIdle { use(font = f) }
        listOf("myday", "tasks", "habits", "food").forEach { x -> open(x); val h = r.onNodeWithTag("focal").getUnclippedBoundsInRoot().height; assertTrue("$f $x header is $h tall", h <= 52.dp) }
        open("myday"); val row = r.onNode(hasTestTag("tickrow") and hasAnyDescendant(hasText("Fix canonicals on the location pages")), true).getUnclippedBoundsInRoot(); assertTrue("$f row is ${row.height}", row.height <= 76.dp); r.onRoot().captureRoboImage("build/shots/look-font-$f.png") } }
}
class AppearanceShotsTest : LookBase() {
    private fun sheet(n: String) { r.runOnIdle { Nav.go("appearance") }; r.waitForIdle(); r.onAllNodes(isRoot())[1].captureRoboImage("build/shots/look-$n.png") }
    @Test fun light() { use("round", "teal", "sage", "plain"); r.setContent { SecondBrain() }; listOf("home", "tasks", "settings").forEach { open(it); r.onRoot().captureRoboImage("build/shots/look-light-$it.png") }; sheet("sheet-light") }
    @Test fun dark() { RuntimeEnvironment.setQualifiers("+night"); use("book", "copper", "paper", "plain"); r.setContent { SecondBrain() }; listOf("home", "tasks", "habits").forEach { open(it); r.onRoot().captureRoboImage("build/shots/look-dark-$it.png") }; sheet("sheet-dark") }
    @Test fun dots() { use("read", "plum", "dots"); r.setContent { SecondBrain() }; listOf("home", "study").forEach { open(it); r.onRoot().captureRoboImage("build/shots/look-dots-$it.png") } }
    @Test @Config(qualifiers = "w340dp-h740dp-xhdpi") fun smallPhone() { r.setContent { SecondBrain() }; sheet("sheet-small"); Look.colors.forEach { (k, n) -> val l = mutableListOf<TextLayoutResult>(); r.onNode(hasText(n) and hasAnyAncestor(hasTestTag("look-color-$k")), true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(l) }; assertFalse("$n is cut off", l[0].isLineEllipsized(0)) } }
}
