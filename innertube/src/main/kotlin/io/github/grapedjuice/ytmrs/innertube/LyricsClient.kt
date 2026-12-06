package io.github.grapedjuice.ytmrs.innertube

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

/**
 * Finds lyrics for a song from the sources that need no sign-in or web view: Unison
 * (word- or line-timed, or plain), lrclib.net (line-timed, or plain) and YouTube Music's
 * own Lyrics tab (plain). Every source is asked at once and fails on its own.
 */
class LyricsClient(
    private val api: InnerTube,
    private val http: OkHttpClient = api.http,
    private val cache: LyricsCache = MemoryLyricsCache(),
    /** lrclib.net asks clients to say who they are. */
    private val userAgent: String = "ytm-rs-android (https://github.com/grapedjuice/ytm-rs)",
    private val unisonUrl: String = UNISON_API,
    private val lrclibUrl: String = LRCLIB_SEARCH,
) {
    /**
     * The lyrics of [track] from every source that has some. [durationSec] is the song's
     * length when the track does not carry it. A set where every source answered, and the
     * length is known, is remembered in the cache; others are asked again next time.
     */
    suspend fun fetch(track: Track, durationSec: Int? = track.duration): LyricsSet {
        cache.get(track.id)?.let { return it }
        val durMs = (durationSec ?: 0) * 1000
        val (bare, main) = TitleClean.lyricsNames(track)
        val artist = track.artistLine
        val (sources, complete) = coroutineScope {
            val unison = async { runCatching { unison(track.id, track.title, artist, track.album?.name, durationSec) } }
            val lrclib = async { runCatching { lrclib(bare, main, durMs) } }
            val youtube = async { runCatching { listOfNotNull(api.youtubeLyrics(track.id)) } }
            val all = listOf(unison.await(), lrclib.await(), youtube.await())
            all.flatMap { it.getOrDefault(emptyList()) } to all.all { it.isSuccess }
        }
        val set = LyricsSet(sources.sortedBy { LyricsProvider.ORDER.indexOf(it.provider) })
        if (complete && durMs > 0) cache.put(track.id, set)
        return set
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

    private suspend fun unison(videoId: String, song: String, artist: String, album: String?, durationSec: Int?): List<Lyrics> {
        val url = unisonUrl.toHttpUrl().newBuilder()
            .addQueryParameter("v", videoId)
            .addQueryParameter("song", song)
            .addQueryParameter("artist", artist)
            .addQueryParameter("duration", (durationSec ?: 0).toString())
            .apply { if (album != null) addQueryParameter("album", album) }
            .build()
        val resp = get(url) ?: return emptyList()
        val body = resp.use { it.body.string() }
        return fromUnison(InnerTube.json.parseToJsonElement(body)["data"], videoId, (durationSec ?: 0) * 1000)
    }

    /** The best match by bare title and first artist: within 3 s of the song's length, synced over plain. */
    private suspend fun lrclib(title: String, artist: String, durMs: Int): List<Lyrics> {
        if (title.isEmpty() || artist.isEmpty() || durMs == 0) return emptyList()
        val url = lrclibUrl.toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .build()
        val resp = get(url) ?: return emptyList()
        val body = resp.use { it.body.string() }
        return fromLrclib(InnerTube.json.parseToJsonElement(body).items, durMs)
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

        private fun make(provider: LyricsProvider, lines: List<LyricLine>, language: String?, writers: List<String>): Lyrics? =
            if (lines.isEmpty()) null else Lyrics(lines, LyricsParse.deriveSync(lines), provider, language, writers)
    }
}
