package io.github.grapedjuice.ytmrs.player.link

/** How long to wait before trying to connect to a computer again. */
internal object LinkRetries {
    private val WAITS = longArrayOf(1_000, 2_000, 5_000, 10_000)

    /**
     * The wait in ms after [tries] in a row that came to nothing. Null then: a computer that is
     * off is left alone until something changes (its list is looked at, the app comes back into
     * view, the network changes).
     */
    fun after(tries: Int): Long? = WAITS.getOrNull(tries)
}
