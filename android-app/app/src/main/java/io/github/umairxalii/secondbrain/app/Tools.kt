package io.github.umairxalii.secondbrain.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// ---------- My Claude ----------
object Chat {
    var busy by mutableStateOf(""); var text by mutableStateOf(""); var status by mutableStateOf(""); var err by mutableStateOf(""); private var job: Job? = null
    fun stop() { job?.cancel() }
    fun send(id: String, q: String) { if (busy.isNotEmpty() || q.isBlank()) return; Store.edit(id) { put("turns", ja(list("turns") + jo("role" to "user", "content" to q.trim().take(30000), "at" to System.currentTimeMillis()))) }; run(id) }
    fun retry(id: String) { if (busy.isEmpty()) { Store.edit(id) { val t = list("turns"); if (t.lastOrNull()?.s("role") == "assistant") put("turns", ja(t.dropLast(1))) }; if (Store.get(id)?.list("turns")?.lastOrNull()?.s("role") == "user") run(id) } }
    private fun add(id: String, t: String, a: List<JSONObject>, sources: List<JSONObject> = emptyList(), toolsUsed: List<String> = emptyList()) = Store.edit(id) {
        val turn = jo("role" to "assistant", "content" to t, "actions" to a, "applied" to emptyList<Int>(), "at" to System.currentTimeMillis(), "model" to Claude.model)
        if (sources.isNotEmpty()) turn.put("sources", ja(sources))
        if (toolsUsed.isNotEmpty()) turn.put("toolsUsed", ja(toolsUsed))
        put("turns", ja((list("turns") + turn).takeLast(80)))
        Store.get(s("nb"))?.let { Store.touch(it) }
    }
    private fun run(id: String) {
        busy = id; text = ""; status = ""; err = ""
        job = appScope.launch {
            try {
                val c = Store.get(id)!!
                val nb = Store.get(c.s("nb"))
                val brain = if (nb != null) false else if (c.has("brain")) c.b("brain") else Claude.brainDefault
                val web = Claude.webOn
                val mcp = Claude.mcpOn
                val spec = Claude.buildTools(web, mcp)
                val mcpCount = spec.mcpServers.size
                val msgs = JSONArray()
                fun put(r: String, content: List<JSONObject>) {
                    val l = msgs.optJSONObject(msgs.length() - 1)
                    if (l != null && l.s("role") == r) content.forEach { l.getJSONArray("content").put(it) } else msgs.put(jo("role" to r, "content" to content))
                }
                fun tx(t: String) = jo("type" to "text", "text" to t.ifBlank { "(empty)" })

                if (nb != null && nb.list("sources").isNotEmpty()) {
                    put("user", nb.list("sources").map { Claude.block(it) } + tx("These are the sources in my notebook. Keep them in mind for everything that follows.").put("cache_control", jo("type" to "ephemeral")))
                    put("assistant", listOf(tx("Understood. I have read the sources and will ground my answers in them.")))
                } else if (nb == null) {
                    val kbIds = c.strs("nbs")
                    if (kbIds.isNotEmpty()) {
                        val blocks = ArrayList<JSONObject>(); val names = ArrayList<String>()
                        kbIds.mapNotNull { Store.get(it) }.filter { it.kind == "notebook" }.forEach { k ->
                            names += k.title
                            k.list("sources").forEach { src -> if (blocks.size < 15) blocks += Claude.block(src) }
                        }
                        if (blocks.isNotEmpty()) {
                            put("user", blocks + tx("Attached Knowledge notebooks (${names.joinToString(", ")}). Use these sources when relevant.").put("cache_control", jo("type" to "ephemeral")))
                            put("assistant", listOf(tx("Understood. I have your attached Knowledge notebooks ready.")))
                        }
                    }
                }
                val recent = c.list("turns").takeLast(16).let { l -> l.dropWhile { it.s("role") != "user" } }
                val lastQ = recent.lastOrNull { it.s("role") == "user" }?.s("content") ?: ""
                recent.forEach { t -> put(t.s("role"), t.list("att").map { Claude.block(it) } + tx(t.s("content"))) }

                val sys = when {
                    nb != null -> Claude.memory() + "You are the research assistant for Umair's notebook \"${nb.title}\". Umair is a technical SEO specialist; talk to him as a sharp colleague.\n" + Claude.toolGuidance(web, mcpCount) + "Sources:\n${nb.list("sources").joinToString("\n") { "- " + it.s("name") }}\nGround every answer in the sources and name the source in brackets after the point it supports. When the sources don't cover something, say so plainly first; then, if useful, answer from general knowledge or web search and label it. Never invent facts, numbers or quotes. Write in Markdown."
                    brain -> Claude.chatSystem(lastQ, web, mcpCount)
                    else -> Claude.generalSystem(web, mcpCount)
                }
                val res = Claude.streamEx(sys, msgs, 16000, Claude.model, spec, onStatus = { status = it }, onText = { text = Claude.shown(it) })
                val (t, a) = if (brain) Claude.splitActions(res.text) else res.text.trim() to emptyList()
                add(id, t.ifEmpty { if (a.isEmpty()) "(no reply)" else "Here’s what I propose:" }, a, res.sources, res.toolsUsed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (text.isNotBlank()) add(id, text.trim() + "\n\n*(stopped)*", emptyList())
            } catch (e: Exception) {
                err = Claude.message(e)
            } finally { busy = ""; text = ""; status = "" }
        }
    }
}

@Composable fun VoiceMicBtn(onResult: (String) -> Unit) {
    val ctx = LocalContext.current
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) VoiceClip.start(ctx) else Nav.say("Allow the microphone in Settings to dictate.")
    }
    IconBtn(
        if (VoiceClip.recording) Icons.Outlined.StopCircle else Icons.Outlined.Mic,
        if (VoiceClip.recording) "Stop recording" else "Voice input",
        if (VoiceClip.recording) C.red else C.muted,
        !VoiceClip.busy
    ) {
        if (VoiceClip.recording) {
            appScope.launch {
                val t = VoiceClip.stopAndTranscribe()
                if (t.isNotEmpty()) onResult(t) else if (VoiceClip.error.isNotEmpty()) Nav.say(VoiceClip.error) else Nav.say("Nothing heard. Try again.")
            }
        } else if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            VoiceClip.start(ctx)
        } else {
            ask.launch(android.Manifest.permission.RECORD_AUDIO)
        }
    }
}

@Composable fun KnowledgePickerSheet(selected: List<String>, onSave: (List<String>) -> Unit, close: () -> Unit) {
    Store.rev
    val nbs = live("notebook").sortedByDescending { it.l("updated") }
    var cur by remember(selected) { mutableStateOf(selected.toSet()) }
    Sheet(close) {
        Text("Knowledge notebooks", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Hint("Attach notebooks so Claude can read their sources in this chat.")
        if (nbs.isEmpty()) Empty("No notebooks yet. Create one in More → Notebooks.")
        nbs.forEach { n ->
            val on = n.id in cur
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.card).clickable { cur = if (on) cur - n.id else cur + n.id }.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tick(on, n.title) { cur = if (on) cur - n.id else cur + n.id }
                Column(Modifier.weight(1f)) { Bold(n.title); Hint("${n.list("sources").size} sources") }
            }
        }
        Btn("Done", Modifier.fillMaxWidth(), true) { onSave(cur.toList()); close() }
    }
}

@Composable fun NeedKey() { Store.rev; Sync.last; if (!Claude.ready) CardBox(onClick = { Nav.go("settings") }) { Bold("Claude isn’t connected yet"); Hint("Your key arrives by itself once sync is connected, or add it in Settings.") } }

@Composable fun ClaudeScreen() {
    Store.rev; Claude.mcpRev
    var first by rememberState("")
    var nbs by remember { mutableStateOf(emptyList<String>()) }
    var pickKb by remember { mutableStateOf(false) }
    val mcpCount = Claude.mcpEnabled().size
    fun start(q: String) {
        val c = Store.create("kind" to "convo", "title" to Claude.titleOf(q), "turns" to emptyList<Any>(), "nb" to "", "brain" to Claude.brainDefault, "nbs" to nbs)
        Nav.go("chat:" + c.id); Chat.send(c.id, q)
    }
    Page("My Claude") {
        one { NeedKey() }
        one {
            CardBox {
                Wrap {
                    Choice(if (Claude.brainDefault) "My Brain" else "General", Claude.brainDefault) { Claude.saveBrainDefault(!Claude.brainDefault) }
                    Choice("Web", Claude.webOn) { Claude.setWeb(!Claude.webOn) }
                    Choice(if (nbs.isEmpty()) "Knowledge" else "Knowledge (${nbs.size})", nbs.isNotEmpty()) { pickKb = true }
                    if (mcpCount > 0) Choice("MCP ($mcpCount)", Claude.mcpOn) { Claude.setMcp(!Claude.mcpOn) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Input(first, { first = it }, if (Claude.brainDefault) "Ask about your day, tasks, web, SEO, anything" else "Ask Claude anything (general mode)", Modifier.weight(1f), lines = 3)
                    VoiceMicBtn { spoken -> first = if (first.isBlank()) spoken else "$first $spoken" }
                }
                if (VoiceClip.recording) Hint("Listening… tap stop when done.", color = C.red)
                else if (VoiceClip.busy) Spin("Transcribing voice…")
                Btn("Ask", Modifier.fillMaxWidth(), true, first.isNotBlank() && Claude.ready && Chat.busy.isEmpty()) { val q = first; first = ""; start(q) }
                Wrap {
                    val pills = if (Claude.brainDefault) listOf("Plan my day from now, around my jamaat times.", "What should I work on next?", "What’s overdue, and what can wait?")
                    else listOf("Latest Google SEO updates this month", "Compare Next.js vs Astro for SEO", "Help me think through a strategy")
                    pills.forEach { q -> Choice(q, false) { if (Claude.ready && Chat.busy.isEmpty()) start(q) } }
                }
            }
        }
        head("Chats")
        rows(live("convo").filter { it.s("nb").isEmpty() }.sortedByDescending { it.l("updated") }, "No chats yet.") { c ->
            val mode = if (c.has("brain") && !c.b("brain")) "General · " else ""
            Line(c.title, mode + fmtDate(dayOf(c.l("updated")))) { Nav.go("chat:" + c.id) }
        }
    }
    if (pickKb) KnowledgePickerSheet(nbs, { nbs = it }) { pickKb = false }
}

@Composable fun ChatScreen(id: String) {
    Store.rev; val c = Store.get(id)
    Page(c?.title ?: "Chat", state = rememberChatScroll(id), actions = {
        if (c != null) IconBtn(Icons.Outlined.Delete, "Delete chat", C.muted) {
            if (Chat.busy != id) { val snap = JSONObject(c.toString()); Nav.back(); Store.remove(id); Nav.say("Chat deleted", "Undo") { Store.restore(snap) } }
        }
    }) { if (c == null) one { Empty("This chat was deleted.") } else chat(c) }
}

@Composable fun rememberChatScroll(id: String): androidx.compose.foundation.lazy.LazyListState { val s = rememberLazyListState(); val n = Store.get(id)?.list("turns")?.size ?: 0; LaunchedEffect(id, n, Chat.busy == id) { delay(60); s.scrollToItem(maxOf(0, s.layoutInfo.totalItemsCount - 1)) }; return s }

fun androidx.compose.foundation.lazy.LazyListScope.chat(c: JSONObject) {
    val id = c.id
    val isNb = c.s("nb").isNotEmpty()
    if (!isNb) one("bar") {
        Store.rev; Claude.mcpRev
        var pickKb by remember { mutableStateOf(false) }
        val brain = if (c.has("brain")) c.b("brain") else Claude.brainDefault
        val kbIds = c.strs("nbs")
        val mcpCount = Claude.mcpEnabled().size
        Wrap {
            Choice(if (brain) "My Brain" else "General", brain) { Store.edit(id) { put("brain", !brain) } }
            Choice("Web", Claude.webOn) { Claude.setWeb(!Claude.webOn) }
            Choice(if (kbIds.isEmpty()) "Knowledge" else "Knowledge (${kbIds.size})", kbIds.isNotEmpty()) { pickKb = true }
            if (mcpCount > 0) Choice("MCP ($mcpCount)", Claude.mcpOn) { Claude.setMcp(!Claude.mcpOn) }
        }
        if (pickKb) KnowledgePickerSheet(kbIds, { next -> Store.edit(id) { put("nbs", ja(next)) } }) { pickKb = false }
    }

    c.list("turns").forEachIndexed { i, t ->
        one("t$i") {
            val ctx = LocalContext.current
            if (t.s("role") == "user") Box(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
                Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(16.dp)).background(C.accent).padding(12.dp)) {
                    t.list("att").forEach { Text("📎 " + it.s("name"), color = Color.White, fontSize = 12.sp) }
                    Text(t.s("content"), color = Color.White, fontSize = 15.sp)
                }
            } else CardBox {
                val used = t.strs("toolsUsed")
                if (used.isNotEmpty()) Wrap { used.forEach { u -> Chip(u, C.accent) } }
                Markdown(t.s("content"))
                val srcs = t.list("sources")
                if (srcs.isNotEmpty()) {
                    Hint("Sources", color = C.muted)
                    Wrap {
                        srcs.forEach { s ->
                            val lbl = s.s("title").ifEmpty { s.s("url") }.take(38)
                            Text(lbl, Modifier.clip(RoundedCornerShape(14.dp)).background(C.soft).clickable { openUrl(ctx, s.s("url")) }.padding(10.dp, 5.dp), color = C.accent, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
                val ap = t.optJSONArray("applied").let { a -> if (a == null) emptySet() else (0 until a.length()).map { a.optInt(it) }.toSet() }
                val apIds = t.o("appliedIds")
                val acts = t.list("actions")
                acts.forEachIndexed { k, a ->
                    val on = k in ap
                    val itemId = apIds.s(k.toString())
                    if (a.s("type") == "add_task" && !on) {
                        var ed by remember(id, i, k, a.title) { mutableStateOf(cleanTitle(a.title).ifEmpty { a.title }) }
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.soft).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Input(ed, { v -> ed = v; a.put("title", v.take(160)) }, "Task title", Modifier.weight(1f))
                                Btn("Apply") { a.put("title", ed.trim().ifEmpty { a.title }); applyActs(id, i, listOf(k)) }
                            }
                            val co = nameOf(validCo(a.s("companyId")))
                            val due = validDate(a.s("due"))
                            if (co.isNotEmpty() || due.isNotEmpty() || a.s("priority").isNotEmpty() || a.s("myDay").isNotEmpty()) {
                                Wrap {
                                    if (co.isNotEmpty()) Chip(co, C.co(validCo(a.s("companyId"))))
                                    if (due.isNotEmpty()) Chip("due ${fmtDate(due)}", C.accent)
                                    if (a.s("myDay").isNotEmpty()) Chip("My Day", C.orange)
                                    PRIO[a.s("priority")]?.let { Chip(it, if (a.s("priority") == "high") C.red else C.muted) }
                                }
                            }
                            if (a.s("notes").isNotEmpty()) Hint(a.s("notes").take(160))
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.soft).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(Claude.describe(a), Modifier.weight(1f), fontSize = 14.sp)
                            if (on) {
                                if (itemId.isNotEmpty() && Store.get(itemId) != null) Btn("Open") { Nav.go("item:$itemId") } else Chip("Added", C.green)
                            } else Btn("Apply") { applyActs(id, i, listOf(k)) }
                        }
                    }
                }
                if (acts.size - ap.size > 1) Btn("Apply all ${acts.size - ap.size}", primary = true) { applyActs(id, i, acts.indices.filter { it !in ap }) }
                Row {
                    IconBtn(Icons.Outlined.ContentCopy, "Copy", C.muted) { copy(ctx, t.s("content")) }
                    IconBtn(Icons.Outlined.NoteAdd, "Save as note", C.muted) { Store.create("kind" to "note", "title" to Claude.titleOf(t.s("content")), "body" to t.s("content"), "ntype" to "Note"); Nav.say("Saved to Notes") }
                    if (i == c.list("turns").size - 1) IconBtn(Icons.Outlined.Refresh, "Try again", C.muted) { Chat.retry(id) }
                }
            }
        }
    }
    if (Chat.busy == id) one("live") {
        CardBox {
            if (Chat.text.isEmpty()) Spin(Chat.status.ifEmpty { "Claude is thinking…" })
            else { if (Chat.status.isNotEmpty()) Spin(Chat.status); Markdown(Chat.text) }
            Btn("Stop") { Chat.stop() }
        }
    }
    if (Chat.err.isNotEmpty() && Chat.busy.isEmpty()) one("err") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Err(Chat.err); Btn("Try again") { Chat.retry(id) } } }
    one("ask") {
        var msg by rememberState("")
        fun send() { if (msg.isNotBlank() && Chat.busy.isEmpty()) { Chat.send(id, msg.trim()); msg = "" } }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Input(msg, { msg = it }, "Message Claude", Modifier.weight(1f), done = ::send)
                VoiceMicBtn { spoken -> msg = if (msg.isBlank()) spoken else "$msg $spoken" }
                Btn("Send", primary = true, on = msg.isNotBlank() && Chat.busy.isEmpty(), f = ::send)
            }
            if (VoiceClip.recording) Hint("Listening… tap stop when done.", color = C.red)
            else if (VoiceClip.busy) Spin("Transcribing voice…")
        }
    }
}

private fun applyActs(id: String, turn: Int, l: List<Int>) {
    val t = Store.get(id)?.list("turns")?.getOrNull(turn) ?: return
    val done = t.optJSONArray("applied") ?: JSONArray()
    val ids = t.optJSONObject("appliedIds") ?: JSONObject()
    l.forEach { k ->
        t.list("actions").getOrNull(k)?.let { a ->
            val createdId = Claude.apply(a)
            done.put(k)
            if (createdId.isNotEmpty()) ids.put(k.toString(), createdId)
        }
    }
    t.put("applied", done); t.put("appliedIds", ids)
    Store.get(id)?.let { Store.touch(it) }
    Nav.say("Applied ${l.size}")
}

@Composable fun NotebooksScreen() = Page("Notebooks", "A topic’s sources in one place, with a chat grounded in them.", actions = { IconBtn(Icons.Outlined.Add, "New notebook") { Nav.go("nb:" + Store.create("kind" to "notebook", "title" to "Untitled notebook", "desc" to "", "sources" to emptyList<Any>(), "notes" to emptyList<Any>(), "qs" to emptyList<Any>(), "convo" to "").id) } }) { rows(live("notebook").sortedByDescending { it.l("updated") }, "No notebooks yet.") { n -> Line(n.title, "Sources ${n.list("sources").size} · ${fmtDate(dayOf(n.l("updated")))}") { Nav.go("nb:" + n.id) } } }
@Composable fun NotebookScreen(id: String) { Store.rev; val n = Store.get(id); if (n == null) { Page("Notebook") { one { Empty("This notebook was deleted.") } }; return }; var tab by rememberSaveable { mutableStateOf("chat") }; var add by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; val sc = rememberCoroutineScope(); val ctx = LocalContext.current
    suspend fun put(name: String, kind: String, media: String, text: String, b64: String, size: Int, url: String = "") { val a = uid(); Sync.putFile(a, jo("name" to name, "kind" to kind, "media" to media, "text" to text, "b64" to b64)); Store.edit(id) { put("sources", ja(list("sources") + jo("id" to a, "name" to name.take(120), "size" to size, "kind" to kind, "added" to System.currentTimeMillis(), "guide" to "", "topics" to emptyList<Any>(), "state" to "ready", "url" to url))) } }
    fun work(f: suspend () -> Unit) { busy = true; err = ""; sc.launch { try { f(); add = false; Nav.say("Source added") } catch (e: Exception) { err = Claude.message(e) } finally { busy = false } } }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { u -> if (u != null) work { val r = ctx.contentResolver; val name = r.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "file"; val mt = r.getType(u) ?: ""; val b = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { r.openInputStream(u)!!.use { it.readBytes() } }; if (b.size > 20_000_000) throw ApiError("big", "Files must be under 20 MB."); val b64 = java.util.Base64.getEncoder()
        when { mt == "application/pdf" -> put(name, "pdf", "", "", b64.encodeToString(b), b.size); mt in listOf("image/png", "image/jpeg", "image/webp", "image/gif") -> put(name, "image", mt, "", b64.encodeToString(b), b.size); mt.startsWith("text/") -> String(b).take(600000).let { put(name, "text", "", it, "", it.length) }; else -> throw ApiError("type", "Use a PDF, an image or a text file here. Word files can be added on the PC.") } } }
    val conv = n.s("convo"); Page(n.title, state = if (tab == "chat") rememberChatScroll(conv) else rememberLazyListState()) { one { Choices(listOf("chat" to "Chat", "sources" to "Sources", "notes" to "Notes", "edit" to "Edit"), tab) { tab = it } }
        when (tab) { "chat" -> { one { NeedKey() }; val c = Store.get(conv); if (c != null) chat(c) else { if (n.list("sources").isEmpty()) one { Empty("Add a source first, then ask about it.") }; one { AddBox("Ask about the sources", "Send") { q -> val x = Store.create("kind" to "convo", "title" to n.title, "turns" to emptyList<Any>(), "nb" to id); Store.edit(id) { put("convo", x.id) }; Chat.send(x.id, q) } } }; n.strs("qs").takeLast(3).forEach { q -> one("q$q") { Choice(q, false) { Store.get(n.s("convo"))?.let { x -> Chat.send(x.id, q) } } } } }
            "sources" -> { one { Btn("Add a source", primary = true) { add = true; err = "" } }; rows(n.list("sources"), "No sources yet.") { s -> Line(s.s("name"), s.s("guide").ifEmpty { s.s("kind") }.take(220), end = { IconBtn(Icons.Outlined.Close, "Remove source", C.muted) { Store.edit(id) { put("sources", ja(list("sources").filter { it.id != s.id })) } } }) } }
            "notes" -> { one { AddBox("Add a note") { t -> Store.edit(id) { put("notes", ja(listOf(jo("id" to uid(), "title" to Claude.titleOf(t), "text" to t, "at" to System.currentTimeMillis())) + list("notes"))) } } }; rows(n.list("notes"), "No notes yet.") { x -> CardBox { Markdown(x.s("text")); IconBtn(Icons.Outlined.Delete, "Delete note", C.muted) { Store.edit(id) { put("notes", ja(list("notes").filter { it.id != x.id })) } } } } }
            else -> { one { Saved("$id-t", n.title, "Name") { v -> Store.edit(id) { put("title", v.ifBlank { "Untitled notebook" }) } } }; one { Saved("$id-d", n.s("desc"), "Description", lines = 2) { v -> Store.edit(id) { put("desc", v) } } }; one { Delete("Delete notebook") { Nav.back(); Store.remove(conv); Store.remove(id) } } } } }
    if (add) Sheet({ add = false }) { var u by remember { mutableStateOf("") }; var t by remember { mutableStateOf("") }; Text("Add a source", fontSize = 20.sp, fontWeight = FontWeight.Bold); Btn("Choose a file", Modifier.fillMaxWidth(), on = !busy) { pick.launch(arrayOf("application/pdf", "image/*", "text/*")) }; Input(u, { u = it }, "Or a web page link"); Btn("Add web page", on = u.isNotBlank() && !busy) { work { val l = u.trim().let { if (it.startsWith("http")) it else "https://$it" }; val j = Net.worker("/fetch/page", jo("url" to l)); val nm = j.title.ifEmpty { l }.take(120); if (j.s("pdf").isNotEmpty()) put(nm, "pdf", "", "", j.s("pdf"), j.s("pdf").length * 3 / 4, l) else put(nm, "text", "", "Source: $l\n\n" + j.s("text"), "", j.s("text").length, l) } }; Input(t, { t = it }, "Or paste text", lines = 4); Btn("Add text", on = t.isNotBlank() && !busy) { work { put(Claude.titleOf(t) + ".txt", "text", "", t, "", t.length) } }; if (busy) Spin("Adding…"); Err(err) } }

// ---------- Notetaker ----------
@Composable fun NotetakerScreen() { Store.rev; val ctx = LocalContext.current; var title by rememberState(""); var err by remember { mutableStateOf("") }; var paste by remember { mutableStateOf(false) }; var tick by remember { mutableIntStateOf(0) }; val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> if (ok) Recorder.begin(title) else err = "Allow the microphone in the phone’s settings to record." }
    LaunchedEffect(Recorder.on) { while (Recorder.on) { tick++; delay(1000) } }; fun finish() { appScope.launch { val id = Recorder.finish(); if (id.isNotEmpty()) { Nav.go("item:$id"); if (Claude.ready) try { meetingNotes(id) } catch (e: Exception) { Nav.say(Claude.message(e)) } } } }
    Page("Notetaker", "Records what your phone’s microphone hears. For calls on your PC, use the PC app: it also captures the other side.") { one { CardBox { if (Recorder.on) { tick; val s = (System.currentTimeMillis() - Recorder.started) / 1000; Text("${s / 60}:${pad((s % 60).toInt())}", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = C.red); Hint("Recording. You can lock the phone."); Btn("Stop and make notes", Modifier.fillMaxWidth(), true) { finish() }; if (Recorder.text.isNotEmpty()) Hint(Recorder.text.takeLast(500)) } else if (Recorder.finishing) Spin("Turning the recording into text…")
        else { if (Recorder.unfinished) { Bold("Unfinished recording"); Hint("Something you recorded hasn’t been turned into notes yet."); Wrap { Btn("Finish it", primary = true) { finish() }; Delete("Discard") { Recorder.discard(); tick++ } } } else { Input(title, { title = it }, "Meeting name (optional)"); Btn("Start recording", Modifier.fillMaxWidth(), true) { err = ""; if (ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) Recorder.begin(title) else ask.launch(android.Manifest.permission.RECORD_AUDIO) }; Btn("Paste a transcript") { paste = true } } }; Err(Recorder.error.ifEmpty { err }) } }
        head("Meetings"); rows(live("note").filter { it.s("ntype") == "Meeting" }.sortedByDescending { it.l("created") }, "No meetings yet.") { n -> Line(n.title, fmtDate(dayOf(n.l("created"))) + (if (n.s("dur").isNotEmpty()) " · " + n.s("dur") else "") + if (n.s("mtState") == "pending") " · needs notes" else "") { Nav.go("item:" + n.id) } } }
    if (paste) Sheet({ paste = false }) { var t by remember { mutableStateOf("") }; Input(t, { t = it }, "Transcript", lines = 8); Btn("Save and make notes", Modifier.fillMaxWidth(), true, t.isNotBlank()) { val n = newMeeting("Pasted transcript · " + shortDate(today()), t, "paste"); paste = false; Nav.go("item:" + n.id); if (Claude.ready) appScope.launch { try { meetingNotes(n.id) } catch (e: Exception) { Nav.say(Claude.message(e)) } } } } }
@Composable fun MeetingCard(n: JSONObject) { Store.rev; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; val m = n.optJSONObject("mt"); CardBox { if (m != null) { Bold("Summary"); Markdown(m.s("summary")); if (m.strs("decisions").isNotEmpty()) { Bold("Decisions"); m.strs("decisions").forEach { Hint("• $it", color = C.text) } }; listOf("myActions" to "My action points", "othersActions" to "Waiting on others").forEach { (k, l) -> if (m.list(k).isNotEmpty()) { Bold(l); m.list(k).forEach { a -> Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text((if (k == "othersActions") a.s("owner").ifEmpty { "Someone" } + ": " else "") + a.title, fontSize = 14.sp); if (validDate(a.s("due")).isNotEmpty()) Hint("due " + fmtDate(a.s("due"))) }; if (Store.get(a.s("taskId")) != null) Chip("Added", C.green) else Btn("Add task") { actionToTask(n, a, k == "myActions") } } } } } }
        if (busy) Spin("Claude is reading the meeting…") else Btn(if (m == null) "Make notes with Claude" else "Redo notes", primary = m == null, on = Claude.ready) { busy = true; err = ""; appScope.launch { try { meetingNotes(n.id) } catch (e: Exception) { err = Claude.message(e) } finally { busy = false } } }; Err(err) } }

// ---------- Jobs and interviews ----------
private fun profile() = Store.get("jprofile")?.s("text") ?: ""
private fun jobClean(r: JSONObject): JSONObject { val o = JSONObject(); fun x(s: String) = s.replace(Regex("\\s*—\\s*"), ", ").replace("\r", "")
    listOf("company", "role", "location", "pay", "applyHow", "to", "subject", "caseStudy").forEach { o.put(it, r.s(it).trim().take(300)) }; o.put("body", x(r.s("body").trim()).take(8000)); if (!Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(o.s("to"))) o.put("to", ""); o.put("flags", ja(r.strs("flags").take(8))); o.put("answers", ja(r.list("answers").filter { it.s("a").isNotEmpty() }.take(15).map { jo("q" to it.s("q"), "a" to x(it.s("a"))) })); if (o.s("body").isEmpty()) throw ApiError("empty", "Claude didn’t return an email. Try again."); return o }
fun jobStatus(j: JSONObject, s: String) { j.put("status", s); val n = System.currentTimeMillis(); if (s != "draft" && s != "skipped" && j.l("appliedAt") == 0L) j.put("appliedAt", n); if (s in listOf("interview", "offer", "rejected") && j.l("heardAt") == 0L) j.put("heardAt", n); Store.touch(j) }
@Composable fun JobsScreen() { Store.rev; var post by rememberState(""); var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; var f by rememberSaveable { mutableStateOf("all") }; var prof by remember { mutableStateOf(false) }; Page("Jobs", "Paste a job post and get a ready-to-send email.", actions = { Btn("My profile") { prof = true } }) { one { NeedKey() }; one { CardBox { Input(post, { post = it }, "Paste the job post", lines = 4); if (busy) Spin("Writing the email…") else Btn("Write my application", Modifier.fillMaxWidth(), true, post.isNotBlank() && Claude.ready) { if (profile().isBlank()) prof = true else { busy = true; err = ""; val p = post; appScope.launch { try { val r = jobClean(Claude.json(Claude.prompt("job", "PROFILE" to profile().take(30000), "POST" to p.take(20000)), 6000)); val j = Store.create("kind" to "job", "title" to listOf(r.s("role"), r.s("company")).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Job application" }, "status" to "draft", "post" to p, "qs" to "", "aiBody" to r.s("body"), *r.keys().asSequence().map { it to r.get(it) }.toList().toTypedArray()); post = ""; Nav.go("job:" + j.id) } catch (e: Exception) { err = Claude.message(e) } finally { busy = false } } } }; Err(err) } }
        val all = live("job").sortedByDescending { it.l("created") }; one { Choices(listOf("all" to "All ${all.size}") + JSTAT.map { (k, l) -> k to "$l ${all.count { it.s("status").ifEmpty { "draft" } == k }}" }, f) { f = it } }; rows(all.filter { f == "all" || it.s("status").ifEmpty { "draft" } == f }, "No applications here.") { j -> val late = j.s("status") == "applied" && System.currentTimeMillis() - j.l("appliedAt") > 14 * 86400000L; Line(j.s("company").ifEmpty { j.title }, listOf(j.s("role"), j.s("location"), j.s("pay")).filter { it.isNotEmpty() }.joinToString(" · "), end = { Chip(if (late) "Waiting 14+ days" else JSTAT[j.s("status").ifEmpty { "draft" }] ?: "", if (late) C.orange else C.accent) }) { Nav.go("job:" + j.id) } } }
    if (prof) Sheet({ prof = false }) { Text("My profile", fontSize = 20.sp, fontWeight = FontWeight.Bold); Hint("CV, case studies and rules. Emails and interview answers only use facts from here."); Saved("prof", profile(), "Profile", lines = 12) { v -> val x = fixed("jprofile", "jsettings", "from" to ""); x.put("text", v); Store.touch(x) } } }
@Composable fun JobScreen(id: String) { Store.rev; val j = Store.get(id); val c = LocalContext.current; if (j == null) { Page("Job") { one { Empty("This job was deleted.") } }; return }; var ask by rememberState(""); var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; val st = j.s("status").ifEmpty { "draft" }
    fun sent() { if (st == "draft") { j.put("sentBody", j.s("body")).put("sentAt", System.currentTimeMillis()); jobStatus(j, "applied") } }
    Page(j.s("company").ifEmpty { "Job" }, listOf(j.s("role"), j.s("location"), j.s("pay")).filter { it.isNotEmpty() }.joinToString(" · ")) { one { Pick("Status", st, JSTAT.toList()) { jobStatus(j, it) } }; j.strs("flags").forEach { x -> one("f$x") { Hint("⚠ $x", color = C.orange) } }; if (j.s("applyHow").isNotEmpty()) one { Hint("How to apply: " + j.s("applyHow")) }; if (j.s("caseStudy").isNotEmpty()) one { Hint("Attach: " + j.s("caseStudy")) }
        listOf("to" to "To", "subject" to "Subject").forEach { (k, l) -> one(k) { Saved("$id-$k", j.s(k), l) { v -> Store.edit(id) { put(k, v) } } } }; one("body") { Saved("$id-body-${j.s("aiBody").hashCode()}", j.s("body"), "Email", lines = 10) { v -> Store.edit(id) { put("body", v) } } }; one("send") { Wrap { Btn("Open in email", primary = true) { mail(c, j.s("to"), j.s("subject"), j.s("body")); sent() }; Btn("Copy") { copy(c, j.s("body")) } } }; if (j.optJSONObject("cv") != null) one { Hint("A tailored CV is attached to this job. Open it on the PC.") }
        one("rev") { CardBox { Input(ask, { ask = it }, "Ask for a change, e.g. make it shorter", lines = 2); if (busy) Spin("Rewriting…") else Btn("Rewrite", on = ask.isNotBlank() && Claude.ready) { busy = true; err = ""; appScope.launch { try { val r = jobClean(Claude.json(Claude.prompt("jobRevise", "PROFILE" to profile().take(30000), "POST" to j.s("post").take(20000), "ASK" to ask, "PREV" to jo("to" to j.s("to"), "subject" to j.s("subject"), "body" to j.s("body"), "answers" to j.list("answers")).toString()), 6000)); Store.edit(id) { put("body", r.s("body")); put("aiBody", r.s("body")); if (r.s("subject").isNotEmpty()) put("subject", r.s("subject")); put("flags", ja(r.strs("flags"))) }; ask = "" } catch (e: Exception) { err = Claude.message(e) } finally { busy = false } } }; Err(err) } }
        j.list("answers").forEach { a -> one("a" + a.s("q")) { CardBox(onClick = { copy(c, a.s("a")) }) { Bold(a.s("q")); Text(a.s("a"), fontSize = 14.sp) } } }; one { Btn("Prepare for this interview") { val s = fixed("ivsess", "ivsession", "notes" to "", "log" to emptyList<Any>()); s.put("job", id); Store.touch(s); Nav.go("interview") } }; one("post") { CardBox { Bold("Job post"); Hint(j.s("post").take(6000)) } }; one { Delete { Nav.back(); Store.remove(id) } } } }
@Composable fun InterviewScreen() { Store.rev; val s = Store.get("ivsess") ?: JSONObject(); val j = Store.get(s.s("job")); var busy by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; fun ses() = fixed("ivsess", "ivsession", "job" to "", "notes" to "", "log" to emptyList<Any>())
    fun x(t: String) = t.replace(Regex("\\s*—\\s*"), ", ")
    fun context(): String = "CANDIDATE PROFILE (this is you; use only these facts):\n\"\"\"\n${profile().take(24000)}\n\"\"\"\n" + (if (j != null) "THE JOB YOU'RE INTERVIEWING FOR: ${j.title}\nJOB POST:\n\"\"\"\n${j.s("post").take(8000)}\n\"\"\"" else "(No specific job selected.)") + if (s.s("notes").isNotEmpty()) "\nNOTES ABOUT THIS INTERVIEW: ${s.s("notes").take(2000)}" else ""
    fun go(k: String, f: suspend () -> Unit) { if (busy.isNotEmpty()) return; if (profile().isBlank()) { err = "Add your profile on the Jobs page first, so answers use your real experience."; return }; busy = k; err = ""; appScope.launch { try { f() } catch (e: Exception) { err = Claude.message(e) } finally { busy = "" } } }
    fun answer(q: String) = go("ask") { val rec = s.list("log").take(5).joinToString("\n") { "Q: ${it.s("cue")}\nA: ${it.s("say")}" }; val r = Claude.json(context() + (if (rec.isNotEmpty()) "\nEARLIER IN THIS INTERVIEW (don't repeat the same example unless asked):\n$rec\n" else "") + "\nHe is preparing for an interview. He typed a few words describing a question: \"${q.take(500)}\"\nWork out the real question, then give him what to say.\n- \"q\": the question as the interviewer most likely asks it (one line).\n- \"say\": first person, natural spoken English: 2 to 4 short sentences (max 70 words), confident and specific, with one concrete number or example from his profile when it helps. No em dashes. Use only facts from his profile; if he lacks something, answer honestly and pivot to the closest real experience.\n- \"points\": 2 or 3 very short reminders, each under 8 words.\nReply with JSON only: {\"q\":\"\",\"say\":\"\",\"points\":[\"\"]}", 700, Claude.FAST); if (r.s("say").isEmpty()) throw ApiError("empty", "No answer came back. Try again."); val o = ses(); o.put("log", ja((listOf(jo("id" to uid(), "cue" to q, "at" to System.currentTimeMillis(), "q" to r.s("q"), "say" to x(r.s("say")), "points" to r.strs("points").take(4))) + o.list("log")).take(60))); Store.touch(o) }
    Page("Interview prep", "Short answers in your voice, from your own profile.") { one { NeedKey() }; one { Pick("Job", s.s("job"), listOf("" to "No specific job") + live("job").sortedByDescending { it.l("created") }.take(40).map { it.id to it.title }) { v -> val o = ses(); o.put("job", v); Store.touch(o) } }; one { AddBox("A question, in a few words", "Answer", busy.isNotEmpty() || !Claude.ready) { answer(it) } }; one { Choices(listOf("Tell me about yourself", "Why are you leaving?", "Biggest SEO win", "Salary expectation", "Your weakness", "Questions for us?").map { it to it }, "") { answer(it) } }; if (busy == "ask") one { Spin("Thinking…") }; if (err.isNotEmpty()) one { Err(err) }
        s.list("log").take(20).forEach { l -> one(l.id) { CardBox { Hint(l.s("q").ifEmpty { l.s("cue") }); Text(l.s("say"), fontSize = 17.sp, lineHeight = 25.sp); Wrap { l.strs("points").forEach { Chip(it, C.accent) } } } } }
        head("Cheat sheet"); one { if (busy == "prep") Spin("Writing your cheat sheet…") else Btn(if (s.optJSONObject("prep") == null) "Make a cheat sheet" else "Make it again", on = Claude.ready) { go("prep") { val r = Claude.json(Claude.prompt("interview", "CONTEXT" to context()), 5000); val o = ses(); o.put("prep", jo("pitch" to x(r.s("pitch")), "questions" to r.list("questions").take(12).map { jo("q" to it.s("q"), "a" to x(it.s("a"))) }, "story" to r.strs("story").map(::x), "ask" to r.strs("ask").map(::x), "watch" to r.strs("watch").map(::x), "for" to s.s("job"), "at" to System.currentTimeMillis())); Store.touch(o) } } }
        s.optJSONObject("prep")?.let { p -> one { CardBox { Bold("About yourself"); Text(p.s("pitch"), fontSize = 15.sp); Bold("Your story"); p.strs("story").forEach { Hint("• $it", color = C.text) }; Bold("Ask them"); p.strs("ask").forEach { Hint("• $it", color = C.text) }; if (p.strs("watch").isNotEmpty()) { Bold("Be careful with"); p.strs("watch").forEach { Hint("• $it", color = C.orange) } } } }; p.list("questions").forEachIndexed { i, q -> one("pq$i") { CardBox { Bold(q.s("q")); Text(q.s("a"), fontSize = 15.sp) } } } } } }

// ---------- Calendar ----------
@Composable fun CalendarScreen() { Store.rev; val c = LocalContext.current; var d by rememberSaveable { mutableStateOf(today()) }; var sel by remember { mutableStateOf<Ev?>(null) }; var edit by remember { mutableStateOf<Ev?>(null) }; var new by remember { mutableStateOf(false) }; var acc by remember { mutableStateOf(false) }; var conv by remember { mutableStateOf(false) }; val wait = Cal.signing; var note by remember { mutableStateOf("") }
    fun connect() { note = ""; appScope.launch { val m = Cal.signIn { openUrl(c, it.toString()) }; note = m; if (m.isEmpty()) return@launch; if (m.startsWith("Connected")) Nav.say(m) else Cal.error = m } }
    LaunchedEffect(d) { val t = today(); if (d < addDays(t, -7) || d > addDays(t, 28)) Cal.load(addDays(d, -7), addDays(t, 21)) else if (Cal.events.none { dayOf(it.start) >= t }) Cal.load() }
    Page("Calendar", actions = { IconBtn(Icons.Outlined.Schedule, "Time converter") { conv = true }; IconBtn(Icons.Outlined.Refresh, "Refresh") { appScope.launch { Cal.load(minOf(addDays(d, -7), addDays(today(), -7)), maxOf(addDays(d, 21), addDays(today(), 35))) } }; IconBtn(Icons.Outlined.ManageAccounts, "Accounts") { acc = true }; IconBtn(Icons.Outlined.Add, "New event", C.accent, Cal.writable().isNotEmpty()) { new = true } }) {
        if (Cal.accounts.isEmpty()) one { CardBox { Bold("Connect Google Calendar"); Hint("Sign-in opens in your browser, on the Second Brain site, then comes back here."); if (wait) Spin("Waiting for you to finish in the browser…") else Btn("Connect", primary = true) { connect() } } }; if (Cal.error.isNotEmpty()) one { Err(Cal.error) }; one { DayNav(d) { d = it } }; if (Cal.accounts.isNotEmpty()) one { Line(if (Cal.accounts.size == 1) "1 Google account" else "${Cal.accounts.size} Google accounts", Cal.accounts.joinToString(", ") { it.s("email") }, icon = Icons.Outlined.ManageAccounts, end = { Btn("Add") { acc = true; connect() } }) { acc = true } }
        one { val w = weekStart(d); Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (0..6).forEach { i -> val x = addDays(w, i); val on = x == d; Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) C.accent else if (x == today()) C.accent.copy(alpha = .15f) else C.card).clickable { d = x }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text(DOW[(i + 1) % 7].take(1), fontSize = 12.sp, color = if (on) Color.White else C.muted); Text(x.takeLast(2).trimStart('0'), fontWeight = FontWeight.SemiBold, color = if (on) Color.White else C.text); Text(if (Cal.on(x).any { it.me != "declined" }) "•" else " ", fontSize = 12.sp, color = if (on) Color.White else C.accent) } } } }; if (Cal.busy) one { Spin("Updating…") }
        val ev = Cal.on(d); (0..2).forEach { o -> val x = addDays(d, o); val l = if (o == 0) ev else Cal.on(x); if (o == 0 || l.isNotEmpty()) { head(if (x == today() || o > 0) fmtDate(x) else longDate(x)); if (l.isEmpty()) one { Empty("Nothing scheduled.") }; l.forEach { e -> one(e.key + o) { Line(e.title, (if (e.allDay) "All day" else fmtClock(hmOf(e.start)) + " – " + fmtClock(hmOf(e.end))) + (if (e.me == "declined") " · declined" else if (e.me == "needsAction") " · not answered" else ""), C.hex(e.color), end = { if (e.meet.isNotEmpty() && e.end > System.currentTimeMillis()) Btn("Join") { openUrl(c, e.meet) } }) { sel = e } } } } }
        val td = live("todo").filter { it.s("status") != "done" && it.s("due") == d } ; if (td.isNotEmpty()) { head("Personal", td.size); rows(td, "") { TodoLine(it) } }; val tk = openTasks().filter { it.s("due") == d }; if (tk.isNotEmpty()) { head("Tasks due", tk.size); rows(tk, "") { TaskLine(it) } } }
    sel?.let { e -> Sheet({ sel = null }) { var err by remember { mutableStateOf("") }; var b by remember { mutableStateOf(false) }; fun go(f: suspend () -> Unit) { b = true; appScope.launch { try { f(); sel = null } catch (x: Exception) { err = Claude.message(x) } finally { b = false } } }; Text(e.title, fontSize = 20.sp, fontWeight = FontWeight.Bold); Hint(shortDate(dayOf(e.start)) + (if (e.allDay) "" else " · " + fmtClock(hmOf(e.start)) + " – " + fmtClock(hmOf(e.end))) + " · " + e.cal); if (e.loc.isNotEmpty()) Text(e.loc, fontSize = 14.sp); if (e.meet.isNotEmpty()) Btn("Join", Modifier.fillMaxWidth(), true) { openUrl(c, e.meet) }
        if (e.me.isNotEmpty()) { Hint("Going? This tells the organiser."); Wrap { listOf("accepted" to "Yes", "tentative" to "Maybe", "declined" to "No").forEach { (k, l) -> Choice(l, e.me == k) { if (!b) go { Cal.reply(e, k) } } } } }; if (e.people.isNotEmpty()) Hint(e.people.joinToString(", ")); if (e.desc.isNotEmpty()) Text(e.desc, fontSize = 14.sp); if (b) Spin("Saving…"); Err(err); Wrap { if (e.editable) Btn("Edit") { edit = e; sel = null }; if (e.link.isNotEmpty()) Btn("Open in Google") { openUrl(c, e.link) }; if (e.editable) Delete { go { Cal.delete(e) } } } } }
    if (new || edit != null) EventSheet(edit, d) { new = false; edit = null }
    if (conv) TimeConverterSheet { conv = false }
    if (acc) Sheet({ acc = false }) { Text("Accounts", fontSize = 20.sp, fontWeight = FontWeight.Bold); Cal.accounts.forEach { a -> CardBox { Bold(a.s("email")); if (a.s("rt").isEmpty()) Hint("Needs reconnecting", color = C.red); a.list("calendars").forEach { x -> Switchy(x.s("name"), on = x.b("on")) { Cal.toggle(a.s("email"), x.id) } }; Delete("Remove from this phone") { Cal.disconnect(a.s("email")) } } }; if (wait) { Spin("Waiting for you to finish in the browser…"); Hint("On Google’s page, pick the other account, or tap “Use another account”. Then come back here.") } else if (note.startsWith("Connected")) Hint(note, color = C.green) else Err(note); Btn(if (wait) "Open the sign-in page again" else "Add a Google account", Modifier.fillMaxWidth(), true) { connect() }; Btn("Update calendar") { acc = false; appScope.launch { Cal.load() } } } }
@Composable fun EventSheet(e: Ev?, d0: String, close: () -> Unit) = Sheet(close) { var t by remember { mutableStateOf(e?.title ?: "") }; var d by remember { mutableStateOf(if (e != null) dayOf(e.start) else d0) }; var a by remember { mutableStateOf(if (e != null) hmOf(e.start) else pad(minOf(nowMin() / 60 + 1, 22)) + ":00") }; var b by remember { mutableStateOf(if (e != null) hmOf(e.end) else pad(minOf(nowMin() / 60 + 2, 23)) + ":00") }; var loc by remember { mutableStateOf(e?.loc ?: "") }; var desc by remember { mutableStateOf("") }; var g by remember { mutableStateOf("") }; var meet by remember { mutableStateOf(false) }; val w = Cal.writable(); var cal by remember { mutableStateOf(if (e != null) e.acc + "|" + e.calId else w.firstOrNull { it.second.b("primary") }?.let { it.first + "|" + it.second.id } ?: w.firstOrNull()?.let { it.first + "|" + it.second.id } ?: "") }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }
    Text(if (e == null) "New event" else "Edit event", fontSize = 20.sp, fontWeight = FontWeight.Bold); Input(t, { t = it }, "Title"); DateBox("Day", d, clear = false) { d = it }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TimeBox("Start", a, Modifier.weight(1f), false) { a = it }; TimeBox("End", b, Modifier.weight(1f), false) { b = it } }; Input(loc, { loc = it }, "Place or link"); val guests = g.split(Regex("[,;\\s]+")).filter { it.contains("@") }
    if (e == null) { Pick("Calendar", cal, w.map { (m, c) -> m + "|" + c.id to "${c.s("name")} ($m)" }) { cal = it }; Input(g, { g = it }, "Guests, by email"); if (guests.isNotEmpty()) Hint("Google will email an invitation to ${guests.size} guest${if (guests.size == 1) "" else "s"}."); Switchy("Add a Google Meet link", on = meet) { meet = it }; Input(desc, { desc = it }, "Description", lines = 2) } else if (e.people.isNotEmpty()) Hint("Google will tell the guests about the change.")
    if (b <= a) Hint("The end is before the start.", color = C.red); Err(err); if (busy) Spin("Saving…") else Btn("Save", Modifier.fillMaxWidth(), true, t.isNotBlank() && b > a && cal.isNotEmpty()) { busy = true; appScope.launch { try { Cal.saveEvent(e, cal.substringBefore("|"), cal.substringAfter("|"), t.trim(), atMs(d, a), atMs(d, b), loc, desc, guests, meet); close(); Nav.say("Saved to Google Calendar") } catch (x: Exception) { err = Claude.message(x) } finally { busy = false } } } }

// ---------- Reminders and settings ----------
@Composable fun RemindersScreen() { Store.rev; val c = LocalContext.current; var on by remember { mutableStateOf(Reminders.enabled) }; var no by remember { mutableStateOf(false) }; val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok -> no = !ok; if (ok) { Reminders.enabled = true; on = true } }
    fun turn(v: Boolean) { if (v && android.os.Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) ask.launch("android.permission.POST_NOTIFICATIONS") else { Reminders.enabled = v; on = v } }
    Page("Reminders") { val s = nset(); fun set(g: String, k: String, v: Any) = nsetEdit { o(g).put(k, v) }
    one { CardBox { Switchy("Reminders on this phone", "Set on the phone itself, so they arrive without internet.", on, ::turn); if (no) Err("Notifications are blocked. Allow them in the phone’s settings for Second Brain."); if (on) Btn("Send a test") { Reminders.test() }; Hint("If the website also sends reminders to this phone, you’ll get each one twice. Turn them off there: Notifications → Turn off.") } }
        one { CardBox { Switchy("Namaz", on = s.o("namaz").b("on")) { set("namaz", "on", it) }; Pick("How early", s.o("namaz").n("lead").toInt().toString(), listOf(0, 5, 10, 15, 20, 30).map { "$it" to if (it == 0) "At jamaat time" else "$it minutes before" }) { set("namaz", "lead", it.toInt()) }; if (jamaat().isEmpty()) Hint("Set your jamaat times on the Namaz page first.", color = C.orange) } }
        one { CardBox { Switchy("Meetings", on = s.o("meet").b("on")) { set("meet", "on", it) }; Pick("How early", s.o("meet").n("lead").toInt().toString(), listOf(0, 1, 2, 3, 5, 10, 15).map { "$it" to if (it == 0) "Only when it starts" else "$it minutes before" }) { set("meet", "lead", it.toInt()) }; Switchy("Also when it starts", on = s.o("meet").b("start")) { set("meet", "start", it) } } }
        one { CardBox { Switchy("Study", "Once a day while a quiz or assignment is open.", s.o("study").b("on")) { set("study", "on", it) }; TimeBox("Time", s.o("study").s("at"), clear = false) { set("study", "at", it) } } }; one { CardBox { Switchy("Food log", "End-of-day check-in to log your meals.", s.o("food").b("on")) { set("food", "on", it) }; TimeBox("Time", s.o("food").s("at"), clear = false) { set("food", "at", it) } } }; one { CardBox { Switchy("Work check-ins", "Your sign-in and sign-out messages. Edit them on the PC.", s.o("office").b("on")) { set("office", "on", it) }; s.list("checks").forEach { Hint("${fmtClock(it.s("at"))} · ${it.s("name")} · ${it.s("msg")}") } } }
        if (on) { val p = Reminders.plan(); head("Next"); if (p.isEmpty()) one { Empty("Nothing in the next 3 days.") }; p.take(8).forEach { r -> one(r.id) { Line(r.title, fmtDate(dayOf(r.at)) + " " + fmtClock(hmOf(r.at)) + " · " + r.body) } } } } }
@Composable fun SettingsScreen() { Store.rev; Claude.mcpRev; val c = LocalContext.current; var code by remember { mutableStateOf("") }; var key by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; var on by remember { mutableStateOf(Sync.on) }; var r by remember { mutableIntStateOf(0) }; var addMcp by remember { mutableStateOf(false) }; val save = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { u -> if (u != null) runCatching { c.contentResolver.openOutputStream(u)!!.use { it.write(Store.backup().toByteArray()) } }.onSuccess { Nav.say("Backup saved") }.onFailure { Nav.say("Couldn’t save the backup") } }
    Page("Settings and sync") { r
        one { CardBox { Bold("Appearance"); Choices(listOf("" to "Auto", "light" to "Light", "dark" to "Dark"), C.mode) { C.saveTheme(it) } } }
        one { CardBox { Bold("Sync"); if (on) { Hint(if (Sync.busy) "Syncing…" else if (Sync.error.isNotEmpty()) Sync.error else if (Sync.last > 0) "Up to date at ${fmtClock(hmOf(Sync.last))} · ${Store.items.size} items" else "Connected", color = if (Sync.error.isNotEmpty()) C.red else C.muted); Wrap { Btn("Sync now", primary = true, on = !Sync.busy) { appScope.launch { Sync.run() } }; Delete("Disconnect this phone") { Sync.disconnect(); on = false } }; Hint("Disconnecting keeps what’s on this phone and on your PC.") }
            else { Hint("On your PC, open Settings, find Sync between devices and copy the sync code. Everything is encrypted before it leaves this phone."); Input(code, { code = it }, "Sync code", secret = true); if (busy) Spin("Checking the code and downloading…") else Btn("Connect", Modifier.fillMaxWidth(), true, code.isNotBlank()) { busy = true; err = ""; appScope.launch { try { err = Sync.connect(code); on = Sync.on; if (on) { code = ""; if (err.isEmpty()) Nav.say("Connected · ${Store.items.size} items") } } catch (e: Exception) { err = "Couldn’t connect. Try again." } finally { busy = false } } }; Err(err) } } }
        one { CardBox { Bold("Claude"); Hint(if (Claude.ready) "Your API key is on this phone." else "Your key arrives with sync, or paste one here. It’s stored only on this phone."); Pick("Model", Claude.model, Claude.MODELS.let { l -> if (l.any { it.first == Claude.model }) l else l + (Claude.model to Claude.model) }) { Secrets["am"] = it; r++ }; Input(key, { key = it }, "API key", secret = true); Wrap { Btn("Save key", on = key.isNotBlank()) { Secrets["ak"] = key.trim(); key = ""; r++; Nav.say("Key saved") }; if (Claude.ready) Delete("Remove key") { Secrets["ak"] = ""; r++ } }
            HorizontalDivider(color = C.line)
            Bold("Custom instructions")
            Hint("Followed in every Claude reply (synced with PC).")
            Saved("cmem-instr", Claude.customInstructions(), "How should Claude talk and work with you?", lines = 4) { Claude.saveCustomInstructions(it) }
            HorizontalDivider(color = C.line)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Bold("External MCP connectors"); Hint("Connect remote HTTPS MCP servers (GitHub, Notion, Linear…).") }; Btn("Add") { addMcp = true } }
            val mcps = Claude.mcpList()
            mcps.forEach { s ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(!s.has("on") || s.b("on"), { v -> Claude.saveMcpList(mcps.map { if (it.id == s.id) JSONObject(it.toString()).put("on", v) else it }) })
                    Column(Modifier.weight(1f)) { Bold(s.s("name").ifEmpty { "MCP" }); Hint(s.s("url")) }
                    IconBtn(Icons.Outlined.Close, "Remove connector", C.muted) { Claude.saveMcpList(mcps.filter { it.id != s.id }) }
                }
            }
            val mem = Store.get("cmem")?.list("list").orEmpty(); if (mem.isNotEmpty()) { HorizontalDivider(color = C.line); Bold("What Claude remembers"); mem.forEach { m -> Row(verticalAlignment = Alignment.CenterVertically) { Hint(m.s("text"), Modifier.weight(1f), C.text); IconBtn(Icons.Outlined.Close, "Forget", C.muted) { Store.edit("cmem") { put("list", ja(list("list").filter { it.id != m.id })) } } } } } } }
        one { CardBox { Bold("Backup"); Hint("Saves your notes, tasks and habits to a file, in the same format the PC app uses."); Btn("Save a backup") { save.launch("second-brain-backup-${today()}.json") }; if (Store.damaged) Err("The saved data couldn’t be read when the app opened. A copy was kept; connect sync to bring everything back.") } }; one { Line("Reminders", "Namaz, meetings, food, to-dos and study", icon = Icons.Outlined.Notifications) { Nav.go("reminders") } }; one { if (Update.found != null) UpdateCard() else CardBox { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Bold("App version ${Update.current}"); Hint("New versions show up here and on Home.") }; Btn("Check for updates") { appScope.launch { Nav.say(Update.check(true)) } } } } } }
    if (addMcp) Sheet({ addMcp = false }) {
        var name by remember { mutableStateOf("") }; var url by remember { mutableStateOf("") }; var token by remember { mutableStateOf("") }; var mErr by remember { mutableStateOf("") }
        Text("Add MCP connector", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Hint("Stored encrypted on this phone only.")
        Input(name, { name = it }, "Name (e.g. Notion, Linear)")
        Input(url, { url = it; mErr = "" }, "Server URL (https://…)")
        Input(token, { token = it }, "Bearer token (optional)", secret = true)
        Err(mErr)
        Btn("Save connector", Modifier.fillMaxWidth(), true, name.isNotBlank() && url.isNotBlank()) {
            val u = url.trim()
            if (!u.startsWith("https://", true)) { mErr = "URL must start with https://" }
            else {
                Claude.saveMcpList(Claude.mcpList() + jo("id" to uid(), "name" to name.trim().take(40), "url" to u, "token" to token.trim(), "on" to true))
                addMcp = false; Nav.say("MCP connector added")
            }
        }
    }
}
