package io.github.grapedjuice.ytmrs.innertube

import kotlinx.serialization.Serializable

/** How much of the lyrics is timed. */
@Serializable
enum class LyricsSync { None, Line, Word }

/**
 * Where lyrics came from, in the order the app prefers them: word-timed first, then
 * line-timed, then plain text.
 */
@Serializable
enum class LyricsProvider(val key: String) {
    UnisonRich("unison-richsynced"),
    UnisonWord("unison-wordsynced"),
    UnisonSynced("unison-synced"),
    LrclibSynced("lrclib-synced"),
    UnisonPlain("unison-plain"),
    LrclibPlain("lrclib-plain"),
    YoutubePlain("yt-lyrics"),
    ;

    companion object {
        /** Highest priority first. */
        val ORDER: List<LyricsProvider> = entries
    }
}

/** A word or syllable of a line, with when it is sung. */
@Serializable
data class LyricWord(
    val startMs: Int,
    val endMs: Int,
    val text: String,
    /** Background vocals, drawn under the line. */
    val background: Boolean = false,
)

@Serializable
data class LyricLine(
    val startMs: Int,
    val endMs: Int,
    val text: String,
    /** Empty for line-timed and plain lyrics. */
    val words: List<LyricWord> = emptyList(),
    /** The singer: `v1`, `v2`, ... or `v1000` for everyone. */
    val agent: String? = null,
    /** A gap of more than five seconds nobody sings over. */
    val instrumental: Boolean = false,
    /** Translations that came with the lyrics, by language. */
    val translations: Map<String, String> = emptyMap(),
    val romanization: String? = null,
    val romanWords: List<LyricWord> = emptyList(),
)

/** Unison asks every app to credit it, and who submitted the lyrics, with links. */
@Serializable
data class UnisonCredit(
    val videoId: String,
    val submitterName: String? = null,
    val submitterKey: String? = null,
) {
    val songUrl: String get() = "https://unison.betterlyrics.org/song/$videoId"
    val submitterUrl: String? get() = submitterKey?.let { "https://unison.betterlyrics.org/curator/$it" }
}

/** One source's lyrics for a song. Serializable: the app keeps it in its own cache. */
@Serializable
data class Lyrics(
    val lines: List<LyricLine>,
    val sync: LyricsSync,
    val provider: LyricsProvider,
    val language: String? = null,
    val songwriters: List<String> = emptyList(),
    val credit: UnisonCredit? = null,
    /** The source's own attribution line ("Source: ..."), when it gives one. */
    val source: String? = null,
) {
    /** Some line is sung and has words. */
    val usable: Boolean get() = lines.any { !it.instrumental && it.text.isNotBlank() }
}

/** Every source that had lyrics for a song. */
@Serializable
data class LyricsSet(val sources: List<Lyrics> = emptyList()) {
    fun get(provider: LyricsProvider): Lyrics? = sources.firstOrNull { it.provider == provider }

    /** The usable lyrics of the best source, by [LyricsProvider.ORDER]. */
    val best: Lyrics?
        get() = LyricsProvider.ORDER.firstNotNullOfOrNull { p -> sources.firstOrNull { it.provider == p && it.usable } }
}

/** Where fetched lyrics are remembered; the app can back it with a file or a database. */
interface LyricsCache {
    fun get(videoId: String): LyricsSet?
    fun put(videoId: String, set: LyricsSet)
}

/** The last few songs' lyrics, in memory. */
class MemoryLyricsCache(private val capacity: Int = 8) : LyricsCache {
    private val map = object : LinkedHashMap<String, LyricsSet>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsSet>?): Boolean = size > capacity
    }

    @Synchronized override fun get(videoId: String): LyricsSet? = map[videoId]

    @Synchronized override fun put(videoId: String, set: LyricsSet) {
        map[videoId] = set
    }

    @Synchronized fun clear() = map.clear()
}
