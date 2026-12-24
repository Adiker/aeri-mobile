package io.github.grapedjuice.ytmrs.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull

/** Playback that stops by itself is told of once, and each time it does. */
class PlaybackStopsTest {
    private val stops = PlaybackStops()

    /** What a screen does with a stop: takes it, and says so. */
    private fun tell(): PlaybackStop? = stops.untold.value?.also(stops::told)

    @Test fun `a screen made again has nothing to tell`() {
        stops.stopped(StopReason.Songs)
        assertEquals(StopReason.Songs, tell()?.reason)
        assertNull(tell())
        assertNull(tell())
    }

    @Test fun `the same song failing again is told again`() {
        stops.stopped(StopReason.Songs)
        val first = assertNotNull(tell())
        // Play tried it again.
        stops.over()
        stops.stopped(StopReason.Songs)
        assertNotSame(first, assertNotNull(tell()))
    }

    @Test fun `a stop that came meanwhile isn't lost`() {
        stops.stopped(StopReason.Songs)
        val first = assertNotNull(stops.untold.value)
        stops.stopped(StopReason.Offline)
        stops.told(first)
        assertEquals(StopReason.Offline, tell()?.reason)
    }

    @Test fun `it waits for a screen, and is no news once it plays again`() {
        stops.stopped(StopReason.Offline)
        assertNotNull(stops.untold.value)
        stops.over()
        assertNull(tell())
    }

    @Test fun `the network comes before the kind of song`() {
        assertEquals(StopReason.Offline, StopReason.of(online = false, uploaded = true))
        assertEquals(StopReason.Upload, StopReason.of(online = true, uploaded = true))
        assertEquals(StopReason.Songs, StopReason.of(online = true, uploaded = false))
    }
}
