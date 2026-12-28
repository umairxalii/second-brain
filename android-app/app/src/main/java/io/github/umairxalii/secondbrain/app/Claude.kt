package io.github.umairxalii.secondbrain.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

data class StreamResult(
    val text: String,
    val stopReason: String,
    val sources: List<JSONObject> = emptyList(),
    val toolsUsed: List<String> = emptyList(),
    val cited: List<String> = emptyList()
) {
    /** The pages the answer really used come first; at most [n] of them. */
    fun top(n: Int) = sources.sortedByDescending { it.s("url") in cited }.take(n)
}

class WebAnswer(val data: JSONObject, val sources: List<JSONObject>, val searched: Boolean)

data class ToolSpec(
    val tools: List<JSONObject>,
    val mcpServers: List<JSONObject>,
    val betas: List<String>
)

object Claude {
    // the same choices as the PC app's Settings
    val MODELS = listOf("claude-sonnet-5-5" to "Sonnet 5.5 (balanced)", "claude-haiku-5-5" to "Haiku 5.5 (fastest)", "claude-opus-5-5" to "Opus 5.5 (most capable)")
    const val FAST = "claude-haiku-5-5"
    private lateinit var ctx: Context
    private val prefs get() = ctx.getSharedPreferences("claude", Context.MODE_PRIVATE)
    var url = "https://api.anthropic.com/v1/messages"
    var webOn by mutableStateOf(true); private set
    var brainDefault by mutableStateOf(true); private set
    var mcpOn by mutableStateOf(true); private set
    var mcpRev by mutableStateOf(0); private set

    fun init(c: Context) {
        ctx = c.applicationContext
        webOn = prefs.getBoolean("web", true)
        brainDefault = prefs.getBoolean("brain", true)
        mcpOn = prefs.getBoolean("mcp", true)
        Iv.init(prefs); Hire.init(prefs)
    }
    fun setWeb(on: Boolean) { webOn = on; if (::ctx.isInitialized) prefs.edit().putBoolean("web", on).apply() }
    fun saveBrainDefault(on: Boolean) { brainDefault = on; if (::ctx.isInitialized) prefs.edit().putBoolean("brain", on).apply() }
    fun setMcp(on: Boolean) { mcpOn = on; if (::ctx.isInitialized) prefs.edit().putBoolean("mcp", on).apply() }

    val ready get() = Secrets["ak"].isNotEmpty()
    val model get() = Secrets["am"].ifEmpty { MODELS[0].first }
    fun prompt(name: String, vararg v: Pair<String, String>): String { val m = v.toMap(); return Regex("\\{\\{(\\w+)\\}\\}").replace(ctx.assets.open("prompts/$name.txt").bufferedReader().readText()) { m[it.groupValues[1]] ?: "" } }

    // ---------- External Remote MCP servers (stored encrypted on this phone) ----------
    fun mcpCleanName(s: String) = s.lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-').take(40).ifEmpty { "mcp" }
    fun mcpList(): List<JSONObject> = runCatching { JSONArray(Secrets["mcp"].ifEmpty { "[]" }).objs().filter { it.s("url").isNotEmpty() } }.getOrDefault(emptyList())
    fun saveMcpList(list: List<JSONObject>) { Secrets["mcp"] = ja(list).toString(); mcpRev++ }
    fun mcpEnabled(): List<JSONObject> {
        val seen = HashSet<String>()
        return mcpList().filter { !it.has("on") || it.b("on") }.filter { it.s("url").trim().startsWith("https://", true) }.mapIndexed { i, s ->
            var n = mcpCleanName(s.s("name").ifEmpty { "server" })
            if (!seen.add(n)) { n = n.take(36) + "-" + (i + 1); seen.add(n) }
            jo("id" to s.id, "label" to s.s("name").ifEmpty { n }, "name" to n, "url" to s.s("url").trim(), "token" to s.s("token").trim())
        }
    }
    fun buildTools(web: Boolean = false, mcp: Boolean = false): ToolSpec {
        val tools = ArrayList<JSONObject>()
        val servers = ArrayList<JSONObject>()
        val betas = ArrayList<String>()
        if (web) {
            tools += jo("type" to "web_search_20250305", "name" to "web_search", "max_uses" to 5)
            tools += jo("type" to "web_fetch_20250910", "name" to "web_fetch", "max_uses" to 5)
            betas += "web-fetch-2025-09-10"
        }
        if (mcp) {
            val ms = mcpEnabled()
            if (ms.isNotEmpty()) {
                betas += "mcp-client-2025-11-20"
                ms.forEach { s ->
                    val srv = jo("type" to "url", "url" to s.s("url"), "name" to s.s("name"))
                    if (s.s("token").isNotEmpty()) srv.put("authorization_token", s.s("token"))
                    servers += srv
                    tools += jo("type" to "mcp_toolset", "mcp_server_name" to s.s("name"))
                }
            }
        }
        return ToolSpec(tools, servers, betas)
    }

    private fun srcHost(u: String) = runCatching { URI(u).host?.removePrefix("www.") ?: u.take(40) }.getOrDefault(u.take(40))

    /** Streams a reply with optional Web Search/Fetch, MCP tools, live status & citations. */
    suspend fun streamEx(
        system: String,
        messages: JSONArray,
        maxTokens: Int = 8000,
        model: String = this.model,
        spec: ToolSpec? = null,
        extra: JSONObject? = null, // more request settings, such as effort
        cache: Boolean = false, // the same long instructions are sent again soon: cheaper and faster
        onStatus: suspend (String) -> Unit = {},
        onText: suspend (String) -> Unit = {}
    ): StreamResult {
        if (!ready) throw ApiError("no_key", "Add your Claude API key in Settings first.")
        val key = Secrets["ak"]
        return withContext(Dispatchers.IO) {
            suspend fun execute(s: ToolSpec?): StreamResult {
                val payload = jo("model" to model, "max_tokens" to maxTokens, "stream" to true, "system" to if (cache) ja(listOf(jo("type" to "text", "text" to system, "cache_control" to jo("type" to "ephemeral")))) else system).put("messages", messages)
                extra?.let { x -> x.keys().forEach { k -> payload.put(k, x.get(k)) } }
                if (s != null && s.tools.isNotEmpty()) payload.put("tools", ja(s.tools))
                if (s != null && s.mcpServers.isNotEmpty()) payload.put("mcp_servers", ja(s.mcpServers))
                val headers = LinkedHashMap<String, String>().apply {
                    put("content-type", "application/json")
                    put("x-api-key", key)
                    put("anthropic-version", "2023-06-01")
                    if (s != null && s.betas.isNotEmpty()) put("anthropic-beta", s.betas.joinToString(","))
                }
                val body = payload.toString().toByteArray()
                val c = Net.open(url, "POST", headers, 180000)
                val stop = coroutineContext.job.invokeOnCompletion(onCancelling = true) { if (it != null) Thread { runCatching { c.disconnect() } }.start() }
                try {
                    c.doOutput = true; c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) }
                    if (c.responseCode >= 400) {
                        val errBody = c.errorStream?.use { String(it.readBytes()) } ?: ""
                        val errMsg = runCatching { JSONObject(errBody).o("error").s("message") }.getOrDefault("")
                        if (c.responseCode == 400 && s != null && s.tools.any { it.s("name") == "web_fetch" } && Regex("web_fetch|web-fetch", RegexOption.IGNORE_CASE).containsMatchIn(errMsg)) {
                            val fallback = ToolSpec(s.tools.filter { it.s("name") != "web_fetch" }, s.mcpServers, s.betas.filter { it != "web-fetch-2025-09-10" })
                            stop.dispose(); c.disconnect()
                            return execute(fallback)
                        }
                        throw problem(c.responseCode, errBody)
                    }
                    val sb = StringBuilder(); var why = ""; var last = 0L
                    val sources = ArrayList<JSONObject>(); val cited = LinkedHashSet<String>(); val srcSeen = HashSet<String>()
                    val toolsUsed = ArrayList<String>(); val toolSeen = HashSet<String>()
                    fun addSrc(u: String, ti: String) {
                        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) return
                        if (sources.size >= 12 || !srcSeen.add(u)) return
                        sources += jo("url" to u, "title" to ti.trim().take(120).ifEmpty { srcHost(u) })
                    }
                    fun addTool(lbl: String) { if (lbl.isNotEmpty() && toolSeen.add(lbl)) toolsUsed += lbl }
                    suspend fun status(m: String) = withContext(Dispatchers.Main) { onStatus(m) }

                    c.inputStream.bufferedReader().use { r ->
                        while (true) {
                            val l = r.readLine() ?: break; ensureActive()
                            if (!l.startsWith("data:")) continue
                            val e = runCatching { JSONObject(l.substring(5)) }.getOrNull() ?: continue
                            when (e.s("type")) {
                                "content_block_start" -> {
                                    val b = e.o("content_block")
                                    when (b.s("type")) {
                                        "server_tool_use" -> when (b.s("name")) {
                                            "web_search" -> { addTool("Web search"); status("Searching the web…") }
                                            "web_fetch" -> { addTool("Web reader"); status("Reading web page…") }
                                            else -> { val nm = b.s("name").ifEmpty { "Tool" }; addTool(nm); status("Running $nm…") }
                                        }
                                        "mcp_tool_use" -> {
                                            val lbl = (if (b.s("server_name").isNotEmpty()) b.s("server_name") + ": " else "") + b.s("name").ifEmpty { "tool" }
                                            addTool(lbl); status("Using $lbl…")
                                        }
                                        "web_search_tool_result" -> {
                                            b.list("content").forEach { x -> if (x.s("type") == "web_search_result" && x.s("url").isNotEmpty()) addSrc(x.s("url"), x.s("title")) }
                                            status("Reading search results…")
                                        }
                                        "web_fetch_tool_result" -> {
                                            val fc = b.o("content"); val u = fc.s("url")
                                            if (u.isNotEmpty()) addSrc(u, fc.o("content").s("title").ifEmpty { u })
                                            status("Reading web page…")
                                        }
                                        "text" -> status("")
                                    }
                                }
                                "content_block_delta" -> {
                                    val d = e.o("delta")
                                    when (d.s("type")) {
                                        "text_delta" -> {
                                            sb.append(d.s("text"))
                                            if (System.currentTimeMillis() - last > 90) {
                                                last = System.currentTimeMillis(); val t = sb.toString()
                                                withContext(Dispatchers.Main) { onStatus(""); onText(t) }
                                            }
                                        }
                                        "citations_delta" -> {
                                            val ci = d.o("citation"); if (ci.s("url").isNotEmpty()) { addSrc(ci.s("url"), ci.s("title")); cited += ci.s("url") }
                                        }
                                    }
                                }
                                "message_delta" -> why = e.o("delta").s("stop_reason").ifEmpty { why }
                                "error" -> throw ApiError("api_error", "Claude: " + e.o("error").s("message"))
                            }
                        }
                    }
                    return StreamResult(sb.toString(), why, sources, toolsUsed, cited.toList())
                } catch (e: IOException) {
                    ensureActive(); throw ApiError("network", "Couldn’t reach Claude. Check your internet connection.")
                } finally { stop.dispose(); c.disconnect() }
            }
            execute(spec)
        }
    }

    /** Streams a reply. Returns the text and why it stopped. */
    suspend fun stream(system: String, messages: JSONArray, maxTokens: Int = 8000, model: String = this.model, onText: suspend (String) -> Unit = {}): Pair<String, String> {
        val r = streamEx(system, messages, maxTokens, model, onText = onText)
        return r.text to r.stopReason
    }

    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class) private fun kotlinx.coroutines.Job.invokeOnCompletion(onCancelling: Boolean, h: (Throwable?) -> Unit) = invokeOnCompletion(onCancelling, true, h)
    private fun problem(st: Int, b: String): ApiError { val m = runCatching { JSONObject(b).o("error").s("message") }.getOrDefault(""); return when { st == 401 || st == 403 -> ApiError("bad_key", "Your API key was rejected. Check it in Settings."); st == 429 -> ApiError("rate", "Too many requests. Try again in a minute."); st >= 500 -> ApiError("busy", "Claude is busy right now. Try again in a minute.")
        st == 400 && m.contains("credit", true) -> ApiError("credit", "Your API account has no credit. Add some in the Claude Console (Billing)."); else -> ApiError("api_error", "Claude API error: $m") } }
    fun loose(t0: String): Any { val t = t0.trim(); fun p(x: String) = runCatching { JSONTokener(x).nextValue() }.getOrNull()?.takeIf { it is JSONObject || it is JSONArray }
        p(t)?.let { return it }; Regex("```(?:json)?\\s*([\\s\\S]*?)```").find(t)?.let { p(it.groupValues[1])?.let { r -> return r } }
        val a = t.indexOfFirst { it == '{' || it == '[' }; val b = maxOf(t.lastIndexOf('}'), t.lastIndexOf(']')); if (a >= 0 && b > a) p(t.substring(a, b + 1))?.let { return it }; throw ApiError("invalid_json", "Claude’s answer couldn’t be read. Try again.") }
    suspend fun json(prompt: String, maxTokens: Int = 8000, model: String = this.model): JSONObject {
        val (t, why) = stream("Your reply is parsed by a program. Reply with only the JSON value requested, no other text.", ja(listOf(jo("role" to "user", "content" to memory() + prompt))), maxTokens, model)
        if (why == "max_tokens") throw ApiError("invalid_json", "Claude’s answer was cut off. Try again."); return loose(t).let { it as? JSONObject ?: jo("items" to null).put("items", it) } }
    /** One JSON answer that may research on the live web first. */
    suspend fun webJson(prompt: String, maxTokens: Int, onStatus: suspend (String) -> Unit = {}): WebAnswer {
        val b = buildTools(web = true); b.tools.forEach { t -> val search = t.s("name") == "web_search"; t.put("max_uses", if (search) 4 else 2); if (!search) t.put("max_content_tokens", 8000) }
        val r = streamEx("Your reply is parsed by a program. Research on the web first when asked to, then reply with only the JSON value requested, no other text.", ja(listOf(jo("role" to "user", "content" to memory() + prompt))), maxTokens, spec = b, onStatus = onStatus)
        if (r.stopReason == "refusal") throw ApiError("refused", "Claude declined this one. Try other words.")
        if (r.stopReason == "max_tokens" || r.stopReason == "pause_turn") throw ApiError("invalid_json", "Claude’s answer was cut off. Try again.")
        return WebAnswer(loose(r.text) as? JSONObject ?: throw ApiError("invalid_json", "Claude’s answer couldn’t be read. Try again."), r.top(4), r.sources.isNotEmpty())
    }
    /** Problems that trying again without the web won't fix. */
    fun fatal(e: Exception) = e is ApiError && e.code in setOf("no_key", "bad_key", "credit", "network", "rate")
    private val SCOPE = mapOf("all" to "Everywhere", "jobs" to "Job emails", "interview" to "Interviews")
    fun customInstructions(): String = Store.get("cmem")?.s("instr")?.trim() ?: ""
    fun saveCustomInstructions(text: String) { val m = fixed("cmem", "cmemory"); m.put("instr", text.trim().take(4000)); Store.touch(m) }
    fun memory(): String {
        val m = Store.get("cmem")
        val instr = m?.s("instr")?.trim().orEmpty()
        val l = m?.list("list").orEmpty()
        val sb = StringBuilder()
        if (instr.isNotEmpty()) sb.append("UMAIR'S CUSTOM INSTRUCTIONS (follow these in every reply):\n").append(instr).append("\n\n")
        if (l.isNotEmpty()) sb.append("THINGS UMAIR HAS ASKED YOU TO REMEMBER (follow these wherever they apply; the label in brackets says where):\n").append(l.joinToString("\n") { "- [${SCOPE[it.s("scope")] ?: "Everywhere"}] ${it.s("text")}" }).append("\n\n")
        return sb.toString()
    }
    fun remember(text: String, scope: String) { val t = text.replace(Regex("\\s+"), " ").trim().take(300); if (t.length < 3) return; val m = fixed("cmem", "cmemory"); val l = m.list("list"); if (l.any { it.s("text").equals(t, true) }) return; m.put("list", ja((l + jo("id" to uid(), "text" to t, "scope" to (if (scope in SCOPE) scope else "all"), "src" to "chat", "at" to System.currentTimeMillis())).takeLast(80))); Store.touch(m) }

    /** Keyword scorer matching PC/Web so My Claude pulls the most relevant Notes, Meetings & Resources. */
    private fun relevant(list: List<JSONObject>, query: String, limit: Int, mapFn: (JSONObject, Boolean) -> JSONObject): List<JSONObject> {
        val toks = query.lowercase().replace(Regex("[^a-z0-9]+"), " ").split(" ").filter { it.length > 2 }.toSet()
        return list.map { it ->
            val hay = (it.title + " " + it.s("body") + " " + it.s("tags") + " " + it.s("url")).lowercase()
            var s = if (it.b("pinned")) 2 else 0
            toks.forEach { w -> if (it.title.lowercase().contains(w)) s += 4 else if (hay.contains(w)) s += 1 }
            s to it
        }.sortedWith(compareByDescending<Pair<Int, JSONObject>> { it.first }.thenByDescending { it.second.l("updated") })
            .take(limit).map { (s, it) -> mapFn(it, s > 0) }
    }

    /** Full Second Brain snapshot: companies (+about), projects (+brief), tasks, relevant notes/meetings, resources, notebooks, plan, inbox, habits. */
    fun context(query: String = ""): String {
        val t = today(); val n = nowDT(); val j = jGet(t) ?: JSONObject(); val h = hGet(t)
        fun c(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { (k, v) -> if (v != null && v != "" && v != false) put(k, v) } }
        val notes = relevant(live("note"), query, 14) { x, hit ->
            val mt = x.optJSONObject("mt")
            val ex = if (hit || x.b("pinned")) {
                if (mt != null && mt.s("summary").isNotEmpty()) "Summary:\n" + mt.s("summary") + (if (mt.strs("decisions").isNotEmpty()) "\nDecisions: " + mt.strs("decisions").joinToString("; ") else "")
                else x.s("body").take(1800)
            } else x.s("body").take(220)
            c("id" to x.id, "title" to x.title, "type" to x.s("ntype").ifEmpty { "Note" }, "companyId" to coOf(x), "projectId" to x.s("project"), "pinned" to x.b("pinned"), "excerpt" to ex)
        }
        val resources = relevant(live("resource"), query, 20) { x, hit ->
            c("title" to x.title, "type" to x.s("rtype").ifEmpty { "Link" }, "url" to x.s("url"), "tags" to x.s("tags"), "companyId" to coOf(x), "projectId" to x.s("project"), "notes" to (if (hit) x.s("body").take(500) else ""))
        }
        val notebooks = live("notebook").sortedByDescending { it.l("updated") }.take(15).map { nb ->
            c("id" to nb.id, "title" to nb.title, "desc" to nb.s("desc"), "sources" to ja(nb.list("sources").map { it.s("name") }.take(10)))
        }
        val root = jo("today" to t, "weekday" to DOW[dow(n.toLocalDate())], "timeNow" to nowHM(),
            "companies" to companies().map { c("id" to it.id, "name" to it.title, "dailyHoursTarget" to it.s("dailyHours"), "role" to it.s("role"), "about" to it.s("body").take(400)) },
            "projects" to live("project").filter { it.s("status") != "done" }.map { c("id" to it.id, "name" to it.title, "companyId" to it.s("area"), "status" to it.s("status"), "site" to it.s("site"), "goal" to it.s("goal"), "brief" to it.s("body").take(500)) },
            "openTasks" to openTasks().sortedWith(taskOrder).take(150).map { c("id" to it.id, "title" to it.title, "companyId" to coOf(it), "projectId" to it.s("project"), "due" to it.s("due"), "priority" to it.s("priority"), "estHours" to it.s("est"), "status" to it.s("status"), "myDay" to it.s("myDay"), "lastUpdate" to it.list("updates").maxByOrNull { u -> u.s("date") }?.let { u -> u.s("date") + ": " + u.s("text").take(200) }) },
            "todayPlan" to c("blocks" to ja(j.list("blocks").map { c("start" to it.s("start"), "end" to it.s("end"), "companyId" to it.s("co"), "focus" to it.s("focus")) }), "log" to ja(j.list("log").map { c("what" to it.s("what"), "companyId" to rowCo(it), "hours" to it.n("hours")) }), "wins" to j.s("wins"), "blockers" to j.s("blockers"), "tomorrow" to j.s("tomorrow")),
            "inbox" to live("inbox").take(40).map { it.title },
            "habitsToday" to jo("prayers" to (h?.o("prayers") ?: JSONObject()), "quranPages" to (h?.o("quran")?.n("pages") ?: 0.0), "gym" to gymDone(h)),
            "foodToday" to jo("eaten" to h?.list("food").orEmpty().map { c("meal" to it.s("meal"), "name" to it.s("name"), "portion" to it.s("portion"), "kcal" to it.n("kcal")) }, "totals" to JSONObject(foodTotals(h) as Map<*, *>), "targets" to jo("kcal" to foodTarget("kcalTarget"), "protein" to foodTarget("proteinTarget"), "carbs" to foodTarget("carbsTarget"), "fat" to foodTarget("fatTarget"))),
            "jamaatTimes" to JSONObject(jamaat().associate { it.second to fmtClock(it.third) } as Map<*, *>))
        if (notes.isNotEmpty()) root.put("notes", ja(notes))
        if (resources.isNotEmpty()) root.put("resources", ja(resources))
        if (notebooks.isNotEmpty()) root.put("notebooks", ja(notebooks))
        return root.toString()
    }

    fun toolGuidance(web: Boolean, mcpCount: Int): String {
        val bits = ArrayList<String>()
        if (web) bits += "- Live Web Search & Web Fetch are ENABLED: use web_search for current information, news, docs, pricing, SEO updates, or anything beyond your training data, and use web_fetch to read specific URLs or live client pages he shares."
        if (mcpCount > 0) bits += "- $mcpCount external MCP connector${if (mcpCount > 1) "s are" else " is"} ENABLED: call their tools whenever he asks about external accounts, docs, repos, or services they cover."
        return if (bits.isEmpty()) "" else "Tools available right now:\n" + bits.joinToString("\n") + "\n\n"
    }

    fun chatSystem(query: String = "", web: Boolean = false, mcpCount: Int = 0) =
        memory() + prompt("chat", "CONTEXT" to context(query), "TOOLS" to toolGuidance(web, mcpCount))

    fun generalSystem(web: Boolean = false, mcpCount: Int = 0): String {
        val t = today(); val n = nowDT()
        return "${memory()}You are Claude, Umair's full personal AI assistant. Today is ${DOW[dow(n.toLocalDate())]} $t (${nowHM()}).\n" +
            "Answer any question freely — technical SEO, coding, writing, research, strategy, brainstorming, learning, or everyday life — just like claude.ai. You are NOT restricted to his Second Brain workspace.\n" +
            toolGuidance(web, mcpCount) +
            "Write in clean Markdown: short paragraphs, \"- \" bullets or \"1. \" steps, **bold** for key words, tables when comparing things, and fenced code blocks for code. Be sharp, concise and practical."
    }

    fun splitActions(t: String): Pair<String, List<JSONObject>> { val m = Regex("```actions\\s*([\\s\\S]*?)```\\s*$").find(t) ?: return t.trim() to emptyList(); val a = runCatching { loose(m.groupValues[1]).let { if (it is JSONArray) it.objs() else (it as JSONObject).list("actions") } }.getOrDefault(emptyList()); return t.substring(0, m.range.first).trim() to a.filter { actionOk(it) }.take(40) }
    fun shown(t: String) = t.substringBefore("```actions")

    // ---------- actions Claude proposes; nothing runs until it's applied ----------
    private fun num(v: String) = v.toDoubleOrNull()?.takeIf { it > 0 }?.let { fmtH(it) } ?: ""
    private fun time(v: String) = Regex("^(\\d{1,2}):(\\d{2})").find(v)?.let { m -> val h = m.groupValues[1].toInt(); if (h < 24 && m.groupValues[2].toInt() < 60) pad(h) + ":" + m.groupValues[2] else "" } ?: ""
    fun actionOk(a: JSONObject) = when (a.s("type")) { "add_task", "add_note" -> a.title.isNotEmpty(); "update_task" -> Store.get(a.s("taskId"))?.kind == "task" && a.optJSONObject("fields") != null
        "add_block" -> validDate(a.s("date")).isNotEmpty() && time(a.s("start")).isNotEmpty() && time(a.s("end")) > time(a.s("start")); "add_log" -> validDate(a.s("date")).isNotEmpty() && a.s("what").isNotEmpty() && num(a.s("hours")).isNotEmpty()
        "log_food" -> validDate(a.s("date")).isNotEmpty() && a.list("items").any { it.s("name").isNotBlank() }; "remember" -> a.s("text").trim().length > 2; "set_shutdown" -> validDate(a.s("date")).isNotEmpty() && (a.s("wins") + a.s("blockers") + a.s("tomorrow")).isNotEmpty(); else -> false }
    fun describe(a: JSONObject): String { val co = nameOf(validCo(a.s("companyId"))).let { if (it.isEmpty()) "" else " · $it" }; return when (a.s("type")) {
        "add_task" -> "New task: ${cleanTitle(a.title).ifEmpty { a.title }}$co" + (if (validDate(a.s("due")).isNotEmpty()) " · due ${fmtDate(a.s("due"))}" else "") + (if (a.s("myDay").isNotEmpty()) " · My Day" else ""); "add_note" -> "New note: ${cleanTitle(a.title).ifEmpty { a.title }}$co"
        "update_task" -> "Change ${nameOf(a.s("taskId"))}: " + a.o("fields").let { f -> f.keys().asSequence().joinToString(", ") { k -> "$k → " + f.s(k).let { v -> if (k == "due" || k == "myDay") fmtDate(v).ifEmpty { "none" } else TSTATUS[v] ?: v } } }
        "add_block" -> "${fmtDate(a.s("date"))} ${fmtClock(time(a.s("start")))}–${fmtClock(time(a.s("end")))}$co ${a.s("focus")}"; "add_log" -> "Log ${fmtDate(a.s("date"))}: ${a.s("what")}$co · ${num(a.s("hours"))} h"
        "log_food" -> "Food ${fmtDate(a.s("date"))}: " + a.list("items").joinToString(", ") { it.s("name") } + " · ${a.list("items").sumOf { it.n("kcal") }.toInt()} kcal"; "remember" -> "Remember: ${a.s("text")}"; else -> "Shutdown notes for ${fmtDate(a.s("date"))}" } }
    fun apply(a: JSONObject): String { if (!actionOk(a)) return ""; val p = validProj(a.s("projectId")); val co = validCo(a.s("companyId")).ifEmpty { Store.get(p)?.s("area") ?: "" }; val pr = a.s("priority").takeIf { it in PRIO } ?: ""
        return when (a.s("type")) {
            "add_task" -> { val (ti, nt) = splitTask(a.title, a.s("notes")); Store.create("kind" to "task", "title" to ti.ifEmpty { a.title.take(160) }, "status" to "todo", "project" to p, "area" to co, "due" to validDate(a.s("due")), "priority" to pr, "est" to num(a.s("estHours")), "myDay" to validDate(a.s("myDay")), "body" to nt, "prompt" to a.s("prompt").take(8000), "src" to "claude").id }
            "add_note" -> Store.create("kind" to "note", "title" to cleanTitle(a.title).ifEmpty { a.title.take(200) }, "body" to a.s("body").take(60000), "ntype" to (a.s("ntype").takeIf { it in NTYPES } ?: "Note"), "project" to p, "area" to co).id
            "update_task" -> { Store.edit(a.s("taskId")) { val f = a.o("fields"); if (f.title.isNotEmpty()) put("title", cleanTitle(f.title).ifEmpty { f.title.take(160) }); if (f.has("due")) put("due", validDate(f.s("due"))); if (f.s("priority") in PRIO) put("priority", f.s("priority")); if (num(f.s("estHours")).isNotEmpty()) put("est", num(f.s("estHours"))); if (f.s("status") in TSTATUS) { put("status", f.s("status")); put("doneAt", if (f.s("status") == "done") System.currentTimeMillis() else JSONObject.NULL) }; if (f.has("myDay")) put("myDay", validDate(f.s("myDay"))) }; a.s("taskId") }
            "add_block" -> { jEdit(a.s("date")) { getJSONArray("blocks").put(jo("start" to time(a.s("start")), "end" to time(a.s("end")), "co" to validCo(a.s("companyId")), "focus" to a.s("focus").take(200))) }; "" }
            "add_log" -> { jEdit(a.s("date")) { getJSONArray("log").put(jo("what" to a.s("what").take(300), "co" to co, "proj" to p, "hours" to num(a.s("hours")))) }; "" }
            "log_food" -> { addFood(a.s("date"), a.s("meal").takeIf { m -> MEALS.any { it.first == m } } ?: mealNow(), a.list("items").take(20).map { foodClean(it) }.filter { it.s("name").isNotEmpty() }); "" }
            "remember" -> { remember(a.s("text"), a.s("scope")); "" }
            "set_shutdown" -> { jEdit(a.s("date")) { listOf("wins", "blockers", "tomorrow").forEach { k -> if (a.s(k).isNotEmpty()) put(k, (if (s(k).isNotEmpty()) s(k) + "\n" else "") + a.s(k).take(4000)) } }; "" }
            else -> "" } }
    /** An attached file as Claude reads it. Files added on the PC arrive through sync. */
    suspend fun block(a: JSONObject): JSONObject { val v = Sync.file(a.id) ?: return jo("type" to "text", "text" to "[Attached file \"${a.s("name")}\" isn’t available on this phone.]")
        return when (v.s("kind")) { "image" -> jo("type" to "image", "source" to jo("type" to "base64", "media_type" to v.s("media"), "data" to v.s("b64"))); "pdf" -> jo("type" to "document", "source" to jo("type" to "base64", "media_type" to "application/pdf", "data" to v.s("b64")), "title" to a.s("name").take(200)); else -> jo("type" to "document", "source" to jo("type" to "text", "media_type" to "text/plain", "data" to v.s("text")), "title" to a.s("name").take(200)) } }
    fun titleOf(t: String): String { val l = t.lines().map { it.replace(Regex("[*_`#>]"), "").trim() }.find { it.isNotEmpty() } ?: "New chat"; return if (l.length > 60) l.take(60).replace(Regex("\\s+\\S*$"), "") + "…" else l }
    fun message(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "Something went wrong. Try again." }
}

