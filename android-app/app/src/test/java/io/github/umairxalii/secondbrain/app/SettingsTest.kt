package io.github.umairxalii.secondbrain.app
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.*
import org.junit.Assert.*
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings opens over the page you are on, in five sections. */
abstract class SetBase : LookBase() {
    fun tab(k: String) { r.onNodeWithTag("set-$k").performClick(); r.waitForIdle(); r.onNodeWithTag("set-$k").assertIsSelected() }
    fun type(label: String, t: String) = r.onNode(hasSetTextAction() and hasText(label, true)).performTextInput(t)
    fun tap(t: String) { r.onNodeWithText(t).performScrollTo().performClick(); r.waitForIdle() }
    fun shown(t: String) = r.onAllNodesWithText(t, true).fetchSemanticsNodes().isNotEmpty()
    fun mem(vararg l: String) = l.forEach { Claude.remember(it, "all") }
}
class SettingsTest : SetBase() {
    @Test fun opensOverThePageOneSectionAtATime() { r.setContent { SecondBrain() }; open("more"); r.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Settings and sync")); r.onNodeWithText("Settings and sync").performClick(); r.waitForIdle()
        assertEquals("more", Nav.route); assertEquals("general", Nav.settings); r.onNodeWithTag("set-general").assertIsSelected()
        val marks = mapOf("general" to "Save a backup", "sync" to "Sync between devices", "claude" to "Custom instructions", "memory" to "What Claude remembers", "connect" to "External MCP connectors")
        assertEquals(ST_TABS.map { it.first }, marks.keys.toList())
        marks.forEach { (k, _) -> tab(k); r.onNodeWithTag("set-$k").assertHeightIsAtLeast(48.dp); marks.forEach { (o, t) -> assertEquals("$t while on $k", o == k, shown(t)) } }
        r.onNodeWithContentDescription("Close").performClick(); r.waitForIdle(); assertNull(Nav.settings); assertEquals("more", Nav.route)
        open("settings"); assertEquals("opens on General again", "general", Nav.settings) }
    @Test fun typedTextSurvivesAndKeySaves() { Secrets["ak"] = ""; r.setContent { SecondBrain() }; open("claude"); r.onNodeWithText("Claude isn’t connected yet").performClick(); r.waitForIdle(); assertEquals("claude", Nav.settings); assertEquals("claude", Nav.route)
        type("API key", "sk-test"); type("How should Claude talk", "Short answers"); tab("memory"); assertEquals("saved when you leave the section", "Short answers", Claude.customInstructions()); tab("claude")
        tap("Save key"); assertEquals("sk-test", Secrets["ak"]); r.waitUntil(3000) { shown("Key saved") }; tap("Remove key"); tap("Tap again to delete"); assertEquals("", Secrets["ak"]) }
    @Test fun homeCardOpensSync() { r.setContent { SecondBrain() }; r.waitForIdle(); r.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Connect your Second Brain")); r.onNodeWithText("Connect your Second Brain").performClick(); r.waitForIdle(); assertEquals("sync", Nav.settings)
        type("Sync code", "abc"); tap("Connect"); r.waitUntil(5000) { shown("doesn’t look like a sync code") }; assertEquals("sync", Nav.settings) }
    @Test fun connectors() { r.setContent { SecondBrain() }; open("settings:connect"); tap("Add a connector"); type("Name (e.g.", "Notion"); type("Server URL", "http://mcp.example.com"); tap("Save connector"); assertTrue(shown("URL must start with https://")); assertTrue(Claude.mcpList().isEmpty())
        r.onNode(hasSetTextAction() and hasText("Server URL", true)).performTextReplacement("https://mcp.example.com/sse"); tab("general"); tab("connect"); tap("Save connector"); assertEquals("https://mcp.example.com/sse", Claude.mcpList().single().s("url")); r.waitUntil(3000) { shown("MCP connector added") }
        assertEquals("connect", Nav.settings); r.onNode(isToggleable()).performClick(); r.waitForIdle(); assertFalse(Claude.mcpList().single().b("on")); r.onNodeWithContentDescription("Remove connector").performClick(); r.waitForIdle(); assertTrue(Claude.mcpList().isEmpty()) }
    @Test fun memory() { mem("Prefers tables", "Works with Alpha Media"); r.setContent { SecondBrain() }; open("settings:memory"); assertTrue(shown("Prefers tables")); r.onAllNodesWithContentDescription("Forget")[0].performClick(); r.waitForIdle(); assertFalse(shown("Prefers tables")); assertTrue(shown("Works with Alpha Media")); r.onNodeWithContentDescription("Forget").performClick(); r.waitForIdle(); assertTrue(shown("Nothing yet.")) }
    @Test fun goingElsewhereClosesIt() { r.setContent { SecondBrain() }; open("settings"); tap("Open Reminders"); assertNull(Nav.settings); assertEquals("reminders", Nav.route) }
    @Test fun headersSayWhatCounts() { r.setContent { SecondBrain() }; Store.get("n1")!!.let { Store.edit("n1") { put("pinned", false) } }; val extra = openTasks().drop(1).map { it.id }; r.runOnIdle { extra.forEach { id -> toggleTask(Store.get(id)!!) }; Store.edit("n1") { put("archived", true) } }
        open("companies"); r.onNodeWithTag("focal").assert(hasText("1 open task")); assertTrue(shown("1 project · ")); assertFalse(shown("1 open tasks")); assertFalse(shown("across workspace"))
        open("archive"); assertTrue(shown("item in the archive")); assertFalse(shown("Restore any time")); open("resources"); assertFalse(shown("All resource types")); open("inbox"); assertFalse(shown("Ready to triage")); open("projects"); assertTrue(shown("2 in total")); open("notes"); assertFalse(shown("pinned")) }
}
class SettingsShotsTest : SetBase() {
    private fun all(n: String) { mem("Prefers tables over long text", "Reports go out on Fridays"); Claude.saveMcpList(listOf(jo("id" to "m1", "name" to "Notion", "url" to "https://mcp.example.com/sse", "token" to "", "on" to true))); r.setContent { SecondBrain() }; open("tasks"); open("settings"); ST_TABS.forEach { (k, _) -> tab(k); r.onAllNodes(isRoot())[1].captureRoboImage("build/shots/set-$n-$k.png") } }
    private fun namesFit() = ST_TABS.forEach { (k, n) -> val l = mutableListOf<TextLayoutResult>(); r.onNode(hasText(n) and hasAnyAncestor(hasTestTag("set-$k")), true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(l) }; assertFalse("$n is cut off", l[0].isLineEllipsized(0)) }
    @Test fun light() { all("light"); namesFit() }
    @Test fun dark() { RuntimeEnvironment.setQualifiers("+night"); all("dark") }
    @Test @Config(qualifiers = "w340dp-h740dp-xhdpi") fun smallPhone() { all("small"); namesFit() }
    @Test @Config(qualifiers = "w340dp-h740dp-xhdpi") fun smallPhoneLargeText() { RuntimeEnvironment.setFontScale(1.3f); try { all("large"); namesFit() } finally { RuntimeEnvironment.setFontScale(1f) } }
}
