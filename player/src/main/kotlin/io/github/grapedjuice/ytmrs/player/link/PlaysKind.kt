package io.github.grapedjuice.ytmrs.player.link

import io.github.grapedjuice.ytmrs.jam.JamWire
import io.github.grapedjuice.ytmrs.link.LinkCaps
import io.github.grapedjuice.ytmrs.link.LinkKind
import io.github.grapedjuice.ytmrs.link.LinkLedger
import io.github.grapedjuice.ytmrs.link.SyncItem
import io.github.grapedjuice.ytmrs.link.Taken
import io.github.grapedjuice.ytmrs.player.Play
import io.github.grapedjuice.ytmrs.player.PlayJson
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.serialization.json.JsonElement

/**
 * The plays of the listening history, kept the same with a computer: what was played on either
 * counts in both's statistics. A play is told apart by when it started and its song, so each
 * goes in once whatever device it was heard on. Nothing deleted on one side goes from the other:
 * what was played there stays there, and clearing the history only clears it there.
 */
internal class PlaysKind(
    private val changed: StateFlow<Int>,
    private val plays: suspend () -> List<Play>,
    private val merge: suspend (List<Play>) -> Int,
) : LinkKind {
    override val name = LinkCaps.PLAYS
    override val deletions = false
    override val settles = false
    override val limit = LinkLedger.MAX_PLAYS

    override val changes = changed.drop(1)

    /** The plays by their id, as of what changed last: reading them all again is the history's worth of work. */
    private var byId: Pair<Int, Map<String, Play>>? = null

    private suspend fun byId(): Map<String, Play> {
        val now = changed.value
        byId?.takeIf { it.first == now }?.let { return it.second }
        return plays().filter { JamWire.isVideoId(it.song.id) }.associateBy { playId(it.startedMs, it.song.id) }.also { byId = now to it }
    }

    override suspend fun items(): Map<String, String> = byId().mapValues { (_, p) -> PlayJson.encode(p).toString() }

    override suspend fun data(id: String): JsonElement? = byId()[id]?.let(PlayJson::encode)

    private val came = LinkedHashMap<String, Play>()

    override suspend fun prepare(items: List<SyncItem>) = came.clear()

    override suspend fun take(id: String, data: JsonElement?, first: Boolean): Taken {
        // The play has to be the one its id names, or it's no use here.
        val play = data?.let(PlayJson::decode)?.takeIf { playId(it.startedMs, it.song.id) == id } ?: return Taken.Unusable
        came[id] = play
        return Taken.Yes
    }

    override suspend fun done(): Boolean {
        if (came.isEmpty()) return true
        merge(came.values.toList())
        return true
    }

    private companion object {
        /** A play's id: `p:`, then when it started, then the song's video id. */
        fun playId(at: Long, video: String): String = "p:$at:$video"
    }
}
