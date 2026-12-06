package io.github.grapedjuice.ytmrs.player

import io.github.grapedjuice.ytmrs.innertube.Track
import kotlin.test.Test
import kotlin.test.assertEquals

class HistoryTest {
    private fun t(id: String) = Track(id, "song $id")

    @Test
    fun newestFirstEachOnce() {
        var h = emptyList<Track>()
        for (id in listOf("a", "b", "c", "a")) h = HistoryList.record(h, t(id))
        assertEquals(listOf("a", "c", "b"), h.map { it.id })
    }

    @Test
    fun keptToItsBound() {
        var h = emptyList<Track>()
        for (i in 0 until HistoryList.MAX + 50) h = HistoryList.record(h, t("s$i"))
        assertEquals(HistoryList.MAX, h.size)
        assertEquals("s${HistoryList.MAX + 49}", h.first().id)
        assertEquals("s50", h.last().id)
        assertEquals(listOf("x", "s249"), HistoryList.record(h, t("x"), max = 2).map { it.id })
    }

    @Test
    fun normalizationOnlyTurnsDown() {
        assertEquals(1f, Normalization.Off.gain(6f))
        assertEquals(1f, Normalization.Normal.gain(-4f))
        assertEquals(1f, Normalization.Normal.gain(null))
        assertEquals(0.5012f, Normalization.Normal.gain(6f), 0.001f)
        // Quiet: a further 5 dB.
        assertEquals(0.2818f, Normalization.Quiet.gain(6f), 0.001f)
        assertEquals(0.5623f, Normalization.Quiet.gain(-2f), 0.001f)
    }

    @Test
    fun playsAreCountedAndTheLeastPlayedGoFirst() {
        var c = emptyMap<String, Int>()
        for (id in listOf("a", "b", "a", "c", "a", "b")) c = HistoryList.count(c, id, max = 3)
        assertEquals(mapOf("a" to 3, "b" to 2, "c" to 1), c)
        c = HistoryList.count(c, "d", max = 3)
        assertEquals(setOf("a", "b", "d"), c.keys)
        assertEquals(1, c["d"])
    }
}
