package io.github.umairxalii.secondbrain.app
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.*
import org.junit.Assert.*
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Press and hold a reminder in the calendar, then drop it on another day. */
class MoveTest : LookBase() {
    private fun todo(at: String = "15:00", rep: String = "", from: String = "") = Store.create("kind" to "todo", "title" to "Team interview", "list" to "home", "due" to today(), "at" to at, "rep" to rep, "repFrom" to from, "dom" to 0, "status" to "todo").id
    private fun start(id: String) { r.setContent { SecondBrain() }; open("calendar"); r.onAllNodes(hasScrollToNodeAction())[0].performScrollToNode(hasTestTag("hold-$id")); r.waitForIdle() }
    private fun hold(id: String) { r.onNodeWithTag("hold-$id").performTouchInput { down(Offset(width * .6f, height * .4f)); advanceEventTime(900); moveBy(Offset(0f, 2f)) }; r.waitForIdle() }
    private fun to(id: String, day: String) { val c = r.onNodeWithTag("move-$day", true).fetchSemanticsNode().boundsInRoot.center; val o = r.onNodeWithTag("hold-$id").fetchSemanticsNode().positionInRoot; r.onNodeWithTag("hold-$id").performTouchInput { moveTo(c - o - Offset(0f, 40f)); moveTo(c - o) }; r.waitForIdle() }
    private fun drop(id: String) { r.onNodeWithTag("hold-$id").performTouchInput { up() }; r.waitForIdle() }

    @Test fun movesADayKeepsTheTimeAndUndoes() { val id = todo(); start(id); hold(id); assertEquals(id, Move.id); r.onNodeWithTag("move-to").assertTextEquals("Drop on a new day"); val d = addDays(today(), 1); to(id, d); r.onNodeWithTag("move-to").assertTextEquals(shortDate(d) + ", 3pm"); r.onRoot().captureRoboImage("build/shots/move-light.png"); drop(id)
        assertEquals(d, Store.get(id)!!.s("due")); assertEquals("15:00", Store.get(id)!!.s("at")); assertEquals("", Move.id); assertEquals("calendar", Nav.route); r.waitUntil(3000) { r.onAllNodesWithText("Moved to " + shortDate(d), true).fetchSemanticsNodes().isNotEmpty() }
        r.onNodeWithText("Undo").performClick(); r.waitForIdle(); assertEquals(today(), Store.get(id)!!.s("due")) }
    @Test fun droppingElsewhereOrHoldingStillChangesNothing() { val id = todo(); start(id); hold(id); drop(id); assertEquals(today(), Store.get(id)!!.s("due")); assertEquals("holding still does not open it either", "calendar", Nav.route)
        hold(id); r.onNodeWithTag("hold-$id").performTouchInput { moveBy(Offset(0f, 90f)) }; drop(id); assertEquals(today(), Store.get(id)!!.s("due")); assertEquals("", Move.id); r.onNodeWithTag("hold-$id").performClick(); r.waitForIdle(); assertEquals("a tap still opens it", "personal", Nav.route) }
    @Test fun monthlyRepeatFollowsTheNewDay() { val id = todo(rep = "m1"); start(id); hold(id); val d = addDays(weekStart(today()), 9); to(id, d); drop(id); assertEquals(d, Store.get(id)!!.s("due")); assertEquals(d.takeLast(2).toInt(), Store.get(id)!!.n("dom").toInt()); r.waitUntil(3000) { r.onAllNodesWithText("repeats from there", true).fetchSemanticsNodes().isNotEmpty() } }
    @Test @Config(qualifiers = "w340dp-h740dp-xhdpi") fun darkSmallPhone() { RuntimeEnvironment.setQualifiers("+night"); val id = todo(at = ""); start(id); hold(id); to(id, addDays(today(), 2)); r.onRoot().captureRoboImage("build/shots/move-dark.png"); drop(id); assertEquals(addDays(today(), 2), Store.get(id)!!.s("due")) }
}
