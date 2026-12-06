package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistOpsTest {
    private fun t(id: String) = Track(id, "song $id", artists = listOf(Link("artist", "UC$id")), duration = 200, thumbs = listOf(Thumb("https://x/$id.jpg", 60, 60)), explicit = id == "e")

    private fun one(vararg ids: String): List<LocalPlaylist> =
        PlaylistOps.create(emptyList(), "p", "Mine", 1L, ids.map { t(it) })

    private fun ids(all: List<LocalPlaylist>) = all.first { it.id == "p" }.tracks.map { it.id }

    @Test
    fun createCleansTheNameAndSkipsBlank() {
        val all = PlaylistOps.create(emptyList(), "p", "  Road   trip \n", 5L)
        assertEquals("Road trip", all.single().name)
        assertEquals(5L, all.single().created)
        val none = PlaylistOps.create(all, "q", "   ", 6L)
        assertSame(all, none)
        val long = PlaylistOps.create(emptyList(), "p", "x".repeat(400), 1L)
        assertEquals(PlaylistOps.MAX_NAME, long.single().name.length)
    }

    @Test
    fun newestFirst() {
        val a = PlaylistOps.create(emptyList(), "a", "A", 1L)
        val b = PlaylistOps.create(a, "b", "B", 2L)
        assertEquals(listOf("b", "a"), b.map { it.id })
    }

    @Test
    fun addKeepsOneOfEach() {
        var all = one("a")
        all = PlaylistOps.add(all, "p", t("b"), 2L)
        all = PlaylistOps.add(all, "p", t("a"), 3L)
        assertEquals(listOf("a", "b"), ids(all))
        assertEquals(2L, all.single().updated)
        // Another playlist's id changes nothing.
        assertEquals(all, PlaylistOps.add(all, "other", t("c"), 4L))
    }

    @Test
    fun removeMoveAndInsertBack() {
        var all = one("a", "b", "c", "d")
        all = PlaylistOps.move(all, "p", 0, 2, 2L)
        assertEquals(listOf("b", "c", "a", "d"), ids(all))
        all = PlaylistOps.move(all, "p", 3, 0, 3L)
        assertEquals(listOf("d", "b", "c", "a"), ids(all))
        // Out of range: unchanged.
        assertEquals(ids(all), ids(PlaylistOps.move(all, "p", 0, 9, 4L)))
        val removed = PlaylistOps.remove(all, "p", 1, 5L)
        assertEquals(listOf("d", "c", "a"), ids(removed))
        assertEquals(listOf("d", "b", "c", "a"), ids(PlaylistOps.insert(removed, "p", 1, t("b"), 6L)))
        assertEquals(ids(all), ids(PlaylistOps.remove(all, "p", 7, 5L)))
    }

    @Test
    fun renameAndDelete() {
        var all = one("a")
        all = PlaylistOps.rename(all, "p", " New name ", 9L)
        assertEquals("New name", all.single().name)
        assertEquals("New name", PlaylistOps.rename(all, "p", "", 10L).single().name)
        assertTrue(PlaylistOps.delete(all, "p").isEmpty())
    }

    @Test
    fun savedAndReadBack() {
        val all = PlaylistOps.create(one("a", "e"), "q", "Second", 7L)
        val back = PlaylistOps.decode(PlaylistOps.encode(all))
        assertEquals(all, back)
    }

    @Test
    fun reorderThenRemoveThenUndoActsOnTheSwipedSong() {
        // [Bed, Dance, Heels]; Heels dragged to the top, then swiped away, then Undo.
        var all = one("bed", "dance", "heels")
        all = PlaylistOps.move(all, "p", 2, 0, 2L)
        assertEquals(listOf("heels", "bed", "dance"), ids(all))
        var at = -1
        all = PlaylistOps.removeSong(all, "p", "heels", 3L) { at = it }
        assertEquals(0, at)
        assertEquals(listOf("bed", "dance"), ids(all))
        all = PlaylistOps.insert(all, "p", at, t("heels"), 4L)
        assertEquals(listOf("heels", "bed", "dance"), ids(all))
        // Undo pressed twice does not make a second copy.
        assertEquals(listOf("heels", "bed", "dance"), ids(PlaylistOps.insert(all, "p", at, t("heels"), 5L)))
        // A song that is gone already is not removed again, and nothing else is.
        var called = false
        val same = PlaylistOps.removeSong(PlaylistOps.removeSong(all, "p", "bed", 6L), "p", "bed", 7L) { called = true }
        assertEquals(listOf("heels", "dance"), ids(same))
        assertTrue(!called)
    }
}
