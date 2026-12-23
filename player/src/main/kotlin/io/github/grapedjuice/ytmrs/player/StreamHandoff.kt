package io.github.grapedjuice.ytmrs.player

/**
 * With crossfade on two players each load the next song: the one playing, to go on without a
 * gap should the fade not come off, and the one that takes over. This passes what the first one
 * found out about the song's stream on to the second, so YouTube is asked once. Each find is
 * passed on once at most, and never back to the player it came from: trying again always asks
 * again. Any thread.
 */
internal class StreamHandoff<T : Any>(private val now: () -> Long) {
    private class Find<T>(val by: Any, val stream: T, val at: Long)

    private val finds = HashMap<String, Find<T>>()

    /** [by] found the [stream] of the song [id]. */
    @Synchronized
    fun offer(id: String, by: Any, stream: T) {
        finds.values.removeAll { now() - it.at > KEEP_MS }
        finds[id] = Find(by, stream, now())
    }

    /** What another player than [by] found for the song [id] a moment ago, once. */
    @Synchronized
    fun take(id: String, by: Any): T? {
        val find = finds[id] ?: return null
        if (find.by === by) return null
        finds -= id
        return find.stream.takeIf { now() - find.at <= KEEP_MS }
    }

    internal companion object {
        /** Far less than the addresses live. */
        const val KEEP_MS = 5 * 60_000L
    }
}
