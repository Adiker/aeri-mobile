package io.github.grapedjuice.ytmrs.player.link

import io.github.grapedjuice.ytmrs.link.LinkCmd
import io.github.grapedjuice.ytmrs.link.LinkHandover
import io.github.grapedjuice.ytmrs.link.LinkIn
import io.github.grapedjuice.ytmrs.link.LinkQueue
import io.github.grapedjuice.ytmrs.link.LinkState
import io.github.grapedjuice.ytmrs.link.LinkWire
import io.github.grapedjuice.ytmrs.player.SavedQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The phone's own player, as far as moving the music to a computer and back needs it. */
internal interface LinkHost {
    /** Play is on, whether or not the song has loaded. */
    val playing: Boolean

    /** The song has loaded: it can start at once. */
    val ready: Boolean

    /** The song can be heard. */
    val sounding: Boolean

    /** It stopped on an error. */
    val failed: Boolean
    val songId: String?
    val positionMs: Long

    /** What is queued and where it is, or null for nothing. */
    fun queue(): SavedQueue?

    /** Puts [queue] in the place of what there is, and plays it if [play]. */
    fun load(queue: SavedQueue, play: Boolean)

    /** Plays what is loaded, from [at] in the song when given. One that failed is loaded again. */
    fun start(at: Long?)

    /** Pauses, wherever it plays: a speaker it casts to gives the music back, and it stands on the phone. */
    fun pause()
}

/** How moving the music went. */
internal enum class MoveEnd {
    Done,

    /** It could not play there: it goes on where it was. */
    Failed,

    /** The computer is in a jam, which has a queue of its own. */
    Jam,

    /** The speaker it was to go on to would not play it, and that has been said. */
    NoSpeaker,
}

/**
 * Moving the music between the phone and a computer. One side only stops once the song runs on
 * the other, so whatever goes wrong, it is never gone from both. Nor does it stay on both: a
 * computer that may not have heard that it should stop is told so again when it is back ([heard]).
 */
internal class LinkMoves(
    private val now: () -> Long,
    private val waitMs: Long = LinkHandover.WAIT_MS,
    private val startMs: Long = START_MS,
) {
    /** A computer that was to stop playing [songs] with the command [n], sent through [remote], and has not said yet that it did. */
    private class Owed(val remote: LinkRemote, val n: Long, val songs: Set<String>, val until: Long)

    private var owed: Owed? = null

    /** The music is to play here: the computer stops, now or when it is back. */
    private fun stop(remote: LinkRemote, queue: LinkQueue) {
        val n = remote.ask(LinkCmd.Pause)
        owed = Owed(remote, n, queue.items.mapTo(HashSet()) { it.id }, now() + OWED_MS)
    }

    /**
     * A computer said through [remote] what it plays: [state]. The connection may have gone
     * before it heard that it should stop, and it then plays on along with the phone. On the
     * first word of the next connection it is told once more, if it still plays that music.
     */
    fun heard(remote: LinkRemote, state: LinkState) {
        val o = owed ?: return
        if (o.remote.computer != remote.computer) return
        if (o.remote === remote) {
            if (state.cmd >= o.n) owed = null
            return
        }
        owed = null
        if (now() < o.until && (state.playing || state.loading) && state.track?.id in o.songs) remote.ask(LinkCmd.Pause)
    }

    /** Whether [computer] is wanted back, to be told to stop. */
    fun waitsFor(computer: String): Boolean = owed?.let { it.remote.computer == computer && now() < it.until } ?: false

    /** Nothing is owed by a computer the music moves to or from anew. */
    private fun anew(remote: LinkRemote) {
        if (owed?.remote?.computer == remote.computer) owed = null
    }

    /** Plays what [host] has on the computer, from where it is. */
    suspend fun toComputer(host: LinkHost, remote: LinkRemote): MoveEnd {
        anew(remote)
        val mine = LinkQueues.toComputer(host.queue() ?: return MoveEnd.Failed, host.playing)
        val end = give(mine, remote)
        // It may still start later, or have started when the connection went, with the phone playing on.
        if (mine.playing && (end == null || (end == MoveEnd.Failed && remote.over))) stop(remote, mine)
        if (end != MoveEnd.Done) return end ?: MoveEnd.Failed
        if (!mine.playing) return end.also { host.pause() }
        val here = host.positionMs
        val same = host.songId == mine.items[mine.index].id
        host.pause()
        // It started late: once more to where the phone got.
        val there = remote.view.playing?.positionAt(now())
        if (same && there != null) LinkHandover.catchUp(here, there)?.let { remote.ask(LinkCmd.Seek(it)) }
        return end
    }

    /** Has the computer play [queue]. Null when it did not say no, but has not started in time either. */
    suspend fun give(queue: LinkQueue, remote: LinkRemote): MoveEnd? {
        val n = remote.next()
        // Null for a song that is only on the phone.
        val message = LinkWire.give(n, queue) ?: return MoveEnd.Failed
        val id = queue.items[queue.index].id
        return remote.answer(waitMs, message) { m ->
            when {
                m is LinkIn.No && (m.n == null || m.n == n) -> refused(m)
                m is LinkIn.State && LinkHandover.arrived(m.state, n, id, queue.playing) -> MoveEnd.Done
                else -> null
            }
        }
    }

    /**
     * Plays what the computer has on [host], from where it is. With [speaker] the phone makes no
     * sound: it holds the music for a speaker or TV to take, which that tries, to play or paused
     * as it was on the computer, and says whether it could.
     */
    suspend fun toPhone(host: LinkHost, remote: LinkRemote, hideExplicit: Boolean, speaker: (suspend (play: Boolean) -> Boolean)? = null): MoveEnd {
        anew(remote)
        val n = remote.next()
        val answer = remote.answer<Any>(waitMs, LinkWire.take(n)) { m ->
            when {
                m is LinkIn.No && (m.n == null || m.n == n) -> refused(m)
                m is LinkIn.Give && m.re == n -> m.queue
                else -> null
            }
        }
        if (answer is MoveEnd) return answer
        val theirs = answer as? LinkQueue ?: return MoveEnd.Failed
        val queue = LinkQueues.toPhone(theirs, hideExplicit) ?: return MoveEnd.Failed
        val before = host.queue()
        host.load(queue, false)
        val started = when {
            speaker != null -> speaker(theirs.playing)
            // Paused there, it is paused here: nothing to wait for.
            !theirs.playing -> true
            else -> starts(host, remote, theirs, queue.items[queue.index].track.id)
        }
        if (!started) {
            // The computer never stopped. What was here comes back, for later.
            if (before != null) host.load(before, false) else host.pause()
            return if (speaker != null) MoveEnd.NoSpeaker else MoveEnd.Failed
        }
        if (theirs.playing) stop(remote, theirs)
        return MoveEnd.Done
    }

    /**
     * Plays what was loaded once it can, from where the computer has got to with it by then, and
     * waits for it to be heard: false when it can't be, or takes too long. A song that failed is
     * played as well: only for music that plays is another address of it looked for. When that
     * comes to nothing the phone goes on to the next song: not the one that was to move, [song].
     */
    private suspend fun starts(host: LinkHost, remote: LinkRemote, theirs: LinkQueue, song: String): Boolean = withTimeoutOrNull(startMs) {
        while (!host.ready && !host.failed) delay(POLL_MS)
        val there = remote.view.playing?.takeIf { it.state.playing && it.state.track?.id == song }
        host.start(there?.positionAt(now())?.takeIf { it > theirs.pos })
        while (!host.sounding && !host.failed && host.songId == song) delay(POLL_MS)
        host.sounding && host.songId == song
    } ?: false

    private fun refused(m: LinkIn.No): MoveEnd = if (m.code == JAM) MoveEnd.Jam else MoveEnd.Failed

    companion object {
        /** Why a computer in a jam turns something down. */
        const val JAM = "jam"

        /** How long a song may take to start on the phone. */
        private const val START_MS = 15_000L
        private const val POLL_MS = 50L

        /** How long a computer that is gone may be before what it plays counts as begun there anew. */
        private const val OWED_MS = 5 * 60_000L
    }
}
