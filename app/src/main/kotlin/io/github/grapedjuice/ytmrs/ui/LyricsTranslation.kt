package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.innertube.LyricLine
import io.github.grapedjuice.ytmrs.innertube.Lyrics
import io.github.grapedjuice.ytmrs.innertube.TranslateParse

/** Which lyric lines need a machine translation into a language, and putting the translations in. Pure, so it is tested. */
object LyricsTranslation {
    /** The translation the line ships in [target], or in its base language ("pt" for "pt-PT"); null when it has none. */
    fun shipped(line: LyricLine, target: String): String? {
        val exact = line.translations[target]?.takeIf { it.isNotBlank() }
        if (exact != null) return exact
        return line.translations.entries.firstOrNull { TranslateParse.sameLanguage(it.key, target) && it.value.isNotBlank() }?.value
    }

    /** The indices of the sung lines with no shipped translation into [target]: what is asked for. */
    fun missing(lyrics: Lyrics, target: String): List<Int> =
        lyrics.lines.indices.filter { i ->
            val l = lyrics.lines[i]
            !l.instrumental && l.text.isNotBlank() && l.text.trim() != "\u266a" && shipped(l, target) == null
        }

    /** [lyrics] with each line's translation into [target] stored under it: the shipped one, else [machine]'s (by line index). */
    fun apply(lyrics: Lyrics, target: String, machine: Map<Int, String?>): Lyrics =
        lyrics.copy(
            lines = lyrics.lines.mapIndexed { i, l ->
                val t = shipped(l, target) ?: machine[i]?.takeIf { it.isNotBlank() }
                if (t == null) l else l.copy(translations = l.translations + (target to t))
            },
        )
}
