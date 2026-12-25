package io.github.umairxalii.secondbrain.app
import android.content.Intent
import android.content.pm.PackageInstaller
import java.security.MessageDigest
import org.json.JSONArray
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk = [34])
class UpdateTest { val apk = "pretend app file ".repeat(9000); val sha = MessageDigest.getInstance("SHA-256").digest(apk.toByteArray()).joinToString("") { "%02x".format(it) }; var rel = "[]"; var hits = 0; lateinit var w: Web; val f0 = Update.from; val a0 = Update.api
    @Before fun b() { reset(); w = Web { _, p, _, _ -> hits++; if (p.startsWith("/dl/")) 200 to apk else 200 to rel }; Update.from = w.url + "/dl/"; Update.api = w.url + "/releases" }
    @After fun a() { Update.from = f0; Update.api = a0 }
    private fun r(tag: String, x: String = "", hash: String = sha) = """{"tag_name":"$tag","body":"What is new"$x,"assets":[{"name":"app.apk","size":${apk.length},"digest":"sha256:$hash","browser_download_url":"${w.url}/dl/$tag/app.apk"}]}"""
    @Test fun versions() { assertTrue(Update.newer("1.10", "1.9")); assertTrue(Update.newer("2.0", "1.9.9")); assertFalse(Update.newer("1.2", "1.2")); assertFalse(Update.newer("1.2", "1.2.0")); assertFalse(Update.newer("1.1", "1.2")) }
    @Test fun ignoresPcReleasesAndStrangers() { assertNull(Update.pick(JSONArray("[${r("v9.9.9")},${r("phone-v9.0", ",\"draft\":true")},{\"tag_name\":\"phone-v8.0\",\"assets\":[{\"name\":\"x.apk\",\"browser_download_url\":\"https://evil.example/x.apk\"}]}]"))); assertEquals("1.10", Update.pick(JSONArray("[${r("phone-v1.9")},${r("phone-v1.10", ",\"prerelease\":true")},${r("v99.0.0")}]"))!!.version) }
    @Test fun checkSaysWhatItFound() { assertTrue(go { Update.check(true) }.startsWith("You’re on the latest")); rel = "[${r("phone-v1.0")}]"; assertTrue(go { Update.check(true) }.startsWith("You’re on the latest")); rel = "[${r("phone-v9.0")}]"; assertEquals("Version 9.0 is available", go { Update.check(true) }); val n = hits; go { Update.check() }; assertEquals("not more than every 6 hours", n, hits); Update.init(ctx); assertEquals("remembered after a restart", "9.0", Update.found!!.version); Update.api = "http://127.0.0.1:1"; assertTrue(go { Update.check(true) }.startsWith("Couldn’t")); assertEquals("9.0", Update.found!!.version) }
    @Test fun downloadsAndHandsToAndroid() { rel = "[${r("phone-v9.0")}]"; go { Update.check(true) }; go { Update.install() }; assertEquals(100, Update.percent); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        // the pretend phone accepts the file and answers at once, but without a status
        val back = shadowOf(ctx as android.app.Application).broadcastIntents.last { it.component?.className?.endsWith("UpdateReceiver") == true }; assertFalse(back.hasExtra(PackageInstaller.EXTRA_STATUS)); Update.error = ""
        Update.result(Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION).putExtra(Intent.EXTRA_INTENT, Intent("confirm.install"))); assertFalse(Update.working); assertEquals("confirm.install", shadowOf(ctx as android.app.Application).nextStartedActivity.action); Update.result(Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_CONFLICT)); assertTrue(Update.error.contains("different key")) }
    @Test fun correctedFileIsPickedUpAfterAFailure() { rel = "[${r("phone-v9.0", hash = "00".repeat(32))}]"; go { Update.check(true) }; go { Update.install() }; assertTrue(Update.error.isNotEmpty()); rel = "[${r("phone-v9.0")}]"; go { Update.install() }; assertEquals(100, Update.percent); assertTrue(shadowOf(ctx as android.app.Application).broadcastIntents.any { it.component?.className?.endsWith("UpdateReceiver") == true }) }
    @Test fun damagedDownloadIsRefused() { rel = "[${r("phone-v9.0", hash = "00".repeat(32))}]"; go { Update.check(true) }; go { Update.install() }; assertTrue(Update.error, Update.error.contains("wasn’t installed")); assertFalse(Update.working); assertFalse(java.io.File(ctx.cacheDir, "update.apk").exists()) }
    @Test fun tellsYouAfterUpdating() { Update.updated(); assertEquals(1, shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java)).allNotifications.size); assertNull(Update.found) }
}
