package io.github.grapedjuice.ytmrs.player.link

import io.github.grapedjuice.ytmrs.link.LinkFail
import kotlin.random.Random

/** How long to wait before connecting to the server again. */
internal object LinkRetries {
    private const val FIRST_MS = 1_000L
    private const val MOST_MS = 60_000L

    /** A connection that lasted this long was a good one: the waits start over. */
    const val HELD_MS = 60_000L

    /**
     * The wait in ms after [tries] in a row that came to nothing, the last because of [why]: a
     * second, then twice as long each time up to a minute, and a quarter more or less so that not
     * everyone comes back at once. Null when trying again would change nothing: then something
     * has to happen first (the app comes into view, the network changes, someone asks for it).
     */
    fun after(tries: Int, why: LinkFail?, random: Random = Random): Long? {
        val wait = when (why) {
            LinkFail.Unpaired, LinkFail.Outdated -> return null
            LinkFail.Busy -> MOST_MS
            else -> minOf(MOST_MS, FIRST_MS shl tries.coerceIn(0, 6))
        }
        return wait * random.nextLong(75, 126) / 100
    }
}
