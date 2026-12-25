package io.github.umairxalii.secondbrain.app
import java.net.*
import kotlinx.coroutines.launch
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
/** Several Google accounts, with a pretend Google that answers per account. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class AccountsTest { @Volatile var slow = 0L; @Volatile var bad = "-"
    @Before fun b() { reset(); val st = java.time.Instant.now().plusSeconds(3600); val w = Web { _, p, _, h -> val t = Regex("Bearer (\\w+)").find(h)?.groupValues?.get(1) ?: ""; if (p.contains("/events")) Thread.sleep(slow)
        if (t == bad) 403 to """{"error":{"message":"Not allowed"}}""" else 200 to if (p.contains("calendarList")) """{"items":[{"id":"$t@x.y","summary":"$t","primary":true,"accessRole":"owner"}]}""" else """{"items":[{"id":"$t","summary":"Event $t","start":{"dateTime":"$st"},"end":{"dateTime":"${st.plusSeconds(1800)}"}}]}""" }; Net.base = w.url; Cal.api = w.url + "/"; Cal.init(ctx) }
    private fun browser(tok: String, wait: Long = 0, during: () -> Unit = {}): (android.net.Uri) -> Unit = { u -> val (port, nonce) = u.getQueryParameter("desk")!!.split("."); during(); Thread { Thread.sleep(wait); val c = URL("http://127.0.0.1:$port/done").openConnection() as HttpURLConnection; c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write("nonce=$nonce&data=${URLEncoder.encode("{\"token\":\"$tok\",\"rt\":\"r$tok\",\"exp\":${System.currentTimeMillis() + 3000000}}", "UTF-8")}".toByteArray()) }; runCatching { c.responseCode } }.start() }
    private fun settle() = go { while (Cal.busy) kotlinx.coroutines.delay(5) }
    @Test fun threeAccountsEvenDuringARefresh() { assertEquals("Connected one@x.y", go { Cal.signIn(browser("one")) }); slow = 300
        // coming back from the browser starts a refresh of the first account at the same moment
        assertEquals("Connected two@x.y", go { Cal.signIn(browser("two", 30) { appScope.launch { Cal.load() } }) }); settle(); assertEquals(setOf("Event one", "Event two"), Cal.events.map { it.title }.toSet())
        assertEquals("Connected three@x.y", go { Cal.signIn(browser("three", 30) { appScope.launch { Cal.load() } }) }); settle(); assertEquals(3, Cal.events.size); assertEquals(3, Cal.accounts.size); assertEquals(3, Cal.writable().size); assertFalse(Cal.signing); Cal.init(ctx); assertEquals(listOf("one@x.y", "two@x.y", "three@x.y"), Cal.accounts.map { it.s("email") }); assertEquals(3, Cal.events.size) }
    @Test fun oneBrokenAccountDoesNotStopTheOthers() { listOf("one", "two").forEach { t -> go { Cal.signIn(browser(t)) } }; settle(); bad = "two"; go { Cal.load() }; assertEquals(setOf("Event one", "Event two"), Cal.events.map { it.title }.toSet()); assertTrue(Cal.error, Cal.error.isNotEmpty())
        Cal.api = "http://127.0.0.1:1/"; go { Cal.load() }; assertEquals(2, Cal.events.size); assertTrue(Cal.error.contains("connection")) }
    /** Tapping Connect again replaces the first attempt, without a false error. */
    @Test fun tappingAgainStartsOver() { val first = appScope.launch { r1 = Cal.signIn { } }; go { kotlinx.coroutines.delay(50) }; assertTrue(Cal.signing); assertEquals("Connected two@x.y", go { Cal.signIn(browser("two")) }); go { first.join() }; assertEquals("", r1); assertEquals(1, Cal.accounts.size) }
    private var r1 = "?"
}
