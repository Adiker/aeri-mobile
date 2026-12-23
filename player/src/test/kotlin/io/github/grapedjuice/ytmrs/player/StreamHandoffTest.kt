package io.github.grapedjuice.ytmrs.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StreamHandoffTest {
    private var now = 1_000L
    private val handoff = StreamHandoff<String> { now }
    private val one = Any()
    private val two = Any()

    @Test fun `the other player gets it, once`() {
        handoff.offer("song", one, "stream")
        assertNull(handoff.take("other", two))
        assertEquals("stream", handoff.take("song", two))
        assertNull(handoff.take("song", two), "trying again asks again")
    }

    @Test fun `never the one that found it`() {
        handoff.offer("song", one, "stream")
        assertNull(handoff.take("song", one))
        assertEquals("stream", handoff.take("song", two), "still there for the other")
    }

    @Test fun `not after a while`() {
        handoff.offer("song", one, "stream")
        now += StreamHandoff.KEEP_MS + 1
        assertNull(handoff.take("song", two))
    }
}
