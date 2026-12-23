package io.github.grapedjuice.ytmrs.player.link

import io.github.grapedjuice.ytmrs.link.LinkCmd
import io.github.grapedjuice.ytmrs.link.LinkHandover
import io.github.grapedjuice.ytmrs.link.LinkIn
import io.github.grapedjuice.ytmrs.link.LinkQueue
import io.github.grapedjuice.ytmrs.link.LinkWire
import io.github.grapedjuice.ytmrs.player.SavedQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The phone's own player, as far as moving the music to a computer and back needs it. */
internal interface LinkHost {
    /** Play is on, whether or not the song has loaded. */
    val playing: Boolean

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
 * the other, so whatever goes wrong, it is never gone from both.
 */
internal class LinkMoves(
    private val now: () -> Long,
    private val waitMs: Long = LinkHandover.WAIT_MS,
    private val startMs: Long = START_MS,
) {
    /** Plays what [host] has on the computer, from where it is. */
    suspend fun toComputer(host: LinkHost, remote: LinkRemote): MoveEnd {
        val mine = LinkQueues.toComputer(host.queue() ?: return MoveEnd.Failed, host.playing)
        val end = give(mine, remote)
        // It may still start later, with the phone playing on.
        if (end == null && mine.playing) remote.ask(LinkCmd.Pause)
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
        host.load(queue, theirs.playing && speaker == null)
        val started = when {
            speaker != null -> speaker(theirs.playing)
            // Paused there, it is paused here: nothing to wait for.
            !theirs.playing -> true
            else -> sounds(host)
        }
        if (!started) {
            // The computer never stopped. What was here comes back, for later.
            if (before != null) host.load(before, false) else host.pause()
            return if (speaker != null) MoveEnd.NoSpeaker else MoveEnd.Failed
        }
        if (theirs.playing) remote.ask(LinkCmd.Pause)
        return MoveEnd.Done
    }

    /** Waits for the song to be heard: false when it can't be, or takes too long. */
    private suspend fun sounds(host: LinkHost): Boolean = withTimeoutOrNull(startMs) {
        while (!host.sounding && !host.failed) delay(POLL_MS)
        host.sounding
    } ?: false

    private fun refused(m: LinkIn.No): MoveEnd = if (m.code == JAM) MoveEnd.Jam else MoveEnd.Failed

    companion object {
        /** Why a computer in a jam turns something down. */
        const val JAM = "jam"

        /** How long a song may take to start on the phone. */
        private const val START_MS = 15_000L
        private const val POLL_MS = 50L
    }
}
