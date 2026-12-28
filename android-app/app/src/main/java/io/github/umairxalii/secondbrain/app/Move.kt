package io.github.umairxalii.secondbrain.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import kotlin.math.roundToInt

/** The reminder in your hand: press and hold it in the calendar, then drop it on a day. */
object Move {
    var id by mutableStateOf(""); private set
    var at by mutableStateOf(Offset.Zero); private set
    private var from = Offset.Zero
    val cells = HashMap<String, Rect>()
    fun start(item: String, p: Offset) { cells.clear(); from = p; at = p; id = item }
    fun by(d: Offset) { at += d }
    fun stop() { id = ""; cells.clear() }
    /** The day under your finger. Holding still picks nothing, even if the dates open right under it. */
    fun over(): String? = if ((at - from).getDistance() < 48f) null else cells.entries.firstOrNull { it.value.contains(at) }?.key
}

private fun whenText(t: JSONObject, d: String) = shortDate(d) + (if (t.s("at").isEmpty()) "" else ", " + fmtClock(t.s("at")))

/** Same rules as the PC calendar: the time stays, and a repeating reminder carries on from its new day. */
fun moveTodo(id: String, to: String) { val t = Store.get(id) ?: return; if (t.s("due") == to || day(to) == null) return; val snap = JSONObject(t.toString()); val rep = t.s("rep")
    Store.edit(id) { put("due", to); put("someday", false); put("dom", if (rep.startsWith("m") || rep.startsWith("y")) to.takeLast(2).toInt() else 0) }
    Nav.say("Moved to " + whenText(t, to) + (if (rep.isNotEmpty() && t.s("repFrom") != "done") " · repeats from there" else ""), "Undo") { Store.restore(snap) } }

@Composable fun HoldToMove(t: JSONObject, c: @Composable () -> Unit) { val touch = LocalHapticFeedback.current; var top by remember { mutableStateOf(Offset.Zero) }; val id = t.id
    DisposableEffect(id) { onDispose { if (Move.id == id) Move.stop() } }
    Box(Modifier.onGloballyPositioned { top = it.positionInRoot() }.alpha(if (Move.id == id) .35f else 1f).testTag("hold-$id").pointerInput(id) {
        detectDragGesturesAfterLongPress(onDragStart = { Move.start(id, top + it); touch.performHapticFeedback(HapticFeedbackType.LongPress) }, onDragCancel = { Move.stop() }, onDragEnd = { val d = Move.over(); Move.stop(); if (d != null) moveTodo(id, d) }) { ch, by -> ch.consume(); Move.by(by) } }) { c() } }

/** Three weeks of dates across the top while a reminder is held. The page behind fades, so these are the only dates to aim at; the name follows the finger until it reaches them. */
@Composable fun MoveDates(shown: String) { val t = Store.get(Move.id) ?: return; val over = Move.over(); var org by remember { mutableStateOf(Offset.Zero) }; var end by remember { mutableFloatStateOf(0f) }
    val first = weekStart(shown).let { if (it > weekStart(today())) addDays(it, -7) else it }; val sh = RoundedCornerShape(16.dp)
    Box(Modifier.fillMaxSize().background(C.bg.copy(alpha = .82f)).onGloballyPositioned { org = it.positionInRoot() }) {
        Column(Modifier.fillMaxWidth().padding(8.dp).onGloballyPositioned { end = it.boundsInRoot().bottom }.shadow(12.dp, sh).clip(sh).background(C.card).border(1.dp, C.lineStrong, sh).padding(12.dp), Arrangement.spacedBy(6.dp)) {
            Hint(t.title.ifEmpty { "Untitled" }.replace('\n', ' ').let { if (it.length > 60) it.take(59) + "…" else it }, Modifier.padding(start = 4.dp))
            Text(if (over == null) "Drop on a new day" else whenText(t, over), Modifier.padding(start = 4.dp, bottom = 2.dp).testTag("move-to"), fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, style = tnum())
            (0..2).forEach { w -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) { (0..6).forEach { i -> val x = addDays(first, w * 7 + i); val on = x == over; val c = RoundedCornerShape(10.dp)
                Column(Modifier.weight(1f).heightIn(min = 48.dp).onGloballyPositioned { Move.cells[x] = it.boundsInRoot() }.testTag("move-$x").clip(c).background(if (on) C.cta else if (x == today()) C.accent.copy(alpha = .15f) else C.soft).border(if (x == t.s("due")) 2.dp else 0.dp, if (x == t.s("due")) C.accent else Color.Transparent, c), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text(if (x.endsWith("-01")) MON[x.substring(5, 7).toInt() - 1] else DOW[(i + 1) % 7].take(3), fontSize = 12.sp, lineHeight = 16.sp, color = if (on) Color.White else C.muted, maxLines = 1)
                    Text(x.takeLast(2).trimStart('0'), fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color.White else C.text, style = tnum()) } } } } }
        if (Move.at.y > end) Text(t.title.ifEmpty { "Untitled" }, Modifier.offset { val p = Move.at - org; IntOffset((p.x - 90.dp.toPx()).roundToInt().coerceAtLeast(8.dp.roundToPx()), (p.y - 64.dp.toPx()).roundToInt()) }.shadow(8.dp, RoundedCornerShape(10.dp)).clip(RoundedCornerShape(10.dp)).background(C.cta).padding(12.dp, 8.dp).widthIn(max = 180.dp), Color.White, 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
