package io.github.grapedjuice.ytmrs.innertube

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

/**
 * Finds lyrics for a song from the sources that need no sign-in or web view: Better Lyrics
 * (through our own caching proxy, see [LyricsProxy]: its own, BiniLyrics, LRCLib, KuGou and QQ
 * Music), Unison (word- or line-timed, or plain) and YouTube Music's own Lyrics tab (plain), all
 * at once, each failing on its own. lrclib.net itself is asked when Better Lyrics brought
 * nothing from it, and for the original of a slowed or sped up song without timed lyrics.
 */
class LyricsClient(
    private val api: InnerTube,
    private val http: OkHttpClient = api.http,
    private val cache: LyricsCache = MemoryLyricsCache(),
    /** lrclib.net asks clients to say who they are. */
    private val userAgent: String = "Aeri (https://github.com/grapedjuice/ytm-rs)",
    private val unisonUrl: String = UNISON_API,
    private val lrclibUrl: String = LRCLIB_SEARCH,
    proxyUrl: String = LyricsProxy.URL,
    /** How long the first lyrics wait for better ones before they are shown (ms). */
    private val graceMs: Long = 1500,
    /** How long lrclib.net waits for Better Lyrics, which may bring its lyrics along (ms). */
    private val streamWaitMs: Long = 2500,
) {
    private val proxy = LyricsProxy(http, proxyUrl, userAgent)

    /** What the cache has for a song. */
    fun cached(videoId: String): LyricsSet? = cache.get(videoId)

    /**
     * The lyrics of [track] from every source that has some. [durationSec] is the song's
     * length when the track does not carry it. A set where every source answered, and the
     * length is known, is remembered in the cache; others are asked again next time.
     *
     * A slow source holds nothing back: what has come goes to [onPart] after a moment, and
     * again as more comes, each time as an `incomplete` set.
     */
    suspend fun fetch(track: Track, durationSec: Int? = track.duration, onPart: (LyricsSet) -> Unit = {}): LyricsSet {
        cache.get(track.id)?.let { return it }
        val (bare, main) = TitleClean.lyricsNames(track)
        val q = LyricsQuery(track.id, track.title, track.artistLine, track.album?.name, durationSec, bare, main)
        val durMs = (durationSec ?: 0) * 1000
        val got = Gathered(onPart)
        coroutineScope {
            val grace = launch {
                delay(graceMs)
                got.show()
            }
            coroutineScope {
                val stream = launch {
                    got.ask {
                        val s = proxy.fetch(q)
                        if (!s.clean) got.failed()
                        got.stream(s.sources)
                    }
                }
                launch {
                    withTimeoutOrNull(streamWaitMs) { stream.join() }
                    if (!got.hasLrclib) got.ask { got.add(lrclib(bare, main, durMs)) }
                }
                launch { got.ask { got.add(unison(q)) } }
                launch { got.ask { got.add(listOfNotNull(api.youtubeLyrics(track.id))) } }
            }
            LyricsRetime.lookup(q, got.sources())?.let { (title, edit) ->
                got.ask { got.add(listOfNotNull(LyricsRetime.fromLrclib(searchLrclib(title, main), title, main, edit, q.duration!!.toDouble()))) }
            }
            grace.cancelAndJoin()
        }
        val set = LyricsSet(got.sources(), incomplete = !got.complete)
        if (got.complete && durMs > 0) cache.put(track.id, set)
        return set
    }

    /** What the sources have brought so far. */
    private class Gathered(private val onPart: (LyricsSet) -> Unit) {
        private var stream = emptyList<Lyrics>()
        private val others = ArrayList<Lyrics>()
        private var showing = false

        /** Every source answered, if only that it has none. */
        @get:Synchronized
        var complete = true
            private set

        @get:Synchronized
        val hasLrclib: Boolean get() = stream.any { it.provider.lrclib }

        @Synchronized
        fun failed() {
            complete = false
        }

        /** Best first. Better Lyrics' LRCLib goes before one asked for meanwhile. */
        @Synchronized
        fun sources(): List<Lyrics> =
            (stream + if (hasLrclib) others.filter { !it.provider.lrclib } else others).sortedBy { LyricsProvider.ORDER.indexOf(it.provider) }

        @Synchronized
        fun stream(l: List<Lyrics>) {
            stream = l
            part()
        }

        @Synchronized
        fun add(l: List<Lyrics>) {
            others += l
            part()
        }

        /** From here on, what has come is shown. */
        @Synchronized
        fun show() {
            showing = true
            part()
        }

        private fun part() {
            if (!showing) return
            val set = LyricsSet(sources(), incomplete = true)
            if (set.best != null) onPart(set)
        }

        suspend fun ask(what: suspend () -> Unit) {
            try {
                what()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed()
            }
        }
    }

    private suspend fun get(url: okhttp3.HttpUrl): okhttp3.Response? {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        val resp = http.newCall(req).await(10_000)
        if (resp.code == 404) {
            resp.close()
            return null
        }
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            throw ApiError(code, "")
        }
        return resp
    }

    private suspend fun unison(q: LyricsQuery): List<Lyrics> {
        val url = unisonUrl.toHttpUrl().newBuilder()
            .addQueryParameter("v", q.videoId)
            .addQueryParameter("song", q.song)
            .addQueryParameter("artist", q.artist)
            .addQueryParameter("duration", (q.duration ?: 0).toString())
            .apply { if (q.album != null) addQueryParameter("album", q.album) }
            .build()
        val resp = get(url) ?: return emptyList()
        val body = resp.use { it.body.string() }
        return fromUnison(InnerTube.json.parseToJsonElement(body)["data"], q.videoId, (q.duration ?: 0) * 1000)
    }

    /** The best match by bare title and first artist: within 3 s of the song's length, synced over plain. */
    private suspend fun lrclib(title: String, artist: String, durMs: Int): List<Lyrics> {
        if (title.isEmpty() || artist.isEmpty() || durMs == 0) return emptyList()
        return fromLrclib(searchLrclib(title, artist), durMs)
    }

    private suspend fun searchLrclib(title: String, artist: String): List<JsonElement> {
        val url = lrclibUrl.toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .build()
        val resp = get(url) ?: return emptyList()
        val body = resp.use { it.body.string() }
        return InnerTube.json.parseToJsonElement(body).items
    }

    companion object {
        const val UNISON_API = "https://unison.betterlyrics.org/lyrics"
        const val LRCLIB_SEARCH = "https://lrclib.net/api/search"

        private fun nonBlank(v: JsonElement?): String? = v.str?.takeIf { it.isNotBlank() }

        /** A Unison answer's `data`: TTML (word or line timed), LRC (`richsync` is word timed) or plain text. */
        fun fromUnison(data: JsonElement?, videoId: String, durMs: Int): List<Lyrics> {
            val format = data["format"].str
            val text = data["lyrics"].str
            if (format == null || text == null) return emptyList()
            val lyrics: Lyrics? = when (format) {
                "ttml" -> {
                    val t = LyricsParse.ttml(text, durMs)
                    make(if (t.wordSynced) LyricsProvider.UnisonRich else LyricsProvider.UnisonSynced, t.lines, t.language, t.songwriters)
                }
                "lrc" -> make(
                    if (data["syncType"].str == "richsync") LyricsProvider.UnisonWord else LyricsProvider.UnisonSynced,
                    LyricsParse.lrc(text, durMs), data["language"].str, LyricsParse.lrcSongwriters(text),
                )
                "plain" -> make(LyricsProvider.UnisonPlain, LyricsParse.plain(text), null, emptyList())
                else -> null
            }
            val sub = data["submitter"]
            val credit = UnisonCredit(nonBlank(data["videoId"]) ?: videoId, nonBlank(sub["displayName"]), nonBlank(sub["keyId"]))
            return listOfNotNull(lyrics?.copy(credit = credit))
        }

        /** lrclib.net's hits: the closest in length (within 3 s) that is not an instrumental, one with synced lyrics first. */
        fun fromLrclib(hits: List<JsonElement>, durMs: Int): List<Lyrics> {
            fun off(h: JsonElement) = h["duration"].double?.let { abs((it * 1000).toInt() - durMs) } ?: Int.MAX_VALUE
            val best = hits.filter { it["instrumental"].bool != true && off(it) <= 3000 }
                .minWithOrNull(compareBy<JsonElement>({ nonBlank(it["syncedLyrics"]) == null }, { off(it) }))
                ?: return emptyList()
            val out = mutableListOf<Lyrics>()
            nonBlank(best["syncedLyrics"])?.let { t ->
                make(LyricsProvider.LrclibSynced, LyricsParse.lrc(t, durMs), null, LyricsParse.lrcSongwriters(t))?.let { out += it }
            }
            nonBlank(best["plainLyrics"])?.let { t ->
                make(LyricsProvider.LrclibPlain, LyricsParse.plain(t), null, emptyList())?.let { out += it }
            }
            return out
        }

        private val LyricsProvider.lrclib: Boolean get() = this == LyricsProvider.LrclibSynced || this == LyricsProvider.LrclibPlain

        internal fun make(provider: LyricsProvider, lines: List<LyricLine>, language: String?, writers: List<String>): Lyrics? =
            if (lines.isEmpty()) null else Lyrics(lines, LyricsParse.deriveSync(lines), provider, language, writers)
    }
}
