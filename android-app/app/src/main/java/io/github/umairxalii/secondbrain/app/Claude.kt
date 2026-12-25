package io.github.umairxalii.secondbrain.app

import android.content.Context
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

object Claude {
    // the same choices as the PC app's Settings
    val MODELS = listOf("claude-sonnet-5-5" to "Sonnet 5.5 (balanced)", "claude-haiku-5-5" to "Haiku 5.5 (fastest)", "claude-opus-5-5" to "Opus 5.5 (most capable)")
    const val FAST = "claude-haiku-5-5"
    private lateinit var ctx: Context
    var url = "https://api.anthropic.com/v1/messages"
    fun init(c: Context) { ctx = c.applicationContext }
    val ready get() = Secrets["ak"].isNotEmpty()
    val model get() = Secrets["am"].ifEmpty { MODELS[0].first }
    fun prompt(name: String, vararg v: Pair<String, String>): String { val m = v.toMap(); return Regex("\\{\\{(\\w+)\\}\\}").replace(ctx.assets.open("prompts/$name.txt").bufferedReader().readText()) { m[it.groupValues[1]] ?: "" } }

    /** Streams a reply. Returns the text and why it stopped. */
    suspend fun stream(system: String, messages: JSONArray, maxTokens: Int = 8000, model: String = this.model, onText: suspend (String) -> Unit = {}): Pair<String, String> {
        if (!ready) throw ApiError("no_key", "Add your Claude API key in Settings first.")
        val key = Secrets["ak"]; val body = jo("model" to model, "max_tokens" to maxTokens, "stream" to true, "system" to system).put("messages", messages).toString().toByteArray()
        return withContext(Dispatchers.IO) {
            val c = Net.open(url, "POST", mapOf("content-type" to "application/json", "x-api-key" to key, "anthropic-version" to "2023-06-01"), 180000)
            val stop = coroutineContext.job.invokeOnCompletion(onCancelling = true) { if (it != null) Thread { runCatching { c.disconnect() } }.start() }
            try { c.doOutput = true; c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) }
                if (c.responseCode >= 400) throw problem(c.responseCode, c.errorStream?.use { String(it.readBytes()) } ?: "")
                val sb = StringBuilder(); var why = ""; var last = 0L
                c.inputStream.bufferedReader().use { r -> while (true) { val l = r.readLine() ?: break; ensureActive(); if (!l.startsWith("data:")) continue; val e = runCatching { JSONObject(l.substring(5)) }.getOrNull() ?: continue
                    when (e.s("type")) { "content_block_delta" -> if (e.o("delta").s("type") == "text_delta") { sb.append(e.o("delta").s("text")); if (System.currentTimeMillis() - last > 90) { last = System.currentTimeMillis(); val t = sb.toString(); withContext(Dispatchers.Main) { onText(t) } } }
                        "message_delta" -> why = e.o("delta").s("stop_reason").ifEmpty { why }; "error" -> throw ApiError("api_error", "Claude: " + e.o("error").s("message")) } } }
                sb.toString() to why
            } catch (e: IOException) { ensureActive(); throw ApiError("network", "Couldn’t reach Claude. Check your internet connection.") } finally { stop.dispose(); c.disconnect() }
        }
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
    private val SCOPE = mapOf("all" to "Everywhere", "jobs" to "Job emails", "interview" to "Interviews")
    fun memory(): String { val l = Store.get("cmem")?.list("list").orEmpty(); return if (l.isEmpty()) "" else "THINGS UMAIR HAS ASKED YOU TO REMEMBER (follow these wherever they apply; the label in brackets says where):\n" + l.joinToString("\n") { "- [${SCOPE[it.s("scope")] ?: "Everywhere"}] ${it.s("text")}" } + "\n\n" }
    fun remember(text: String, scope: String) { val t = text.replace(Regex("\\s+"), " ").trim().take(300); if (t.length < 3) return; val m = fixed("cmem", "cmemory"); val l = m.list("list"); if (l.any { it.s("text").equals(t, true) }) return; m.put("list", ja((l + jo("id" to uid(), "text" to t, "scope" to (if (scope in SCOPE) scope else "all"), "src" to "chat", "at" to System.currentTimeMillis())).takeLast(80))); Store.touch(m) }

    /** What Claude is told about today: the same facts as on the PC. */
    fun context(): String { val t = today(); val n = nowDT(); val j = jGet(t) ?: JSONObject(); val h = hGet(t)
        fun c(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { (k, v) -> if (v != null && v != "") put(k, v) } }
        return jo("today" to t, "weekday" to DOW[dow(n.toLocalDate())], "timeNow" to nowHM(),
            "companies" to companies().map { c("id" to it.id, "name" to it.title, "dailyHoursTarget" to it.s("dailyHours"), "role" to it.s("role")) },
            "projects" to live("project").filter { it.s("status") != "done" }.map { c("id" to it.id, "name" to it.title, "companyId" to it.s("area"), "status" to it.s("status"), "site" to it.s("site"), "goal" to it.s("goal")) },
            "openTasks" to openTasks().sortedWith(taskOrder).take(150).map { c("id" to it.id, "title" to it.title, "companyId" to coOf(it), "projectId" to it.s("project"), "due" to it.s("due"), "priority" to it.s("priority"), "estHours" to it.s("est"), "status" to it.s("status"), "myDay" to it.s("myDay"), "lastUpdate" to it.list("updates").maxByOrNull { u -> u.s("date") }?.let { u -> u.s("date") + ": " + u.s("text").take(200) }) },
            "todayPlan" to c("blocks" to ja(j.list("blocks").map { c("start" to it.s("start"), "end" to it.s("end"), "companyId" to it.s("co"), "focus" to it.s("focus")) }), "log" to ja(j.list("log").map { c("what" to it.s("what"), "companyId" to rowCo(it), "hours" to it.n("hours")) }), "wins" to j.s("wins"), "blockers" to j.s("blockers"), "tomorrow" to j.s("tomorrow")),
            "inbox" to live("inbox").take(40).map { it.title }, "habitsToday" to jo("prayers" to (h?.o("prayers") ?: JSONObject()), "quranPages" to (h?.o("quran")?.n("pages") ?: 0.0), "gym" to gymDone(h)),
            "foodToday" to jo("eaten" to h?.list("food").orEmpty().map { c("meal" to it.s("meal"), "name" to it.s("name"), "portion" to it.s("portion"), "kcal" to it.n("kcal")) }, "totals" to JSONObject(foodTotals(h) as Map<*, *>), "targets" to jo("kcal" to foodTarget("kcalTarget"), "protein" to foodTarget("proteinTarget"), "carbs" to foodTarget("carbsTarget"), "fat" to foodTarget("fatTarget"))),
            "jamaatTimes" to JSONObject(jamaat().associate { it.second to fmtClock(it.third) } as Map<*, *>)).toString() }
    fun chatSystem() = memory() + prompt("chat", "CONTEXT" to context())
    fun splitActions(t: String): Pair<String, List<JSONObject>> { val m = Regex("```actions\\s*([\\s\\S]*?)```\\s*$").find(t) ?: return t.trim() to emptyList(); val a = runCatching { loose(m.groupValues[1]).let { if (it is JSONArray) it.objs() else (it as JSONObject).list("actions") } }.getOrDefault(emptyList()); return t.substring(0, m.range.first).trim() to a.filter { actionOk(it) }.take(40) }
    fun shown(t: String) = t.substringBefore("```actions")

    // ---------- actions Claude proposes; nothing runs until it's applied ----------
    private fun num(v: String) = v.toDoubleOrNull()?.takeIf { it > 0 }?.let { fmtH(it) } ?: ""
    private fun time(v: String) = Regex("^(\\d{1,2}):(\\d{2})").find(v)?.let { m -> val h = m.groupValues[1].toInt(); if (h < 24 && m.groupValues[2].toInt() < 60) pad(h) + ":" + m.groupValues[2] else "" } ?: ""
    fun actionOk(a: JSONObject) = when (a.s("type")) { "add_task", "add_note" -> a.title.isNotEmpty(); "update_task" -> Store.get(a.s("taskId"))?.kind == "task" && a.optJSONObject("fields") != null
        "add_block" -> validDate(a.s("date")).isNotEmpty() && time(a.s("start")).isNotEmpty() && time(a.s("end")) > time(a.s("start")); "add_log" -> validDate(a.s("date")).isNotEmpty() && a.s("what").isNotEmpty() && num(a.s("hours")).isNotEmpty()
        "log_food" -> validDate(a.s("date")).isNotEmpty() && a.list("items").any { it.s("name").isNotBlank() }; "remember" -> a.s("text").trim().length > 2; "set_shutdown" -> validDate(a.s("date")).isNotEmpty() && (a.s("wins") + a.s("blockers") + a.s("tomorrow")).isNotEmpty(); else -> false }
    fun describe(a: JSONObject): String { val co = nameOf(validCo(a.s("companyId"))).let { if (it.isEmpty()) "" else " · $it" }; return when (a.s("type")) {
        "add_task" -> "New task: ${a.title}$co" + (if (validDate(a.s("due")).isNotEmpty()) " · due ${fmtDate(a.s("due"))}" else "") + (if (a.s("myDay").isNotEmpty()) " · My Day" else ""); "add_note" -> "New note: ${a.title}$co"
        "update_task" -> "Change ${nameOf(a.s("taskId"))}: " + a.o("fields").let { f -> f.keys().asSequence().joinToString(", ") { k -> "$k → " + f.s(k).let { v -> if (k == "due" || k == "myDay") fmtDate(v).ifEmpty { "none" } else TSTATUS[v] ?: v } } }
        "add_block" -> "${fmtDate(a.s("date"))} ${fmtClock(time(a.s("start")))}–${fmtClock(time(a.s("end")))}$co ${a.s("focus")}"; "add_log" -> "Log ${fmtDate(a.s("date"))}: ${a.s("what")}$co · ${num(a.s("hours"))} h"
        "log_food" -> "Food ${fmtDate(a.s("date"))}: " + a.list("items").joinToString(", ") { it.s("name") } + " · ${a.list("items").sumOf { it.n("kcal") }.toInt()} kcal"; "remember" -> "Remember: ${a.s("text")}"; else -> "Shutdown notes for ${fmtDate(a.s("date"))}" } }
    fun apply(a: JSONObject) { if (!actionOk(a)) return; val p = validProj(a.s("projectId")); val co = validCo(a.s("companyId")).ifEmpty { Store.get(p)?.s("area") ?: "" }; val pr = a.s("priority").takeIf { it in PRIO } ?: ""
        when (a.s("type")) {
            "add_task" -> Store.create("kind" to "task", "title" to a.title.take(300), "status" to "todo", "project" to p, "area" to co, "due" to validDate(a.s("due")), "priority" to pr, "est" to num(a.s("estHours")), "myDay" to validDate(a.s("myDay")), "body" to a.s("notes").take(4000), "prompt" to a.s("prompt").take(8000))
            "add_note" -> Store.create("kind" to "note", "title" to a.title.take(300), "body" to a.s("body").take(60000), "ntype" to (a.s("ntype").takeIf { it in NTYPES } ?: "Note"), "project" to p, "area" to co)
            "update_task" -> Store.edit(a.s("taskId")) { val f = a.o("fields"); if (f.title.isNotEmpty()) put("title", f.title.take(300)); if (f.has("due")) put("due", validDate(f.s("due"))); if (f.s("priority") in PRIO) put("priority", f.s("priority")); if (num(f.s("estHours")).isNotEmpty()) put("est", num(f.s("estHours"))); if (f.s("status") in TSTATUS) { put("status", f.s("status")); put("doneAt", if (f.s("status") == "done") System.currentTimeMillis() else JSONObject.NULL) }; if (f.has("myDay")) put("myDay", validDate(f.s("myDay"))) }
            "add_block" -> jEdit(a.s("date")) { getJSONArray("blocks").put(jo("start" to time(a.s("start")), "end" to time(a.s("end")), "co" to validCo(a.s("companyId")), "focus" to a.s("focus").take(200))) }
            "add_log" -> jEdit(a.s("date")) { getJSONArray("log").put(jo("what" to a.s("what").take(300), "co" to co, "proj" to p, "hours" to num(a.s("hours")))) }
            "log_food" -> addFood(a.s("date"), a.s("meal").takeIf { m -> MEALS.any { it.first == m } } ?: mealNow(), a.list("items").take(20).map { foodClean(it) }.filter { it.s("name").isNotEmpty() })
            "remember" -> remember(a.s("text"), a.s("scope"))
            "set_shutdown" -> jEdit(a.s("date")) { listOf("wins", "blockers", "tomorrow").forEach { k -> if (a.s(k).isNotEmpty()) put(k, (if (s(k).isNotEmpty()) s(k) + "\n" else "") + a.s(k).take(4000)) } } } }
    /** An attached file as Claude reads it. Files added on the PC arrive through sync. */
    suspend fun block(a: JSONObject): JSONObject { val v = Sync.file(a.id) ?: return jo("type" to "text", "text" to "[Attached file \"${a.s("name")}\" isn’t available on this phone.]")
        return when (v.s("kind")) { "image" -> jo("type" to "image", "source" to jo("type" to "base64", "media_type" to v.s("media"), "data" to v.s("b64"))); "pdf" -> jo("type" to "document", "source" to jo("type" to "base64", "media_type" to "application/pdf", "data" to v.s("b64")), "title" to a.s("name").take(200)); else -> jo("type" to "document", "source" to jo("type" to "text", "media_type" to "text/plain", "data" to v.s("text")), "title" to a.s("name").take(200)) } }
    fun titleOf(t: String): String { val l = t.lines().map { it.replace(Regex("[*_`#>]"), "").trim() }.find { it.isNotEmpty() } ?: "New chat"; return if (l.length > 60) l.take(60).replace(Regex("\\s+\\S*$"), "") + "…" else l }
    fun message(e: Exception): String { if (e is CancellationException) throw e; return e.message ?: "Something went wrong. Try again." }
}
