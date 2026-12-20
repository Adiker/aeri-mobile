package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.innertube.LyricLine
import io.github.grapedjuice.ytmrs.innertube.Lyrics
import io.github.grapedjuice.ytmrs.innertube.LyricsProvider
import io.github.grapedjuice.ytmrs.innertube.LyricsSync
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class LyricsTranslationTest {
    private fun line(text: String, vararg t: Pair<String, String>, instrumental: Boolean = false) =
        LyricLine(0, 1000, text, translations = mapOf(*t), instrumental = instrumental)

    private val lyrics = Lyrics(
        listOf(
            line("one", "pt" to "um"),
            line("two"),
            line("♪"),
            line("", instrumental = true),
            line("three", "en" to "three!"),
        ),
        LyricsSync.Line, LyricsProvider.UnisonSynced,
    )

    @Test
    fun aShippedTranslationMatchesTheLanguageOrItsBase() {
        assertEquals("um", LyricsTranslation.shipped(lyrics.lines[0], "pt"))
        assertEquals("um", LyricsTranslation.shipped(lyrics.lines[0], "pt-PT"))
        assertNull(LyricsTranslation.shipped(lyrics.lines[0], "es"))
        assertEquals("three!", LyricsTranslation.shipped(lyrics.lines[4], "en"))
    }

    @Test
    fun onlySungLinesWithoutAShippedTranslationAreAskedFor() {
        assertEquals(listOf(1, 4), LyricsTranslation.missing(lyrics, "pt"))
        assertEquals(listOf(0, 1), LyricsTranslation.missing(lyrics, "en"))
    }

    @Test
    fun machineTranslationsFillTheGapsAndShippedOnesStay() {
        val out = LyricsTranslation.apply(lyrics, "pt", mapOf(1 to "dois", 4 to null))
        assertEquals("um", out.lines[0].translations["pt"])
        assertEquals("dois", out.lines[1].translations["pt"])
        assertNull(out.lines[4].translations["pt"])
        // The other languages a line shipped are kept.
        assertEquals("three!", out.lines[4].translations["en"])
        assertEquals("dois", translationOf(out.lines[1], "pt"))
    }
}
