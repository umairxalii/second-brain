package io.github.umairxalii.secondbrain.app
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.*
import org.junit.Assert.*
import org.robolectric.annotation.Config

/** The 1.8 look: slim headers, two-line to-do rows, readable colours. */
class LookTest : ScreenBase() {
    @After fun clearSnack() { Nav.snack.currentSnackbarData?.dismiss() } // the message bar is shared, so it would show up in the next pictures
    private fun open(route: String) { r.runOnIdle { Nav.go(route) }; r.waitForIdle() }
    private fun top(m: SemanticsMatcher) = r.onAllNodes(m)[0].getUnclippedBoundsInRoot().top
    private val row = hasTestTag("tickrow")

    @Test fun headersAreOneShortRow() { r.setContent { SecondBrain() }
        listOf("myday", "tasks", "inbox", "projects", "companies", "notes", "resources", "archive", "habits", "gym", "food").forEach { x -> open(x); val h = r.onNodeWithTag("focal").getUnclippedBoundsInRoot().height; assertTrue("$x header is $h tall", h <= 52.dp) } }
    @Test fun tasksShowWithoutScrolling() { r.setContent { SecondBrain() }
        listOf("home" to 570.dp, "myday" to 380.dp, "tasks" to 380.dp).forEach { (x, max) -> open(x); val y = top(row); assertTrue("$x: first task starts at $y", y <= max) } }
    @Test fun taskRowIsTwoLines() { r.setContent { SecondBrain() }; open("myday")
        val full = r.onNode(row and hasAnyDescendant(hasText("Fix canonicals on the location pages")), true).getUnclippedBoundsInRoot(); assertTrue("row is ${full.height}", full.height <= 76.dp)
        r.onNode(hasText("Today", true) and hasText("High", true) and hasText("In progress", true) and hasText("1.5 h", true), true).assertExists() }
    @Test fun tickAndMyDayStillWork() { r.setContent { SecondBrain() }; open("myday"); val sun = r.onAllNodesWithContentDescription("Remove from My Day"); val tick = r.onAllNodesWithContentDescription("Mark done")
        sun[0].assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp); tick[0].assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        sun[0].performClick(); r.waitForIdle(); assertEquals("", Store.get("k1")!!.s("myDay")); assertEquals("a tap on the sun must not open the task", "myday", Nav.route)
        tick[0].performClick(); r.waitForIdle(); assertEquals("done", Store.get("k1")!!.s("status")); assertEquals("myday", Nav.route) }
    @Test fun edgeOfMyDayButtonCounts() { r.setContent { SecondBrain() }; open("myday") // its tap area reaches past the second line
        r.onAllNodesWithContentDescription("Remove from My Day")[0].performTouchInput { click(topCenter.copy(y = 6f)) }; r.waitForIdle(); assertEquals("myday", Nav.route); assertEquals("", Store.get("k1")!!.s("myDay")) }
    @Test fun personalAndStudyRows() { r.setContent { SecondBrain() }; open("personal"); val t = live("todo").first { it.title == "Call mama" }; r.onNodeWithText("Call mama").assertExists(); r.onNode(hasContentDescription("Mark done") and hasAnyAncestor(row and hasAnyDescendant(hasText("Call mama"))), true).performClick(); r.waitForIdle(); assertEquals("done", Store.get(t.id)!!.s("status")); open("study"); r.onNodeWithText("1 day left", true, useUnmergedTree = true).assertExists() }
    @Test fun openMyDayFromHome() { r.setContent { SecondBrain() }; r.onNodeWithText("Open My Day").performClick(); r.waitForIdle(); assertEquals("myday", Nav.route) }
    @Test @Config(qualifiers = "w340dp-h740dp-xhdpi") fun smallPhone() { r.setContent { SecondBrain() }; listOf("home", "myday", "tasks", "habits", "personal", "study", "food").forEach { open(it); r.onRoot().captureRoboImage("build/shots/small-$it.png") } }
    @Test fun largeText() { r.setContent { val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(d.density, 1.5f)) { SecondBrain() } }; listOf("home", "myday", "tasks", "habits").forEach { open(it); r.onRoot().captureRoboImage("build/shots/large-$it.png") } }
    @Test fun darkRest() = shots(true, listOf("myday", "tasks", "study", "food", "inbox"))

    private fun ratio(a: Color, b: Color): Double { val x = a.compositeOver(b).luminance(); val y = b.luminance(); return (maxOf(x, y) + .05) / (minOf(x, y) + .05) }
    @Test fun coloursAreReadable() { listOf(false, true).forEach { d -> C.dark = d; val w = if (d) "dark" else "light"
        fun ok(n: String, a: Color, b: Color, min: Double = 4.5) = ratio(a, b).let { assertTrue("$w $n is only $it", it >= min) }
        listOf("page" to C.bg, "card" to C.card).forEach { (n, b) -> listOf("text" to C.text, "grey" to C.muted, "blue" to C.accent, "red" to C.red, "orange" to C.orange, "green" to C.green).forEach { (m, a) -> ok("$m on $n", a, b) } }
        ok("grey on soft", C.muted, C.soft); ok("main button", Color.White, C.cta); listOf("masjid" to C.green, "home" to C.accent, "qaza" to C.orange, "missed" to C.red).forEach { (n, b) -> ok("chosen $n", C.onFill, b) }
        ok("chosen filter", C.text, C.accent.copy(alpha = .14f).compositeOver(C.card)); ok("empty tick", C.tickLine, C.card, 3.0); ok("chosen filter outline", C.accent, C.card, 3.0) }; C.dark = false }
}
