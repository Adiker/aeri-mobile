package io.github.grapedjuice.ytmrs.innertube.update

import io.github.grapedjuice.ytmrs.innertube.await
import io.github.grapedjuice.ytmrs.innertube.bool
import io.github.grapedjuice.ytmrs.innertube.get
import io.github.grapedjuice.ytmrs.innertube.items
import io.github.grapedjuice.ytmrs.innertube.str
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A newer release that has an app package to download. */
data class Update(
    /** The version, without a leading "v". */
    val version: String,
    /** The package's download address. */
    val url: String,
)

/** GitHub is limiting how often this network may ask; try again in [minutes]. */
class RateLimited(val minutes: Int) : IOException("rate limited for $minutes min")

/**
 * The update check, with the desktop app's rules (`update.rs`): the releases of the same
 * repository, compared by the same version order. The phone cannot install by itself, so a
 * newer release only counts when it carries an `.apk`, which is then opened in the browser.
 */
object UpdateCheck {
    const val RELEASES_API = "https://api.github.com/repos/grapedjuice/ytm-rs/releases"
    private const val NIGHTLY = "-nightly."

    fun isNightly(version: String): Boolean = NIGHTLY in version

    /**
     * Whether version [a] is newer than [b]: numbers compared part by part, a leading "v"
     * aside. A nightly build comes before the version it leads up to and after the one before,
     * and nightlies of one version go by build. 2.0.x counts as 0.3.4.x (it came between 0.3.4
     * and 0.4.0), so 0.4.0 is newer than it.
     */
    fun newer(a: String, b: String): Boolean {
        fun nums(s: String) = s.split('.').map { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: 0L }
        fun base(s: String): List<Long> {
            val n = nums(s)
            return if (n.size >= 2 && n[0] == 2L && n[1] == 0L) listOf(0L, 3L, 4L) + n.drop(2) else n
        }
        fun parse(v: String): Pair<List<Long>, List<Long>?> {
            val t = v.trimStart('v')
            val i = t.indexOf(NIGHTLY)
            return if (i >= 0) base(t.substring(0, i)) to nums(t.substring(i + NIGHTLY.length)) else base(t) to null
        }
        fun cmp(x: List<Long>, y: List<Long>): Int {
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = (x.getOrNull(i) ?: 0L).compareTo(y.getOrNull(i) ?: 0L)
                if (c != 0) return c
            }
            return 0
        }
        val (pa, pb) = parse(a) to parse(b)
        val c = cmp(pa.first, pb.first)
        if (c != 0) return c > 0
        val (x, y) = pa.second to pb.second
        return when {
            x != null && y != null -> cmp(x, y) > 0
            x == null && y != null -> true
            else -> false
        }
    }

    /**
     * The release to update to from what the feed returned: the newest stable one, or with
     * [nightly] the newest stable or nightly one. Drafts and other prereleases are never picked.
     */
    fun pickRelease(feed: JsonElement, nightly: Boolean = false): JsonElement? {
        if (feed !is JsonArray) return feed
        fun tag(r: JsonElement) = r["tag_name"].str.orEmpty()
        return feed
            .filter { it["draft"].bool != true }
            .filter { if (it["prerelease"].bool == true) nightly && isNightly(tag(it)) else true }
            .reduceOrNull { best, r -> if (newer(tag(r), tag(best))) r else best }
    }

    /**
     * Whether [tag] is the one to install over [current]: only when newer. The desktop also goes
     * from a nightly build back to an older stable one; Android does not install over a newer app.
     */
    fun wanted(tag: String, current: String): Boolean = newer(tag, current)

    /** What a release's files start with: the app's name, and the one it had before. */
    private val ASSET_APPS = listOf("aeri", "ytm-rs")

    /** The release's Android package, if it has one: its `.apk` under the app's name, else under the old one. */
    fun apkAsset(release: JsonElement): String? = ASSET_APPS.firstNotNullOfOrNull { app ->
        release["assets"].items
            .filter { it["name"].str.orEmpty().let { n -> n.startsWith(app, ignoreCase = true) && n.endsWith(".apk", ignoreCase = true) } }
            .firstNotNullOfOrNull { a -> a["browser_download_url"].str?.takeIf { it.startsWith("https://") } }
    }

    /**
     * What to offer from [feed] to someone on [current]: the newest release that has a package,
     * if it is newer. Releases without one (desktop only) are passed over.
     */
    fun update(feed: JsonElement, current: String, nightly: Boolean = false): Update? {
        val packaged = if (feed is JsonArray) JsonArray(feed.filter { apkAsset(it) != null }) else feed
        val release = pickRelease(packaged, nightly) ?: return null
        val tag = release["tag_name"].str.orEmpty()
        if (!wanted(tag, current)) return null
        val url = apkAsset(release) ?: return null
        return Update(tag.trimStart('v'), url)
    }

    /**
     * How long GitHub asks to wait, in seconds, when [status] and the headers say the network
     * is over its limit (null when this is not that): at least a minute, at most an hour.
     */
    fun rateLimitWait(status: Int, header: (String) -> String?, nowSec: Long): Long? {
        if (status != 403 && status != 429) return null
        fun num(name: String) = header(name)?.trim()?.toLongOrNull()?.takeIf { it >= 0 }
        val retry = num("retry-after")
        val wait = when {
            retry != null -> retry
            num("x-ratelimit-remaining") == 0L -> num("x-ratelimit-reset")?.let { (it - nowSec).coerceAtLeast(0) } ?: 3600L
            status == 429 -> 60L
            else -> return null
        }
        return wait.coerceIn(60L, 3600L)
    }

    /** Asks GitHub for the releases and returns what to offer someone on [current], if anything. */
    suspend fun check(http: OkHttpClient, current: String, nowSec: Long = System.currentTimeMillis() / 1000): Update? {
        val request = Request.Builder()
            .url("$RELEASES_API?per_page=30")
            .header("User-Agent", "Aeri/$current")
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(request).await(30_000L).use { r ->
            rateLimitWait(r.code, { r.header(it) }, nowSec)?.let { throw RateLimited(((it + 59) / 60).toInt()) }
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val feed = try {
                Json.parseToJsonElement(r.body.string())
            } catch (_: Exception) {
                throw IOException("GitHub did not answer with JSON")
            }
            return update(feed, current)
        }
    }
}
