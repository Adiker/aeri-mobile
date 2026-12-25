package io.github.grapedjuice.ytmrs.player.link

import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.link.LinkCaps
import io.github.grapedjuice.ytmrs.link.LinkState
import io.github.grapedjuice.ytmrs.link.LinkView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinkAheadTest {
    private fun computer(id: String, song: String?, on: Boolean = true, jam: Boolean = false, caps: Set<String> = setOf(LinkCaps.PLAY)) =
        ComputerState(Computer(id, id, emptyList()), on = on, caps = caps, remote = RemoteView(LinkView(LinkState(track = song?.let { Track(it, it) }, jam = jam), at = 0)))

    private fun song(vararg computers: ComputerState, picked: String? = null) = LinkAhead.song(LinkNow(computers = computers.toList(), picked = picked))?.id

    @Test
    fun `the picked computer's song comes first`() {
        assertEquals("b", song(computer("1", "a"), computer("2", "b"), picked = "2"))
        assertEquals("a", song(computer("1", "a"), computer("2", null), picked = "2"))
        assertEquals("b", song(computer("1", null), computer("2", "b")))
    }

    @Test
    fun `only a song that can move here`() {
        assertNull(song())
        assertNull(song(computer("1", "a", on = false)))
        assertNull(song(computer("1", "a", jam = true)))
        assertNull(song(computer("1", "a", caps = setOf(LinkCaps.REMOTE))))
    }
}
