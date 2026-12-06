package io.github.grapedjuice.ytmrs.ui

import android.content.Context
import androidx.core.content.edit
import io.github.grapedjuice.ytmrs.innertube.InnerTube
import io.github.grapedjuice.ytmrs.innertube.Lyrics
import io.github.grapedjuice.ytmrs.innertube.LyricsCache
import io.github.grapedjuice.ytmrs.innertube.LyricsClient
import io.github.grapedjuice.ytmrs.innertube.LyricsProvider
import io.github.grapedjuice.ytmrs.innertube.LyricsSet
import io.github.grapedjuice.ytmrs.innertube.MemoryLyricsCache
import io.github.grapedjuice.ytmrs.innertube.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Fetched lyrics kept as files in the app's cache folder, one per song, so reopening a song's
 * lyrics is instant even after a restart. Read and written only off the main thread (the
 * lyrics client calls it from inside its fetch). Keeps the newest [max] songs.
 */
class DiskLyricsCache(dir: () -> File, private val max: Int = 300) : LyricsCache {
    private val folder by lazy { dir().also { it.mkdirs() } }
    private val memory = MemoryLyricsCache(16)

    private fun file(videoId: String) = File(folder, videoId.filter { it.isLetterOrDigit() || it == '-' || it == '_' } + ".json")

    override fun get(videoId: String): LyricsSet? {
        memory.get(videoId)?.let { return it }
        val f = file(videoId)
        if (!f.isFile) return null
        return runCatching { InnerTube.json.decodeFromString(LyricsSet.serializer(), f.readText()) }.getOrNull()
            ?.also { memory.put(videoId, it) }
    }

    override fun put(videoId: String, set: LyricsSet) {
        memory.put(videoId, set)
        try {
            file(videoId).writeText(InnerTube.json.encodeToString(LyricsSet.serializer(), set))
            val files = folder.listFiles() ?: return
            if (files.size > max) files.sortedBy { it.lastModified() }.take(files.size - max).forEach { it.delete() }
        } catch (_: java.io.IOException) {
            // A full disk only costs the cache.
        }
    }

    /** What the saved lyrics take on disk, in bytes. Reads the disk. */
    fun bytes(): Long = folder.listFiles()?.sumOf { it.length() } ?: 0L

    /** Forgets every saved lyric. Writes the disk. */
    fun clear() {
        memory.clear()
        folder.listFiles()?.forEach { it.delete() }
    }
}

/** The Lyrics options that hold for every song. */
data class LyricsOptions(
    /** 0 to 4: 0.8, 0.9, 1, 1.12 or 1.25 times the base size. */
    val size: Int = 2,
    val wordSync: Boolean = true,
    val center: Boolean = false,
    val romanization: Boolean = true,
    val translation: Boolean = false,
    /** The translation's language, when the lyrics carry several. */
    val translationLang: String? = null,
    val keepScreenOn: Boolean = false,
) {
    val scale: Float get() = SIZES[size.coerceIn(0, SIZES.lastIndex)]

    companion object {
        val SIZES = listOf(0.8f, 0.9f, 1f, 1.12f, 1.25f)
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
    private val prefs by lazy { context.getSharedPreferences("lyrics", Context.MODE_PRIVATE) }

    private val sets = object : LinkedHashMap<String, MutableStateFlow<Load<LyricsSet>>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MutableStateFlow<Load<LyricsSet>>>?): Boolean = size > 8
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

    /** [track]'s lyrics from every source; fetched the first time it is asked for, and after a failure or an empty answer. */
    fun forSong(track: Track): StateFlow<Load<LyricsSet>> {
        sets[track.id]?.let { f ->
            val v = f.value
            if (v is Load.Loading || (v is Load.Ready && v.value.sources.isNotEmpty())) return f
        }
        val f = MutableStateFlow<Load<LyricsSet>>(Load.Loading)
        sets[track.id] = f
        scope.launch {
            f.value = try {
                Load.Ready(withContext(Dispatchers.IO) { client.fetch(track) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Failed(AppModel.messageFor(e))
            }
        }
        return f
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
        const val SIZE = "size"
        const val WORD = "wordSync"
        const val CENTER = "center"
        const val ROMAN = "romanization"
        const val TRANS = "translation"
        const val TRANS_LANG = "translationLang"
        const val KEEP = "keepScreenOn"
        const val OFS = "ofs:"
        const val SRC = "src:"
    }
}
