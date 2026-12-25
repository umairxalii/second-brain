package io.github.umairxalii.secondbrain.app

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class ApiError(val code: String, msg: String = "") : Exception(msg.ifEmpty { code })
class Reply(val status: Int, val body: ByteArray) { val text get() = String(body); val json get() = runCatching { JSONObject(text) }.getOrDefault(JSONObject()); val ok get() = status in 200..299 }

object Net {
    lateinit var cache: File
    var base = WORKER // tests point this at a pretend server
    fun open(url: String, method: String, headers: Map<String, String>, timeout: Int = 60000) = (URL(url).openConnection() as HttpURLConnection).apply { requestMethod = method; connectTimeout = 15000; readTimeout = timeout; headers.forEach { (k, v) -> setRequestProperty(k, v) } }
    suspend fun call(url: String, method: String = "GET", body: ByteArray? = null, headers: Map<String, String> = emptyMap(), timeout: Int = 60000): Reply = withContext(Dispatchers.IO) {
        try { val c = open(url, method, headers, timeout); if (body != null) { c.doOutput = true; c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
            val st = c.responseCode; val b = (if (st >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0); c.disconnect(); Reply(st, b)
        } catch (e: IOException) { throw ApiError("network", "No connection. Check your internet and try again.") } }
    /** The app's own Cloudflare helper. It only answers requests that name the Second Brain site as their origin. */
    suspend fun worker(path: String, body: JSONObject): JSONObject { val r = call(base + path, "POST", body.toString().toByteArray(), mapOf("content-type" to "application/json", "Origin" to SITE))
        if (!r.ok) throw ApiError(r.json.s("error").ifEmpty { "http_" + r.status }, r.json.s("error_description")); return r.json }
    /** Quran pages, tafseer, azkar and audio: saved on the phone the first time, read offline afterwards. */
    fun cached(url: String) = File(cache, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }.take(40))
    suspend fun saved(url: String, ok: (ByteArray) -> Boolean = { it.isNotEmpty() }): File { val f = cached(url); if (f.exists()) return f
        val r = call(url); if (!r.ok || !ok(r.body)) throw ApiError("http_" + r.status, "Couldn’t load that. Try again."); return withContext(Dispatchers.IO) { cache.mkdirs(); val t = File.createTempFile("download", null, cache); t.writeBytes(r.body); t.renameTo(f); f } }
    suspend fun savedJson(url: String): JSONObject { val f = saved(url) { runCatching { JSONObject(String(it)) }.isSuccess }; return withContext(Dispatchers.IO) { JSONObject(f.readText()) } }
}
