package io.github.umairxalii.secondbrain.app
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
/** Only runs when asked (-Plive): the real sync service, with a random throwaway code and made-up data, removed again at the end. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class LiveTest { @Test fun realGitHub() { Assume.assumeTrue(System.getProperty("live") == "1"); reset(); val m = go { Update.check(true) }; println("LIVE GITHUB: $m"); assertTrue(m, m.startsWith("You’re on the latest") || m.endsWith("is available")) }
    @Test fun realService() { Assume.assumeTrue(System.getProperty("live") == "1"); reset(); Net.base = WORKER; val a = "abcdefghjkmnpqrstuvwxyz23456789"; val rnd = java.security.SecureRandom(); val code = (1..24).map { a[rnd.nextInt(a.length)] }.joinToString(""); val k = SyncKeys(code)
    assertTrue(go { Sync.connect(code) }.startsWith("Nothing is stored")); val u = System.currentTimeMillis(); val it = jo("id" to "test-1", "kind" to "task", "title" to "Made-up task", "updated" to u); go { Net.worker("/sync/push", jo("token" to k.token, "items" to listOf(jo("id" to "test-1", "upd" to u, "data" to k.enc(it.toString()))))) }
    assertEquals("", go { Sync.connect(code) }); assertEquals("Made-up task", Store.get("test-1")!!.title); setField(Store.get("test-1")!!, "title", "Edited on phone"); go { Sync.run() }; assertEquals("", Sync.error); val r = go { Net.worker("/sync/pull", jo("token" to k.token, "ts" to 0, "id" to "")) }.list("items"); assertEquals(1, r.size); assertTrue(k.dec(r[0].s("data")).contains("Edited on phone"))
    Store.remove("test-1"); go { Sync.run() }; assertTrue(go { Net.worker("/sync/pull", jo("token" to k.token, "ts" to 0, "id" to "")) }.list("items").all { x -> x.b("del") }); println("LIVE SYNC OK") } }
