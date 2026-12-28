package io.github.umairxalii.secondbrain.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

val ST_TABS = listOf("general" to "General", "sync" to "Sync", "claude" to "Claude", "memory" to "Memory", "connect" to "Connections")

@Composable private fun RowScope.TabBtn(k: String, name: String, on: Boolean, f: () -> Unit) = Box(
    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(if (on) C.accent.copy(alpha = .14f) else Color.Transparent).border(1.dp, if (on) C.accent else C.line, RoundedCornerShape(8.dp)).selectable(on, role = Role.Tab, onClick = f).testTag("set-$k").padding(4.dp, 8.dp), Alignment.Center) {
    Text(name, color = if (on) C.text else C.muted, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
/** A name and a line of help, with its button beside it. */
@Composable private fun Setting(t: String, hint: String, end: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Bold(t); Hint(hint) }; end() }
@Composable private fun Sep() = HorizontalDivider(color = C.line)

/**
 * Settings: a sheet over the page you are on, in five sections that show one at a time.
 * What you typed is kept when you switch section. Messages show inside the sheet, because the page behind it is covered.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun SettingsSheet(tab: String, show: (String) -> Unit, close: () -> Unit) { Store.rev; Claude.mcpRev
    val c = LocalContext.current
    var code by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; var on by remember { mutableStateOf(Sync.on) }
    var key by remember { mutableStateOf("") }; var r by remember { mutableIntStateOf(0) }
    var add by remember { mutableStateOf(false) }; var name by remember { mutableStateOf("") }; var url by remember { mutableStateOf("") }; var token by remember { mutableStateOf("") }; var mErr by remember { mutableStateOf("") }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) runCatching { c.contentResolver.openOutputStream(u)!!.use { it.write(Store.backup().toByteArray()) } }.onSuccess { Nav.say("Backup saved") }.onFailure { Nav.say("Couldn’t save the backup") } }

    @Composable fun General() {
        Bold("Appearance"); Choices(listOf("" to "Auto", "light" to "Light", "dark" to "Dark"), C.mode) { C.saveTheme(it) }
        Btn("Change fonts and colours") { Nav.go("appearance") }; Sep()
        Bold("Backup"); Hint("Saves your notes, tasks and habits to a file, in the same format the PC app uses.")
        Btn("Save a backup") { save.launch("second-brain-backup-${today()}.json") }
        if (Store.damaged) Err("The saved data couldn’t be read when the app opened. A copy was kept; connect sync to bring everything back."); Sep()
        Setting("Reminders", "Namaz, meetings, to-dos and study") { Btn("Open Reminders") { Nav.go("reminders") } }; Sep()
        if (Update.found != null) UpdateCard() else Setting("App version ${Update.current}", "New versions show up here and on Home.") { Btn("Check for updates") { appScope.launch { Nav.say(Update.check(true)) } } }
    }
    @Composable fun SyncPart() {
        Bold("Sync between devices")
        if (on) {
            Hint(if (Sync.busy) "Syncing…" else if (Sync.error.isNotEmpty()) Sync.error else if (Sync.last > 0) "Up to date at ${fmtClock(hmOf(Sync.last))} · ${nOf(Store.items.size, "item")}" else "Connected", color = if (Sync.error.isNotEmpty()) C.red else C.muted)
            Wrap { Btn("Sync now", primary = true, on = !Sync.busy) { appScope.launch { Sync.run() } }; Delete("Disconnect this phone") { Sync.disconnect(); on = false } }
            Hint("Disconnecting keeps what’s on this phone and on your PC.")
        } else {
            Hint("On your PC, open Settings, choose Sync and copy the sync code. Everything is encrypted before it leaves this phone.")
            Input(code, { code = it }, "Sync code", secret = true)
            if (busy) Spin("Checking the code and downloading…") else Btn("Connect", Modifier.fillMaxWidth(), true, code.isNotBlank()) { busy = true; err = ""; appScope.launch { try { err = Sync.connect(code); on = Sync.on; if (on) { code = ""; if (err.isEmpty()) Nav.say("Connected · ${nOf(Store.items.size, "item")}") } } catch (e: Exception) { err = "Couldn’t connect. Try again." } finally { busy = false } } }
            Err(err)
        }
    }
    @Composable fun ClaudePart() { r
        Bold("Claude API key"); Hint(if (Claude.ready) "Your API key is on this phone." else "Your key arrives with sync, or paste one here. It’s stored only on this phone.")
        Input(key, { key = it }, "API key", secret = true)
        Wrap { Btn("Save key", on = key.isNotBlank()) { Secrets["ak"] = key.trim(); key = ""; r++; Nav.say("Key saved") }; if (Claude.ready) Delete("Remove key") { Secrets["ak"] = ""; r++ } }
        Pick("Model", Claude.model, Claude.MODELS.let { l -> if (l.any { it.first == Claude.model }) l else l + (Claude.model to Claude.model) }) { Secrets["am"] = it; r++ }; Sep()
        Bold("Custom instructions"); Hint("Followed in every Claude reply (synced with PC).")
        Saved("cmem-instr", Claude.customInstructions(), "How should Claude talk and work with you?", lines = 4) { Claude.saveCustomInstructions(it) }
    }
    @Composable fun MemoryPart() { val mem = Store.get("cmem")?.list("list").orEmpty()
        Bold("What Claude remembers"); Hint("Used in every chat (synced with PC).")
        if (mem.isEmpty()) Empty("Nothing yet. Ask Claude to remember something in a chat and it shows up here.")
        mem.forEach { m -> Row(verticalAlignment = Alignment.CenterVertically) { Text(m.s("text"), Modifier.weight(1f), C.text, 16.sp, lineHeight = 24.sp); IconBtn(Icons.Outlined.Close, "Forget", C.muted) { Store.edit("cmem") { put("list", ja(list("list").filter { it.id != m.id })) } } } }
    }
    @Composable fun ConnectPart() { val mcps = Claude.mcpList()
        Bold("External MCP connectors"); Hint("Lets Claude use other services, such as Notion or Linear, through their server address. Stored encrypted on this phone only.")
        mcps.forEach { s -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Switch(!s.has("on") || s.b("on"), { v -> Claude.saveMcpList(mcps.map { if (it.id == s.id) JSONObject(it.toString()).put("on", v) else it }) })
            Column(Modifier.weight(1f)) { Bold(s.s("name").ifEmpty { "MCP" }); Hint(s.s("url")) }
            IconBtn(Icons.Outlined.Close, "Remove connector", C.muted) { Claude.saveMcpList(mcps.filter { it.id != s.id }) } } }
        if (!add) Btn("Add a connector") { add = true } else { if (mcps.isNotEmpty()) Sep()
            Input(name, { name = it }, "Name (e.g. Notion, Linear)"); Input(url, { url = it; mErr = "" }, "Server URL (https://…)"); Input(token, { token = it }, "Bearer token (optional)", secret = true); Err(mErr)
            Wrap { Btn("Save connector", Modifier, true, name.isNotBlank() && url.isNotBlank()) { val u = url.trim()
                if (!u.startsWith("https://", true)) mErr = "URL must start with https://"
                else { Claude.saveMcpList(Claude.mcpList() + jo("id" to uid(), "name" to name.trim().take(40), "url" to u, "token" to token.trim(), "on" to true)); add = false; name = ""; url = ""; token = ""; Nav.say("MCP connector added") } }
                Btn("Cancel") { add = false; mErr = "" } } }
    }

    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true), containerColor = C.card) { Box(Modifier.fillMaxWidth().fillMaxHeight(.86f)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text("Settings", Modifier.weight(1f), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold); IconBtn(Icons.Outlined.Close, "Close", C.muted, f = close) }
            val cols = if (LocalDensity.current.fontScale > 1.15f) 2 else 3 // enlarged text: wider buttons rather than cut names
            Column(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 16.dp, 16.dp), Arrangement.spacedBy(8.dp)) { ST_TABS.chunked(cols).forEach { l -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { l.forEach { (k, n) -> TabBtn(k, n, k == tab) { show(k) } }; repeat(cols - l.size) { Spacer(Modifier.weight(1f)) } } } }
            Sep()
            key(tab) { Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).testTag("set-body").padding(16.dp, 16.dp, 16.dp, 32.dp), Arrangement.spacedBy(12.dp)) {
                when (tab) { "sync" -> SyncPart(); "claude" -> ClaudePart(); "memory" -> MemoryPart(); "connect" -> ConnectPart(); else -> General() } } }
        }
        SnackbarHost(Nav.snack, Modifier.align(Alignment.BottomCenter))
    } }
}
