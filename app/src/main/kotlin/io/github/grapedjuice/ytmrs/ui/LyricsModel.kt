package io.github.grapedjuice.ytmrs.ui

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
import io.github.grapedjuice.ytmrs.innertube.InnerTube
import io.github.grapedjuice.ytmrs.innertube.Lyrics
import io.github.grapedjuice.ytmrs.innertube.LyricsClient
import io.github.grapedjuice.ytmrs.innertube.LyricsProvider
import io.github.grapedjuice.ytmrs.innertube.LyricsSet
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.Translator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The Lyrics options that hold for every song. */
data class LyricsOptions(
    /** 0 to 4: 0.8, 0.9, 1, 1.12 or 1.25 times the base size. */
    val size: Int = 2,
    val wordSync: Boolean = true,
    val center: Boolean = false,
    val romanization: Boolean = true,
    val translation: Boolean = false,
    /** The language to translate into (a code from [TRANSLATE_LANGUAGES]); null: English. */
    val translationLang: String? = null,
    val keepScreenOn: Boolean = false,
    /** Added to every song's own timing offset, in ms (Settings > Lyrics > Timing offset). */
    val globalOffsetMs: Int = 0,
) {
    /** The language lines are translated into. */
    val target: String get() = translationLang ?: DEFAULT_TARGET

    val scale: Float get() = SIZES[size.coerceIn(0, SIZES.lastIndex)]

    companion object {
        val SIZES = listOf(0.8f, 0.9f, 1f, 1.12f, 1.25f)
        const val DEFAULT_TARGET = "en"

        /** The languages to translate into, as the desktop app lists them. */
        val TRANSLATE_LANGUAGES = listOf(
            "en", "es", "de", "ja", "fr", "pt", "pt-PT", "ru", "it", "nl", "pl", "uk", "tr", "ar", "he", "hi", "id", "vi", "th", "ko", "zh-CN", "zh-TW",
        )
    }
}

/** A song's own lyrics settings: the timing offset and the chosen source. */
data class SongLyricsPrefs(val offsetMs: Int = 0, val source: LyricsProvider? = null)

/**
 * Lyrics for the songs that play: fetched off the main thread from every source at once,
 * remembered on disk, and the options (global and per song), saved as preferences.
 */
class LyricsModel(context: Context, api: InnerTube, private val scope: CoroutineScope) {
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val diskCache = DiskLyricsCache({ File(context.cacheDir, "lyrics") })
    private val client = LyricsClient(api, cache = diskCache)
    private val translator = Translator(api.http)

    /** Machine translations kept for the session, by song, source and language (a failed or partial answer is not kept). */
    private val machine = object : LinkedHashMap<String, List<String?>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String?>>?): Boolean = size > 24
    }
    private val prefs by lazy { context.getSharedPreferences("lyrics", Context.MODE_PRIVATE) }

    /** A song's lyrics so far, the lookup that is on, and when the last one began (ms). */
    private class Song {
        val load = MutableStateFlow<Load<LyricsSet>>(Load.Loading)
        var job: Job? = null
        var askedAt = 0L

        /** Every source answered and there are lyrics. */
        val done: Boolean get() = (load.value as? Load.Ready)?.value?.let { !it.incomplete && it.sources.isNotEmpty() } == true
    }

    private val sets = object : LinkedHashMap<String, Song>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Song>?): Boolean = size > 8
    }

    private val _options = MutableStateFlow(LyricsOptions())
    val options: StateFlow<LyricsOptions> = _options.asStateFlow()

    private val _songs = MutableStateFlow<Map<String, SongLyricsPrefs>>(emptyMap())
    val songs: StateFlow<Map<String, SongLyricsPrefs>> = _songs.asStateFlow()

    init {
        scope.launch {
            val (o, s) = withContext(disk) {
                val o = LyricsOptions(
                    size = prefs.getInt(SIZE, 2).coerceIn(0, LyricsOptions.SIZES.lastIndex),
                    wordSync = prefs.getBoolean(WORD, true),
                    center = prefs.getBoolean(CENTER, false),
                    romanization = prefs.getBoolean(ROMAN, true),
                    translation = prefs.getBoolean(TRANS, false),
                    translationLang = prefs.getString(TRANS_LANG, null),
                    keepScreenOn = prefs.getBoolean(KEEP, false),
                    globalOffsetMs = prefs.getInt(GLOBAL_OFS, 0).coerceIn(-LyricsTiming.MAX_OFFSET_MS, LyricsTiming.MAX_OFFSET_MS),
                )
                val songs = HashMap<String, SongLyricsPrefs>()
                for ((k, v) in prefs.all) {
                    when {
                        k.startsWith(OFS) -> (v as? Int)?.let { songs[k.removePrefix(OFS)] = (songs[k.removePrefix(OFS)] ?: SongLyricsPrefs()).copy(offsetMs = it) }
                        k.startsWith(SRC) -> (v as? String)?.let { name ->
                            val p = LyricsProvider.entries.firstOrNull { it.name == name } ?: return@let
                            songs[k.removePrefix(SRC)] = (songs[k.removePrefix(SRC)] ?: SongLyricsPrefs()).copy(source = p)
                        }
                    }
                }
                o to songs
            }
            _options.value = o
            // Changes made while this loaded win.
            _songs.value = s + _songs.value
        }
    }

    /** What the lyrics cache takes on disk, in bytes. */
    suspend fun cacheBytes(): Long = withContext(disk) { diskCache.bytes() }

    /** Empties the lyrics cache: songs fetch their lyrics again. */
    suspend fun clearCache() {
        withContext(disk) { diskCache.clear() }
        sets.clear()
    }

    private fun song(id: String): Song = sets.getOrPut(id) { Song() }

    /** [track]'s lyrics as they come; [look] gets them. */
    fun forSong(track: Track): StateFlow<Load<LyricsSet>> = song(track.id).load

    /**
     * Gets [track]'s lyrics: the kept ones at once, else from every source after [settled]
     * returns. Cancelled before that (the song was skipped), nobody is asked. A song that had
     * none, or where a source did not answer, is looked up again when it is wanted again, but
     * not within a minute; what is shown of it stays meanwhile. [length] finds the song's
     * length in seconds when the track does not say.
     */
    suspend fun look(track: Track, settled: suspend () -> Unit, length: suspend () -> Int?) {
        val s = song(track.id)
        if (s.job?.isActive == true || s.done) return
        if (s.askedAt != 0L && s.load.value is Load.Ready && SystemClock.elapsedRealtime() - s.askedAt < ASK_AGAIN_MS) return
        withContext(disk) { client.cached(track.id) }?.let {
            s.load.value = Load.Ready(it)
            return
        }
        settled()
        if (s.job?.isActive == true) return
        s.askedAt = SystemClock.elapsedRealtime()
        s.job = scope.launch {
            val had = (s.load.value as? Load.Ready)?.value?.takeIf { it.best != null }
            if (had == null) s.load.value = Load.Loading
            s.load.value = try {
                val set = withContext(Dispatchers.IO) {
                    client.fetch(track, track.duration ?: length()) { part -> if (had == null) s.load.value = Load.Ready(part) }
                }
                Load.Ready(if (set.best == null && had != null) had else set)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Failed(AppModel.messageFor(e))
            }
        }
    }

    /**
     * [lyrics] with its lines translated into [target]: a translation the lyrics ship (that
     * language, or its base language) is used as it is, and the lines without one are translated
     * by Unison, or Google when it can't (as the desktop app does). The lyrics as they are when
     * nothing could be had.
     */
    suspend fun withTranslation(lyrics: Lyrics, videoId: String, target: String): Lyrics {
        val need = LyricsTranslation.missing(lyrics, target)
        if (need.isEmpty()) return LyricsTranslation.apply(lyrics, target, emptyMap())
        val key = "$videoId|${lyrics.provider.name}|$target"
        val got = synchronized(machine) { machine[key] } ?: withContext(Dispatchers.IO) {
            translator.translate(need.map { lyrics.lines[it].text }, target, lyrics.language)
        }.also { r ->
            // Only a whole answer is kept: a failure is asked again next time.
            if (r.any { it != null }) synchronized(machine) { machine[key] = r }
        }
        return LyricsTranslation.apply(lyrics, target, need.zip(got).toMap())
    }

    /** The lyrics to show from [set] for [videoId]: the chosen source if it has any, else the best. */
    fun pick(set: LyricsSet, videoId: String): Lyrics? {
        val chosen = _songs.value[videoId]?.source
        return chosen?.let { p -> set.sources.firstOrNull { it.provider == p && it.usable } } ?: set.best
    }

    fun setOptions(change: (LyricsOptions) -> LyricsOptions) {
        val o = change(_options.value)
        _options.value = o
        scope.launch(disk) {
            prefs.edit {
                putInt(SIZE, o.size)
                putBoolean(WORD, o.wordSync)
                putBoolean(CENTER, o.center)
                putBoolean(ROMAN, o.romanization)
                putBoolean(TRANS, o.translation)
                putString(TRANS_LANG, o.translationLang)
                putBoolean(KEEP, o.keepScreenOn)
                putInt(GLOBAL_OFS, o.globalOffsetMs)
            }
        }
    }

    fun setOffset(videoId: String, ms: Int) {
        val now = _songs.value[videoId] ?: SongLyricsPrefs()
        _songs.value = _songs.value + (videoId to now.copy(offsetMs = ms))
        scope.launch(disk) { prefs.edit { if (ms == 0) remove(OFS + videoId) else putInt(OFS + videoId, ms) } }
    }

    fun setSource(videoId: String, provider: LyricsProvider) {
        val now = _songs.value[videoId] ?: SongLyricsPrefs()
        _songs.value = _songs.value + (videoId to now.copy(source = provider))
        scope.launch(disk) { prefs.edit { putString(SRC + videoId, provider.name) } }
    }

    private companion object {
        const val ASK_AGAIN_MS = 60_000L
        const val SIZE = "size"
        const val WORD = "wordSync"
        const val CENTER = "center"
        const val ROMAN = "romanization"
        const val TRANS = "translation"
        const val TRANS_LANG = "translationLang"
        const val KEEP = "keepScreenOn"
        const val GLOBAL_OFS = "globalOffset"
        const val OFS = "ofs:"
        const val SRC = "src:"
    }
}
