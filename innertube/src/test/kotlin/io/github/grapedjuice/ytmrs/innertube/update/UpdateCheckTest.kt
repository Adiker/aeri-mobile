package io.github.grapedjuice.ytmrs.innertube.update

import io.github.grapedjuice.ytmrs.innertube.InnerTube
import io.github.grapedjuice.ytmrs.innertube.get
import io.github.grapedjuice.ytmrs.innertube.str
import io.github.grapedjuice.ytmrs.innertube.update.UpdateCheck.newer
import io.github.grapedjuice.ytmrs.innertube.update.UpdateCheck.wanted
import kotlinx.serialization.json.JsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateCheckTest {
    private fun parse(s: String) = InnerTube.json.parseToJsonElement(s)
    private val feed = parse(UpdateCheckTest::class.java.getResource("/fixtures/releases.json")!!.readText())

    @Test
    fun versionOrder() {
        assertTrue(newer("v0.2.8", "0.2.7"))
        assertTrue(newer("v0.10.0", "0.9.9"))
        assertTrue(newer("1.0", "0.99.99"))
        assertFalse(newer("v0.2.7", "0.2.7"))
        assertFalse(newer("v0.2.6", "0.2.7"))
        assertFalse(newer("", "0.2.7"))
    }

    @Test
    fun nightlyOrder() {
        // Before the version it leads up to, after the one before.
        assertTrue(newer("v0.4.1-nightly.20261126", "0.4.0"))
        assertFalse(newer("v0.4.0", "0.4.1-nightly.20261126"))
        assertTrue(newer("v0.4.1", "0.4.1-nightly.20261126"))
        assertFalse(newer("v0.4.1-nightly.20261126", "0.4.1"))
        assertTrue(newer("v0.4.1", "0.4.1-nightly.20261126.3"))
        // By build, then a second build the same day.
        assertTrue(newer("v0.4.1-nightly.20261127", "0.4.1-nightly.20261126"))
        assertTrue(newer("v0.4.1-nightly.20261126.2", "0.4.1-nightly.20261126"))
        assertTrue(newer("v0.4.1-nightly.20261126.10", "0.4.1-nightly.20261126.9"))
        assertTrue(newer("v0.4.1-nightly.20261127", "0.4.1-nightly.20261126.2"))
        assertFalse(newer("v0.4.1-nightly.20261126", "0.4.1-nightly.20261126"))
    }

    @Test
    fun twoPointOh() {
        for (v in listOf("2.0.2", "2.0.3", "2.0.2-nightly.20261124")) {
            for (later in listOf("v0.4.0", "v0.4.1-nightly.20261126", "v0.4.1", "v0.5.0-nightly.20261201")) {
                assertTrue(newer(later, v), "$later over $v")
                assertFalse(newer("v$v", later.trimStart('v')), "$v over $later")
            }
        }
        assertTrue(newer("v2.0.3", "2.0.2"))
        assertTrue(newer("v2.0.2", "0.3.4"))
        assertTrue(wanted("v0.4.1-nightly.20261126", "2.0.2"))
        assertTrue(wanted("v0.4.0", "2.0.3"))
        assertFalse(wanted("v2.0.3", "0.4.1-nightly.20261126"))
    }

    @Test
    fun aNightlyBuildGoesOnlyToANewerStableRelease() {
        assertTrue(wanted("v0.4.1", "0.4.1-nightly.20261126"))
        assertFalse(wanted("v0.4.0", "0.4.1-nightly.20261126"))
        assertFalse(wanted("", "0.4.1-nightly.20261126"))
        assertFalse(wanted("v0.4.1", "0.4.1"))
    }

    @Test
    fun theNewestStableReleaseIsPicked() {
        // Not the draft, the nightly or the test build, and 2.0.3 counts as older.
        assertEquals("v0.4.1", UpdateCheck.pickRelease(feed)["tag_name"].str)
        assertEquals("v0.5.0-nightly.20261210", UpdateCheck.pickRelease(feed, nightly = true)["tag_name"].str)
        assertNull(UpdateCheck.pickRelease(JsonArray(emptyList())))
        // A single release is taken as it is.
        assertEquals("v9", UpdateCheck.pickRelease(parse("""{"tag_name":"v9"}"""))["tag_name"].str)
    }

    @Test
    fun thePackageIsTheApkAsset() {
        val release = UpdateCheck.pickRelease(feed)!!
        assertEquals("https://github.com/grapedjuice/ytm-rs/releases/download/v0.4.1/ytm-rs-0.4.1.APK", UpdateCheck.apkAsset(release))
        assertNull(UpdateCheck.apkAsset(parse("""{"assets":[{"name":"a.exe","browser_download_url":"https://x/a.exe"}]}""")))
        assertNull(UpdateCheck.apkAsset(parse("""{"tag_name":"v1"}""")))
        assertNull(UpdateCheck.apkAsset(parse("""{"assets":[{"name":"aeri.apk","browser_download_url":"http://x/a.apk"}]}""")))
    }

    @Test
    fun anUpdateIsOfferedOnlyWhenNewerAndWithAPackage() {
        assertEquals(
            Update("0.4.1", "https://github.com/grapedjuice/ytm-rs/releases/download/v0.4.1/ytm-rs-0.4.1.APK"),
            UpdateCheck.update(feed, "0.4.0"),
        )
        assertEquals("0.4.1", UpdateCheck.update(feed, "2.0.3")?.version)
        // On it, or past it.
        assertNull(UpdateCheck.update(feed, "0.4.1"))
        assertNull(UpdateCheck.update(feed, "0.5.0"))
        // Newer, but nothing to install on a phone: up to date.
        val noApk = parse("""[{"tag_name":"v0.9.0","assets":[{"name":"ytm-rs-setup.exe","browser_download_url":"https://x/y.exe"}]}]""")
        assertNull(UpdateCheck.update(noApk, "0.4.0"))
        assertNull(UpdateCheck.update(JsonArray(emptyList()), "0.4.0"))
    }

    private fun release(tag: String, vararg files: String, prerelease: Boolean = false) =
        """{"tag_name":"$tag","prerelease":$prerelease,"assets":[${files.joinToString(",") { """{"name":"$it","browser_download_url":"https://x/$tag/$it"}""" }}]}"""

    @Test
    fun releasesWithoutAPackageArePassedOver() {
        val feed = parse(
            listOf(
                release("v0.8.0", "aeri-setup.exe"),
                release("v0.7.1-nightly.20270101", "aeri-0.7.1.apk", prerelease = true),
                release("v0.7.0", "aeri-0.7.0.apk"),
                release("v0.6.0", "ytm-rs-0.6.0.apk"),
            ).joinToString(",", "[", "]"),
        )
        assertEquals(Update("0.7.0", "https://x/v0.7.0/aeri-0.7.0.apk"), UpdateCheck.update(feed, "0.5.0"))
        assertEquals("0.7.0", UpdateCheck.update(feed, "0.6.0")?.version)
        // The newest with a package is the one installed, and an older one is not offered.
        assertNull(UpdateCheck.update(feed, "0.7.0"))
        assertNull(UpdateCheck.update(feed, "0.7.5"))
        // A nightly is never sent back to an older stable release.
        assertNull(UpdateCheck.update(feed, "0.8.0-nightly.20270110"))
        assertEquals("0.7.0", UpdateCheck.update(feed, "0.7.0-nightly.20261230")?.version)
    }

    @Test
    fun packagesUnderBothNamesAreTaken() {
        assertEquals("https://x/v1/aeri-1.apk", UpdateCheck.apkAsset(parse(release("v1", "ytm-rs-1.apk", "aeri-1.apk"))))
        assertEquals("https://x/v1/Aeri.apk", UpdateCheck.apkAsset(parse(release("v1", "Aeri.apk"))))
        assertEquals("https://x/v1/ytm-rs-1.apk", UpdateCheck.apkAsset(parse(release("v1", "ytm-rs-1.apk"))))
        assertNull(UpdateCheck.apkAsset(parse(release("v1", "test-tool.apk"))))
    }

    @Test
    fun rateLimitWaits() {
        fun headers(vararg h: Pair<String, String>): (String) -> String? = { name -> h.toMap()[name] }
        assertNull(UpdateCheck.rateLimitWait(200, headers(), 1000))
        assertNull(UpdateCheck.rateLimitWait(404, headers("retry-after" to "90"), 1000))
        assertNull(UpdateCheck.rateLimitWait(403, headers(), 1000))
        assertEquals(90L, UpdateCheck.rateLimitWait(403, headers("retry-after" to "90"), 1000))
        assertEquals(60L, UpdateCheck.rateLimitWait(429, headers("retry-after" to "5"), 1000))
        assertEquals(60L, UpdateCheck.rateLimitWait(429, headers(), 1000))
        assertEquals(600L, UpdateCheck.rateLimitWait(403, headers("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "1600"), 1000))
        assertEquals(3600L, UpdateCheck.rateLimitWait(403, headers("x-ratelimit-remaining" to "0"), 1000))
        assertEquals(3600L, UpdateCheck.rateLimitWait(403, headers("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "99999"), 1000))
        assertEquals(60L, UpdateCheck.rateLimitWait(403, headers("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to "10"), 1000))
        assertNull(UpdateCheck.rateLimitWait(403, headers("x-ratelimit-remaining" to "12"), 1000))
    }
}
